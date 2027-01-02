/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.pipeline.battery.data.repository

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import androidx.annotation.VisibleForTesting
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.log.table.TableLogBuffer
import com.android.systemui.log.table.logDiffsForTable
import com.android.systemui.res.R
import com.android.systemui.statusbar.pipeline.battery.shared.BATTERY_FULL
import com.android.systemui.statusbar.pipeline.dagger.BatteryTableLog
import com.android.systemui.statusbar.policy.BatteryController
import com.android.systemui.statusbar.policy.ConfigurationController
import com.android.systemui.statusbar.policy.onThemeChanged
import com.android.systemui.style.SystemStyle
import com.android.systemui.user.data.repository.UserRepository
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.suspendCancellableCoroutine
import lineageos.providers.LineageSettings

/** Repository-style state for battery information. */
interface BatteryRepository {
    /**
     * True if the phone is plugged in. Note that this does not always mean the device is charging
     */
    val isPluggedIn: Flow<Boolean>

    /** Is power saver enabled */
    val isPowerSaveEnabled: Flow<Boolean>

    /** Is extreme power saver enabled */
    val isExtremePowerSaveEnabled: Flow<Boolean>

    /** Battery defender means the device is plugged in but not charging to protect the battery */
    val isBatteryDefenderEnabled: Flow<Boolean>

    /** True if the system has detected an incompatible charger (and thus is not charging) */
    val isIncompatibleCharging: Flow<Boolean>

    /** The current level [0-100] */
    val level: Flow<Int?>

    /** State unknown means that we can't detect a battery */
    val isStateUnknown: Flow<Boolean>

    /**
     * [LineageSettings.System.STATUS_BAR_BATTERY_STYLE]. A user setting to indicate the battery
     * style in the home screen status bar. While it is the default one, the battery has the look of
     * [SystemStyle.Part.STATUS_BAR_BATTERY], which is one of [ICON_STYLE_COLOR_OS],
     * [ICON_STYLE_ONE_UI] and [ICON_STYLE_HYPER_OS].
     */
    val batteryIconStyle: StateFlow<Int>

    /**
     * [LineageSettings.System.STATUS_BAR_SHOW_BATTERY_PERCENT]. A user setting to indicate whether
     * we should show the battery percentage in the home screen status bar. Until the user picks one,
     * the battery of another system shows it as that system does.
     */
    val showBatteryPercentMode: StateFlow<Int>

    companion object {
        const val ICON_STYLE_DEFAULT = 0
        const val ICON_STYLE_CIRCLE = 1
        const val ICON_STYLE_TEXT = 2
        const val ICON_STYLE_CIRCLE_DOTTED = 3
        const val ICON_STYLE_THEMED = 4

        // Never stored, these come from the system style.
        const val ICON_STYLE_COLOR_OS = 100
        const val ICON_STYLE_ONE_UI = 101
        const val ICON_STYLE_HYPER_OS = 102
        const val SHOW_PERCENT_HIDDEN = 0
        const val SHOW_PERCENT_INSIDE = 1
        const val SHOW_PERCENT_NEXT_TO = 2
    }

    /**
     * If available, this flow yields a string that describes the approximate time remaining for the
     * current battery charge and usage information. While subscribed, the estimate is updated every
     * 2 minutes.
     */
    val batteryTimeRemainingEstimate: Flow<String?>
}

