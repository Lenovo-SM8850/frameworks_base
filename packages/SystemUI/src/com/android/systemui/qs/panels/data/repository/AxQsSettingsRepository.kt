/*
 * Copyright 2025-2026 AxionOS
 * Copyright (C) 2026 Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.data.repository

import android.provider.Settings
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsGridPosition
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.AxQsVerticalSliderStyle
import com.android.systemui.qs.panels.shared.model.MODULAR_QS_COLUMN_COUNTS
import com.android.systemui.qs.panels.shared.model.ModularQsArrangement
import com.android.systemui.qs.panels.shared.model.ModularQsConfig
import com.android.systemui.qs.panels.shared.model.ModularQsStyle
import com.android.systemui.qs.panels.shared.model.NothingQsPalette
import com.android.systemui.user.data.repository.UserRepository
import com.android.systemui.util.settings.SecureSettings
import com.android.systemui.util.settings.SettingsProxyExt.observerFlow
import com.android.systemui.util.settings.SystemSettings
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The style of the modular Quick Settings panel, and the layout the user gave to it. */
@OptIn(ExperimentalCoroutinesApi::class)
@SysUISingleton
class AxQsSettingsRepository
@Inject
constructor(
    private val systemSettings: SystemSettings,
    private val secureSettings: SecureSettings,
    private val userRepository: UserRepository,
    @Application private val applicationScope: CoroutineScope,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) {
    /** The style to draw, null for the AOSP panel. */
    val style: StateFlow<ModularQsStyle?> =
        systemSetting(Settings.System.QS_PANEL_STYLE, 0)
            .map { ModularQsStyle.fromSetting(it) }
            .distinctUntilChanged()
            .stateIn(applicationScope, SharingStarted.Eagerly, null)

    val nothingPalette: StateFlow<NothingQsPalette> =
        systemSetting(Settings.System.QS_NOTHING_COLOR_STYLE, NothingQsPalette.FLAT.ordinal)
            .map { NothingQsPalette.fromSetting(it) }
            .distinctUntilChanged()
            .stateIn(applicationScope, SharingStarted.Eagerly, NothingQsPalette.FLAT)

    /** Whether the album art fills the media card of ColorOS instead of its corner. */
    val colorOsArtFill: StateFlow<Boolean> =
        systemSetting(COLOROS_ART_FILL, 0)
            .map { it != 0 }
            .distinctUntilChanged()
            .stateIn(applicationScope, SharingStarted.Eagerly, false)

    /**
     * One write at a time. The layout is read here as well, so that a save that takes more than
     * one setting is seen as a whole.
     */
    private val writeDispatcher = backgroundDispatcher.limitedParallelism(1)

    val config: StateFlow<ModularQsConfig> =
        combine(userRepository.selectedUserInfo, style) { user, style -> user.id to style }
            .distinctUntilChanged()
            .flatMapLatest { (userId, style) ->
                if (style == null) {
                    flowOf(ModularQsConfig())
                } else {
                    val keys = ALL_FIELDS.map { key(style, it) }.toTypedArray()
                    secureSettings
                        .observerFlow(userId, *keys)
                        .onStart { emit(Unit) }
                        .map { withContext(writeDispatcher) { readConfig(style, userId) } }
                }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(applicationScope, SharingStarted.Eagerly, ModularQsConfig())

    /**
     * Saves what [change] makes of the stored layout of [style], with one write for each setting
     * that differs.
     */
    fun update(style: ModularQsStyle, userId: Int, change: (ModularQsConfig) -> ModularQsConfig) {
        applicationScope.launch(writeDispatcher) {
            val stored = readConfig(style, userId)
            val before = stored.toFields()
            change(stored).toFields().forEach { (field, value) ->
                if (before[field] != value) put(style, userId, field, value)
            }
        }
    }

    private fun readConfig(style: ModularQsStyle, userId: Int): ModularQsConfig {
        fun get(field: String): String? =
            secureSettings.getStringForUser(key(style, field), userId)?.takeIf(String::isNotBlank)
        fun arrangement(suffix: String) =
            ModularQsArrangement(
                controls = get(CONTROLS + suffix)?.toOrder(),
                tiles = get(TILES + suffix)?.toOrder(),
                spans = get(SPANS + suffix).toMap { AxQsSpan.parse(it) },
                positions = get(POSITIONS + suffix).toMap { AxQsGridPosition.parse(it) },
            )
        val last = arrangement("")
        return ModularQsConfig(
            controls = last.controls,
            tiles = last.tiles,
            spans = last.spans,
            positions = last.positions,
            arrangements =
                buildMap {
                    MODULAR_QS_COLUMN_COUNTS.forEach { columns ->
                        val saved = arrangement(columnsSuffix(columns))
                        if (saved != ModularQsArrangement()) put(columns, saved)
                    }
                },
            sliderStyles =
                buildMap {
                    SLIDER_FIELDS.forEach { (control, field) ->
                        get(field)?.toIntOrNull()?.let {
                            put(control, AxQsVerticalSliderStyle.fromSetting(it))
                        }
                    }
                },
            controlColumns = get(CONTROL_COLUMNS)?.toIntOrNull(),
            tileColumns = get(TILE_COLUMNS)?.toIntOrNull(),
            showTileLabels = get(LABELS)?.let { it == "1" },
        )
    }

    private fun put(style: ModularQsStyle, userId: Int, field: String, value: String) {
        secureSettings.putStringForUser(key(style, field), value, userId)
    }

    private fun systemSetting(key: String, default: Int): Flow<Int> =
        userRepository.selectedUserInfo
            .flatMapLatest { user ->
                systemSettings
                    .observerFlow(user.id, key)
                    .onStart { emit(Unit) }
                    .map { systemSettings.getIntForUser(key, default, user.id) }
            }
            .flowOn(backgroundDispatcher)

    private fun String.toOrder(): List<String> =
        if (this == NONE) {
            emptyList()
        } else {
            split(',').map(String::trim).filter(String::isNotEmpty).distinct()
        }

    private fun List<String>?.serializeOrder(): String =
        this?.distinct()?.joinToString(",")?.ifEmpty { NONE }.orEmpty()

    /** The settings of a layout, empty for what is at its default. */
    private fun ModularQsConfig.toFields(): Map<String, String> = buildMap {
        putArrangement(ModularQsArrangement(controls, tiles, spans, positions), "")
        MODULAR_QS_COLUMN_COUNTS.forEach { columns ->
            val saved = arrangements[columns] ?: ModularQsArrangement()
            putArrangement(saved, columnsSuffix(columns))
        }
        SLIDER_FIELDS.forEach { (control, field) ->
            put(field, sliderStyles[control]?.settingValue?.toString().orEmpty())
        }
        put(CONTROL_COLUMNS, controlColumns?.toString().orEmpty())
        put(TILE_COLUMNS, tileColumns?.toString().orEmpty())
        put(LABELS, showTileLabels?.let { if (it) "1" else "0" }.orEmpty())
    }

    private fun MutableMap<String, String>.putArrangement(
        arrangement: ModularQsArrangement,
        suffix: String,
    ) {
        put(CONTROLS + suffix, arrangement.controls.serializeOrder())
        put(TILES + suffix, arrangement.tiles.serializeOrder())
        put(SPANS + suffix, arrangement.spans.serialize())
        put(POSITIONS + suffix, arrangement.positions.serialize())
    }

    private fun <V : Any> String?.toMap(parse: (String) -> V?): Map<String, V> = buildMap {
        this@toMap?.split(',')?.forEach { entry ->
            val id = entry.substringBeforeLast('=', "").trim()
            val value = parse(entry.substringAfterLast('=').trim())
            if (id.isNotEmpty() && value != null) put(id, value)
        }
    }

    private fun Map<String, Any>.serialize(): String =
        entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" }

    private companion object {
        const val COLOROS_ART_FILL = "qs_coloros_media_art_fill"
        const val NONE = "none"
        const val CONTROLS = "controls"
        const val TILES = "tiles"
        const val SPANS = "spans"
        const val POSITIONS = "positions"
        const val CONTROL_COLUMNS = "control_columns"
        const val TILE_COLUMNS = "tile_columns"
        const val LABELS = "tile_labels"
        val SLIDER_FIELDS =
            mapOf(
                AxQsControl.BRIGHTNESS to "brightness_slider_style",
                AxQsControl.VOLUME to "volume_slider_style",
            )
        /** The arrangement saved last has no suffix. */
        val ALL_FIELDS =
            listOf(CONTROL_COLUMNS, TILE_COLUMNS, LABELS) +
                SLIDER_FIELDS.values +
                (listOf("") + MODULAR_QS_COLUMN_COUNTS.map { "_$it" }).flatMap {
                    listOf(CONTROLS + it, TILES + it, SPANS + it, POSITIONS + it)
                }

        fun columnsSuffix(columns: Int) = "_$columns"

        fun key(style: ModularQsStyle, field: String) = "modular_qs_${style.id}_$field"
    }
}
