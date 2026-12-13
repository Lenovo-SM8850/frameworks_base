/*
 * Copyright (C) 2024 The LibreMobileOS Foundation
 * Copyright (C) 2025 crDroid Android Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.systemui.statusbar.pipeline.ims.data.repository

import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SubscriptionManager
import android.telephony.ims.ImsException
import android.telephony.ims.ImsManager
import android.telephony.ims.ImsMmTelManager
import android.telephony.ims.ImsReasonInfo
import android.telephony.ims.ImsRegistrationAttributes
import android.telephony.ims.ImsStateCallback
import android.telephony.ims.RegistrationManager.RegistrationCallback
import android.telephony.ims.feature.MmTelFeature
import android.telephony.ims.feature.MmTelFeature.MmTelCapabilities.CAPABILITY_TYPE_VOICE
import android.telephony.ims.stub.ImsRegistrationImplBase.REGISTRATION_TECH_LTE
import android.telephony.ims.stub.ImsRegistrationImplBase.REGISTRATION_TECH_NONE
import android.telephony.ims.stub.ImsRegistrationImplBase.REGISTRATION_TECH_NR
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.statusbar.pipeline.ims.data.model.ImsStateModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

interface ImsRepository {
    val subId: Int
    val imsState: StateFlow<ImsStateModel>
}

@OptIn(ExperimentalCoroutinesApi::class)
class ImsRepositoryImpl(
    override val subId: Int,
    imsManager: ImsManager,
    subscriptionManager: SubscriptionManager,
    bgDispatcher: CoroutineDispatcher,
    scope: CoroutineScope,
) : ImsRepository {

    private val executor = bgDispatcher.limitedParallelism(1).asExecutor()
    private val manager = imsManager.getImsMmTelManager(subId)
    private val empty = ImsStateModel(subId = subId)

    // A cached mobile repository can outlive the SIM or be created before it becomes active.
    private val active = callbackFlow<Unit> {
        val listener = object : SubscriptionManager.OnSubscriptionsChangedListener() {
            override fun onSubscriptionsChanged() {
                trySend(Unit)
            }
        }
        subscriptionManager.addOnSubscriptionsChangedListener(executor, listener)
        trySend(Unit)
        awaitClose { subscriptionManager.removeOnSubscriptionsChangedListener(listener) }
    }.map { subscriptionManager.isActiveSubscriptionId(subId) }.distinctUntilChanged()

    private val available = callbackFlow<Boolean> {
        val callback = object : ImsStateCallback() {
            override fun onAvailable() {
                trySend(true)
            }

            override fun onUnavailable(reason: Int) {
                trySend(false)
                if (reason == ImsStateCallback.REASON_SUBSCRIPTION_INACTIVE) onError()
            }

            override fun onError() {
                // Telephony drops this callback on binder death.
                close(ImsException("IMS callback lost", ImsException.CODE_ERROR_SERVICE_UNAVAILABLE))
            }
        }
        manager.registerImsStateCallback(executor, callback)
        awaitClose { runCatching { manager.unregisterImsStateCallback(callback) } }
    }.distinctUntilChanged()

    private val events: Flow<CallbackEvent> = callbackFlow {
        val registration = object : RegistrationCallback() {
            override fun onRegistered(attributes: ImsRegistrationAttributes) {
                trySend(CallbackEvent.Registration(attributes.registrationTechnology))
            }

            override fun onUnregistered(info: ImsReasonInfo) {
                trySend(CallbackEvent.Registration(REGISTRATION_TECH_NONE))
            }
        }
        val capability = object : ImsMmTelManager.CapabilityCallback() {
            override fun onCapabilitiesStatusChanged(caps: MmTelFeature.MmTelCapabilities) {
                trySend(CallbackEvent.Capabilities(caps))
            }
        }
        manager.registerImsRegistrationCallback(executor, registration)
        try {
            manager.registerMmTelCapabilityCallback(executor, capability)
            awaitClose {}
        } finally {
            runCatching { manager.unregisterImsRegistrationCallback(registration) }
            runCatching { manager.unregisterMmTelCapabilityCallback(capability) }
        }
    }

    // Query current availability when attaching to an already registered voice service.
    private fun initialState(): ImsStateModel {
        val tech = listOf(REGISTRATION_TECH_LTE, REGISTRATION_TECH_NR).firstOrNull {
            runCatching { manager.isAvailable(CAPABILITY_TYPE_VOICE, it) }.getOrDefault(false)
        } ?: return empty
        return empty.copy(
            registered = true,
            capabilities = MmTelFeature.MmTelCapabilities(CAPABILITY_TYPE_VOICE),
            registrationTech = tech,
        )
    }

    override val imsState: StateFlow<ImsStateModel> =
        active
            .flatMapLatest { isActive ->
                if (!isActive) return@flatMapLatest flowOf(empty)
                available.flatMapLatest { ready ->
                    if (ready) {
                        events.scan(initialState()) { state, event -> event.applyTo(state) }
                    } else {
                        flowOf(empty)
                    }
                }
            }
            .map { state ->
                state.copy(
                    slotIndex = SubscriptionManager.getSlotIndex(subId),
                    activeSubCount = subscriptionManager.activeSubscriptionInfoCount,
                )
            }
            .retryWhen { cause, attempt ->
                // Early in boot the IMS service or the subscription may not be ready yet, which
                // shows up as different errors. Keep trying, less often each time, unless the
                // device doesn't support IMS.
                val unsupported =
                    (cause as? ImsException)?.code ==
                        ImsException.CODE_ERROR_UNSUPPORTED_OPERATION
                if (unsupported) return@retryWhen false
                emit(empty)
                delay((1000L * (attempt + 1)).coerceAtMost(30_000L))
                true
            }
            .catch { cause ->
                android.util.Log.w("ImsRepository", "Unable to observe IMS for subId=$subId", cause)
                emit(empty)
            }
            .flowOn(bgDispatcher)
            .stateIn(scope, SharingStarted.WhileSubscribed(), empty)

    private class NoOpImsRepository(override val subId: Int) : ImsRepository {
        override val imsState: StateFlow<ImsStateModel> =
            kotlinx.coroutines.flow.MutableStateFlow(ImsStateModel())
    }

    class Factory
    @Inject
    constructor(
        private val subscriptionManager: SubscriptionManager,
        @Background private val bgDispatcher: CoroutineDispatcher,
        @Application private val scope: CoroutineScope,
        @Application private val context: Context,
    ) {
        fun build(subId: Int): ImsRepository {
            val pm = context.packageManager
            val hasTelephony =
                pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
            val hasValidSub = SubscriptionManager.isValidSubscriptionId(subId)

            val imsManager: ImsManager? =
                context.getSystemService(ImsManager::class.java)

            if (!hasTelephony || imsManager == null || !hasValidSub) {
                return NoOpImsRepository(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
            }

            return ImsRepositoryImpl(
                subId = subId,
                imsManager = imsManager,
                subscriptionManager = subscriptionManager,
                bgDispatcher = bgDispatcher,
                scope = scope,
            )
        }
    }
}

private sealed interface CallbackEvent {
    data class Registration(val technology: Int) : CallbackEvent
    data class Capabilities(val capabilities: MmTelFeature.MmTelCapabilities) : CallbackEvent

    fun applyTo(state: ImsStateModel): ImsStateModel =
        when (this) {
            is Registration -> state.copy(
                registered = technology != REGISTRATION_TECH_NONE,
                registrationTech = technology,
            )
            is Capabilities -> state.copy(capabilities = capabilities)
        }
}