/**
 * Currently we just use the [BatteryController] as our source of truth, but we could (should?)
 * migrate away from that eventually.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@SysUISingleton
class BatteryRepositoryImpl
@Inject
constructor(
    @Application private val context: Context,
    @Background scope: CoroutineScope,
    @Background private val bgDispatcher: CoroutineDispatcher,
    private val controller: BatteryController,
    private val userRepository: UserRepository,
    private val configurationController: ConfigurationController,
    @BatteryTableLog tableLog: TableLogBuffer,
) : BatteryRepository {
    private val batteryState: StateFlow<BatteryCallbackState> =
        // Never use conflatedCallbackFlow here because that could cause us to drop events.
        // See b/433239990.
        callbackFlow<(BatteryCallbackState) -> BatteryCallbackState> {
                val callback =
                    object : BatteryController.BatteryStateChangeCallback {
                        override fun onBatteryLevelChanged(
                            level: Int,
                            pluggedIn: Boolean,
                            charging: Boolean,
                        ) {
                            trySend { prev ->
                                prev.copy(
                                    level = level.coerceIn(0, BATTERY_FULL),
                                    isPluggedIn = pluggedIn,
                                )
                            }
                        }

                        override fun onPowerSaveChanged(isPowerSave: Boolean) {
                            trySend { prev -> prev.copy(isPowerSaveEnabled = isPowerSave) }
                        }

                        override fun onExtremeBatterySaverChanged(isExtreme: Boolean) {
                            trySend { prev -> prev.copy(isExtremePowerSaveEnabled = isExtreme) }
                        }

                        override fun onIsBatteryDefenderChanged(isBatteryDefender: Boolean) {
                            trySend { prev ->
                                prev.copy(isBatteryDefenderEnabled = isBatteryDefender)
                            }
                        }

                        override fun onIsIncompatibleChargingChanged(
                            isIncompatibleCharging: Boolean
                        ) {
                            trySend { prev ->
                                prev.copy(isIncompatibleCharging = isIncompatibleCharging)
                            }
                        }

                        override fun onBatteryUnknownStateChanged(isUnknown: Boolean) {
                            // If the state is unknown, then all other fields are invalid
                            trySend { prev ->
                                if (isUnknown) {
                                    // Forget everything before now
                                    BatteryCallbackState(isStateUnknown = true)
                                } else {
                                    prev.copy(isStateUnknown = false)
                                }
                            }
                        }
                    }

                controller.addCallback(callback)
                awaitClose { controller.removeCallback(callback) }
            }
            .scan(initial = BatteryCallbackState()) { state, eventF -> eventF(state) }
            .flowOn(bgDispatcher)
            .stateIn(scope, SharingStarted.Lazily, BatteryCallbackState())

    override val isPluggedIn =
        batteryState
            .map { it.isPluggedIn }
            .distinctUntilChanged()
            .logDiffsForTable(
                tableLogBuffer = tableLog,
                columnName = COL_PLUGGED_IN,
                initialValue = batteryState.value.isPluggedIn,
            )
            .stateIn(scope, SharingStarted.WhileSubscribed(), batteryState.value.isPluggedIn)

    override val isPowerSaveEnabled =
        batteryState
            .map { it.isPowerSaveEnabled }
            .distinctUntilChanged()
            .logDiffsForTable(
                tableLogBuffer = tableLog,
                columnName = COL_POWER_SAVE,
                initialValue = batteryState.value.isPowerSaveEnabled,
            )
            .stateIn(scope, SharingStarted.WhileSubscribed(), batteryState.value.isPowerSaveEnabled)

    override val isExtremePowerSaveEnabled =
        batteryState
            .map { it.isExtremePowerSaveEnabled }
            .distinctUntilChanged()
            .logDiffsForTable(
                tableLogBuffer = tableLog,
                columnName = COL_EXTREME_POWER_SAVE,
                initialValue = batteryState.value.isExtremePowerSaveEnabled,
            )
            .stateIn(
                scope,
                SharingStarted.WhileSubscribed(),
                batteryState.value.isExtremePowerSaveEnabled,
            )

    override val isBatteryDefenderEnabled =
        batteryState
            .map { it.isBatteryDefenderEnabled }
            .distinctUntilChanged()
            .logDiffsForTable(
                tableLogBuffer = tableLog,
                columnName = COL_DEFEND,
                initialValue = batteryState.value.isBatteryDefenderEnabled,
            )
            .stateIn(
                scope,
                SharingStarted.WhileSubscribed(),
                batteryState.value.isBatteryDefenderEnabled,
            )

    override val isIncompatibleCharging =
        batteryState
            .map { it.isIncompatibleCharging }
            .distinctUntilChanged()
            .logDiffsForTable(
                tableLogBuffer = tableLog,
                columnName = COL_INCOMPATIBLE_CHARGING,
                initialValue = batteryState.value.isIncompatibleCharging,
            )
            .stateIn(
                scope,
                SharingStarted.WhileSubscribed(),
                batteryState.value.isIncompatibleCharging,
            )

    override val level =
        batteryState
            .map { it.level }
            .distinctUntilChanged()
            .logDiffsForTable(
                tableLogBuffer = tableLog,
                columnName = COL_LEVEL,
                initialValue = batteryState.value.level,
            )
            .stateIn(scope, SharingStarted.WhileSubscribed(), batteryState.value.level)

    override val isStateUnknown =
        batteryState
            .map { it.isStateUnknown }
            .distinctUntilChanged()
            .logDiffsForTable(
                tableLogBuffer = tableLog,
                columnName = COL_UNKNOWN,
                initialValue = batteryState.value.isStateUnknown,
            )
            .stateIn(scope, SharingStarted.WhileSubscribed(), batteryState.value.isStateUnknown)

    override val batteryIconStyle =
        settingFlow(BATTERY_STYLE_URIS) { userId -> readBatteryIconStyle(userId) }
            .stateIn(
                scope = scope,
                started = SharingStarted.Lazily,
                initialValue = BatteryRepository.ICON_STYLE_DEFAULT,
            )

    override val showBatteryPercentMode =
        settingFlow(
                BATTERY_STYLE_URIS +
                    LineageSettings.System.getUriFor(
                        LineageSettings.System.STATUS_BAR_SHOW_BATTERY_PERCENT
                    )
            ) { userId ->
                val iconStyle = readBatteryIconStyle(userId)
                if (iconStyle == BatteryRepository.ICON_STYLE_TEXT) {
                    BatteryRepository.SHOW_PERCENT_NEXT_TO
                } else {
                    LineageSettings.System.getIntForUser(
                        context.contentResolver,
                        LineageSettings.System.STATUS_BAR_SHOW_BATTERY_PERCENT,
                        defaultPercentMode(iconStyle),
                        userId,
                    )
                }
            }
            .logDiffsForTable(
                tableLogBuffer = tableLog,
                columnName = COL_SHOW_PERCENT_SETTING,
                initialValue = BatteryRepository.SHOW_PERCENT_HIDDEN,
            )
            .stateIn(
                scope = scope,
                started = SharingStarted.Lazily,
                initialValue = BatteryRepository.SHOW_PERCENT_HIDDEN,
            )

    private fun readBatteryIconStyle(userId: Int): Int =
        if (context.resources.getInteger(R.integer.config_batteryOverrideStyle) >= 0) {
            // A battery theme is applied
            BatteryRepository.ICON_STYLE_THEMED
        } else {
            iconStyle(
                picked =
                    LineageSettings.System.getIntForUser(
                        context.contentResolver,
                        LineageSettings.System.STATUS_BAR_BATTERY_STYLE,
                        BatteryRepository.ICON_STYLE_DEFAULT,
                        userId,
                    ),
                system = SystemStyle.of(context, SystemStyle.Part.STATUS_BAR_BATTERY, userId),
            )
        }

    /** One UI and HyperOS have the number in the battery until it is turned off. */
    private fun defaultPercentMode(iconStyle: Int): Int =
        when (iconStyle) {
            BatteryRepository.ICON_STYLE_ONE_UI,
            BatteryRepository.ICON_STYLE_HYPER_OS -> BatteryRepository.SHOW_PERCENT_INSIDE
            else -> BatteryRepository.SHOW_PERCENT_HIDDEN
        }

    private fun settingFlow(uris: List<Uri>, read: (userId: Int) -> Int): Flow<Int> =
        userRepository.selectedUserInfo
            .flatMapLatest { userInfo ->
                merge(
                        settingChanges(userInfo.id, uris),
                        configurationController.onThemeChanged,
                    )
                    .onStart { emit(Unit) }
                    .map { read(userInfo.id) }
            }
            .distinctUntilChanged()
            .flowOn(bgDispatcher)

    private fun settingChanges(userId: Int, uris: List<Uri>): Flow<Unit> =
        conflatedCallbackFlow {
            val observer =
                object : ContentObserver(null) {
                    override fun onChange(selfChange: Boolean) {
                        trySend(Unit)
                    }
                }
            uris.forEach { uri ->
                context.contentResolver.registerContentObserver(
                    uri,
                    /* notifyForDescendants = */ false,
                    observer,
                    userId,
                )
            }
            awaitClose { context.contentResolver.unregisterContentObserver(observer) }
        }

    /** Get and re-fetch the estimate every 2 minutes while active */
    private val estimate: Flow<String?> = flow {
        while (true) {
            val estimate = fetchEstimate()
            emit(estimate)
            delay(2.minutes)
        }
    }

    override val batteryTimeRemainingEstimate: Flow<String?> =
        estimate
            .flowOn(bgDispatcher)
            .distinctUntilChanged()
            .logDiffsForTable(
                tableLogBuffer = tableLog,
                columnName = COL_TIME_REMAINING_EST,
                initialValue = null,
            )
            .stateIn(scope, SharingStarted.WhileSubscribed(), null)

    private suspend fun fetchEstimate() = suspendCancellableCoroutine { continuation ->
        val callback = BatteryController.EstimateFetchCompletion { estimate ->
            continuation.resume(estimate)
        }

        controller.getEstimatedTimeRemainingString(callback)
    }

    companion object {
        private val BATTERY_STYLE_URIS =
            SystemStyle.Part.STATUS_BAR_BATTERY.uris +
                LineageSettings.System.getUriFor(LineageSettings.System.STATUS_BAR_BATTERY_STYLE)

        /** What the user [picked], or the battery of the [system] style if that is the default. */
        @VisibleForTesting
        fun iconStyle(picked: Int, system: SystemStyle): Int =
            when {
                picked != BatteryRepository.ICON_STYLE_DEFAULT -> picked
                system == SystemStyle.COLOR_OS -> BatteryRepository.ICON_STYLE_COLOR_OS
                system == SystemStyle.ONE_UI -> BatteryRepository.ICON_STYLE_ONE_UI
                system == SystemStyle.HYPER_OS -> BatteryRepository.ICON_STYLE_HYPER_OS
                else -> BatteryRepository.ICON_STYLE_DEFAULT
            }

        private const val COL_PLUGGED_IN = "pluggedIn"
        private const val COL_POWER_SAVE = "powerSave"
        private const val COL_EXTREME_POWER_SAVE = "extremePowerSave"
        private const val COL_DEFEND = "defend"
        private const val COL_INCOMPATIBLE_CHARGING = "incompatibleCharging"
        private const val COL_LEVEL = "level"
        private const val COL_UNKNOWN = "unknown"
        private const val COL_SHOW_PERCENT_SETTING = "showPercentSetting"
        private const val COL_TIME_REMAINING_EST = "timeRemainingEstimate"
    }
}

/** Data object to track the current battery callback state */
private data class BatteryCallbackState(
    val level: Int? = null,
    val isPluggedIn: Boolean = false,
    val isPowerSaveEnabled: Boolean = false,
    val isExtremePowerSaveEnabled: Boolean = false,
    val isBatteryDefenderEnabled: Boolean = false,
    val isStateUnknown: Boolean = false,
    val isIncompatibleCharging: Boolean = false,
)
