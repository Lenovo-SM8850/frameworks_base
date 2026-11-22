/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.statusbar.quickactions.media.domain.interactor

import android.app.ActivityOptions
import android.app.BroadcastOptions
import com.android.systemui.media.controls.shared.MediaSeekBarStyle
import android.app.PendingIntent
import android.content.Context
import android.database.ContentObserver
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.MediaMetadata
import android.media.Rating
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.UserHandle
import android.provider.Settings
import androidx.compose.runtime.snapshotFlow
import com.android.systemui.ActivityIntentHelper
import com.android.systemui.activity.data.repository.ActivityManagerRepository
import com.android.systemui.axdynamicbar.data.source.lyrics.LyricsLanguage
import com.android.systemui.axdynamicbar.data.source.lyrics.LyricsRepository
import com.android.systemui.axdynamicbar.data.source.lyrics.LyricsTrack
import com.android.systemui.axdynamicbar.model.LyricLine as IslandLyricLine
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon as UiIcon
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import com.android.systemui.media.NotificationMediaManager
import com.android.systemui.media.controls.domain.pipeline.getNotificationActions
import com.android.systemui.media.controls.shared.model.MediaAction
import com.android.systemui.media.controls.shared.model.MediaButton
import com.android.systemui.media.controls.shared.model.MediaData
import com.android.systemui.media.controls.shared.model.MediaDeviceData
import com.android.systemui.media.dialog.MediaOutputDialogManager
import com.android.systemui.media.remedia.data.model.MediaDataModel
import com.android.systemui.media.remedia.data.repository.MediaRepositoryImpl
import com.android.systemui.media.remedia.shared.flag.MediaControlsInComposeFlag
import com.android.systemui.media.remedia.shared.model.MediaSessionState
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.res.R
import com.android.systemui.statusbar.NotificationLockscreenUserManager
import com.android.systemui.statusbar.chips.StatusBarChipsLog
import com.android.systemui.statusbar.policy.ConfigurationController
import com.android.systemui.statusbar.policy.KeyguardStateController
import com.android.systemui.statusbar.quickactions.media.shared.model.MediaControlChipModel
import com.android.systemui.statusbar.quickactions.media.shared.model.MediaOutputSwitcherAction
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select

private const val PLAYBACK_POSITION_POLL_INTERVAL_MS = 1000L
private const val LYRICS_RETRY_DELAY_MS = 15_000L

/**
 * Interactor for managing the state of the media control chip in the status bar.
 *
 * Provides a [StateFlow] of [MediaControlChipModel] representing the current state of the media
 * control chip. Emits a new [MediaControlChipModel] when there is an active media session and the
 * corresponding user preference is found, otherwise emits null.
 */
@SysUISingleton
class MediaControlChipInteractor
@Inject
constructor(
    @Application private val context: Context,
    @Background private val backgroundScope: CoroutineScope,
    private val mediaRepository: MediaRepositoryImpl,
    private val mediaOutputDialogManager: MediaOutputDialogManager,
    private val falsingManager: FalsingManager,
    private val activityStarter: ActivityStarter,
    private val activityIntentHelper: ActivityIntentHelper,
    private val lockscreenUserManager: NotificationLockscreenUserManager,
    private val keyguardStateController: KeyguardStateController,
    private val configurationController: ConfigurationController,
    private val activityManagerRepository: ActivityManagerRepository,
    @StatusBarChipsLog private val logBuffer: LogBuffer,
) {
    private val logger = Logger(logBuffer, "MediaControlChipInteractor")
    private val isEnabled = MutableStateFlow(false)
    private val isDynamicIslandEnabled = MutableStateFlow(false)
    private var isInitialized = false
    private val currentLyrics = MutableStateFlow<IslandLyrics?>(null)
    /** How far the played audio runs behind the synced lyrics. */
    private val lyricAudioOffset = MutableStateFlow(0L)
    private val lyricOffsets = LyricOffsetCache()
    private val lyricAttempts = LyricAttemptCache()
    private val lyricAudioCapture by lazy { LyricAudioCapture(context) }
    private val dynamicIslandObserver =
        object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                updateDynamicIslandState()
            }
        }

    private val mediaControlChipModelForScene: Flow<MediaControlState> = snapshotFlow {
        mediaRepository.currentMedia.firstOrNull { it.isActive }?.toMediaControlState(
            context = context,
            activityStarter = activityStarter,
            activityIntentHelper = activityIntentHelper,
            lockscreenUserManager = lockscreenUserManager,
            keyguardStateController = keyguardStateController,
        )
            ?: MediaControlState.Hidden
    }

    /**
     * A flow of [MediaControlChipModel] representing the current state of the media controls chip.
     * This flow emits null when no active media is playing or when playback information is
     * unavailable. This flow is only active when [MediaControlsInComposeFlag] is disabled.
     */
    private val mediaControlChipModelLegacy = MutableStateFlow(MediaControlState.Hidden)

    fun updateMediaControlChipModelLegacy(mediaData: MediaData?) {
        if (!MediaControlsInComposeFlag.isEnabled) {
            mediaControlChipModelLegacy.value =
                mediaData?.toMediaControlState(
                    context = context,
                    activityStarter = activityStarter,
                    activityIntentHelper = activityIntentHelper,
                    lockscreenUserManager = lockscreenUserManager,
                    keyguardStateController = keyguardStateController,
                ) ?: MediaControlState.Hidden
        }
    }

    private val mediaControlState: Flow<MediaControlState> =
        if (MediaControlsInComposeFlag.isEnabled) {
            mediaControlChipModelForScene
        } else {
            mediaControlChipModelLegacy
        }

    private val livePlaybackInfo: Flow<PlaybackInfo?> =
        mediaControlState
            .flatMapLatest { state -> state.token.playbackInfoFlow(context) }
            .distinctUntilChanged()
            // The card, the lyric lookup and the lyric timing read one poll of the session.
            .shareIn(backgroundScope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), 1)

    private val isMediaAppVisible: Flow<Boolean> =
        mediaControlState
            .map { it.appUid }
            .distinctUntilChanged()
            .flatMapLatest { uid ->
                if (uid >= 0) {
                    activityManagerRepository.createIsAppVisibleFlow(
                        creationUid = uid,
                        logger = logger,
                        identifyingLogTag = "MediaControlChipInteractor",
                    )
                } else {
                    flowOf(false)
                }
            }

    /** The system language, which decides the language of the lyrics. */
    private val systemLanguage: Flow<String> =
        callbackFlow {
                fun read() = context.resources.configuration.locales[0].language
                val listener =
                    object : ConfigurationController.ConfigurationListener {
                        override fun onLocaleListChanged() {
                            trySend(read())
                        }
                    }
                configurationController.addCallback(listener)
                trySend(read())
                awaitClose { configurationController.removeCallback(listener) }
            }
            .distinctUntilChanged()

    private val baseMediaControlChipModel: Flow<MediaControlChipModel?> =
        combine(
            combine(
                mediaControlState,
                livePlaybackInfo,
                isEnabled,
                isDynamicIslandEnabled,
                DynamicIslandFeatureSettings.observeDynamicIslandFeatureEnabled(
                    context,
                    DynamicIslandFeatureSettings.MEDIA_CONTROLS,
                ),
            ) { state, playbackInfo, isEnabled, isDynamicIslandEnabled, mediaControlsEnabled ->
                if (isEnabled && isDynamicIslandEnabled && mediaControlsEnabled) {
                    state.withOutputSwitcher()?.withPlaybackInfo(playbackInfo)
                } else {
                    null
                }
            },
            isMediaAppVisible,
        ) { model, isAppVisible ->
            // Retain the session while hidden so visibility never resets swipe dismissal.
            model?.copy(isAppVisible = isAppVisible)
        }

    private fun MediaControlState.withOutputSwitcher(): MediaControlChipModel? {
        val model = model ?: return null
        val packageName = model.packageName ?: return model
        val outputAction: MediaOutputSwitcherAction? =
            if (outputDevice?.enabled == false || isResume) null
            else {
                { launchAfterHide ->
                    if (!falsingManager.isFalseTap(FalsingManager.MODERATE_PENALTY)) {
                        launchAfterHide {
                            val deviceIntent = outputDevice?.intent
                            if (deviceIntent != null) {
                                // Match the QS route override, including its lockscreen policy.
                                if (deviceIntent.isActivity) {
                                    val showOverLockscreen =
                                        keyguardStateController.isShowing &&
                                            activityIntentHelper.wouldPendingShowOverLockscreen(
                                                deviceIntent,
                                                lockscreenUserManager.currentUserId,
                                            )
                                    if (!showOverLockscreen) {
                                        activityStarter.postStartActivityDismissingKeyguard(
                                            deviceIntent
                                        )
                                    } else {
                                        try {
                                            val options =
                                                BroadcastOptions.makeBasic().apply {
                                                    setInteractive(true)
                                                    setPendingIntentBackgroundActivityStartMode(
                                                        ActivityOptions
                                                            .MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                                                    )
                                                }
                                            deviceIntent.send(options.toBundle())
                                        } catch (e: PendingIntent.CanceledException) {
                                            android.util.Log.e(
                                                "MediaControlChipInteractor",
                                                "Device pending intent was canceled",
                                                e,
                                            )
                                        }
                                    }
                                }
                            } else {
                                mediaOutputDialogManager.createAndShow(
                                    packageName = packageName,
                                    aboveStatusBar = true,
                                    userHandle = UserHandle.getUserHandleForUid(appUid),
                                    token = token,
                                )
                            }
                        }
                    }
                }
            }
        return model.copy(outputDevice = outputDevice, openOutputSwitcher = outputAction)
    }

    /** The media seek bar style (Settings.System.MEDIA_WAVEFORM_SEEKBAR, now an int). */
    val mediaSeekBarStyle: StateFlow<MediaSeekBarStyle> =
        MediaSeekBarStyle.observe(context)
            .stateIn(backgroundScope, SharingStarted.WhileSubscribed(), MediaSeekBarStyle.DEFAULT)

    val useRedesignedMedia: StateFlow<Boolean> =
        DynamicIslandFeatureSettings.observeDynamicIslandFeatureEnabled(
                context,
                DynamicIslandFeatureSettings.REDESIGNED_MEDIA,
                false,
            )
            .stateIn(
                backgroundScope,
                SharingStarted.WhileSubscribed(),
                with(DynamicIslandFeatureSettings) {
                    context.contentResolver.readDynamicIslandFeatureEnabled(REDESIGNED_MEDIA, false)
                },
            )

    /**
     * The lyrics with the synced line playing, which the status bar shows too. The line changes at
     * its own time on the session clock, between the polls of the position.
     */
    val lyricState: StateFlow<LyricState> =
        combine(
                currentLyrics,
                livePlaybackInfo,
                lyricAudioOffset,
            ) { lyrics, playbackInfo, audioOffsetMs ->
                val lines = lyrics?.lines.orEmpty().map { LyricLine(it.timeMs, it.text) }
                lyricTimeline(ParsedLyrics(lines, 0L), lyrics?.plain, playbackInfo, audioOffsetMs)
            }
            .flatMapLatest { it }
            .stateIn(
                backgroundScope,
                SharingStarted.WhileSubscribed(replayExpirationMillis = 0),
                LyricState(),
            )

    /** The currently active [MediaControlChipModel] */
    val mediaControlChipModel: StateFlow<MediaControlChipModel?> =
        combine(baseMediaControlChipModel, currentLyrics, lyricState) { baseModel, lyrics, timing ->
            baseModel?.copy(lyrics = lyrics?.plain, syncedLines = lyrics?.lines, lyricState = timing)
        }
        .stateIn(backgroundScope, SharingStarted.WhileSubscribed(), null)

    /** Initializes setting observation. This must be called from a CoreStartable. */
    fun initialize() {
        if (isInitialized) {
            return
        }
        isInitialized = true
        context.contentResolver.registerContentObserver(
            Settings.System.getUriFor(
                Settings.System.STATUS_BAR_SHOW_DYNAMIC_ISLAND
            ),
            false,
            dynamicIslandObserver,
            UserHandle.USER_ALL,
        )
        updateDynamicIslandState()
        isEnabled.value = true
        setupLyricsWorker()
    }

    private fun updateDynamicIslandState() {
        isDynamicIslandEnabled.value =
            Settings.System.getIntForUser(
                context.contentResolver,
                Settings.System.STATUS_BAR_SHOW_DYNAMIC_ISLAND,
                0,
                UserHandle.USER_CURRENT,
            ) != 0
    }

    private fun setupLyricsWorker() {
        backgroundScope.launch {
            combine(
                    mediaControlState,
                    livePlaybackInfo,
                    DynamicIslandFeatureSettings.observeDynamicIslandFeatureEnabled(
                        context,
                        DynamicIslandFeatureSettings.SHOW_LYRICS,
                        true,
                    ),
                    systemLanguage,
                ) { state, playbackInfo, lyricsEnabled, language ->
                    val model = state.model
                    // The title, artist and length come from the one metadata snapshot of the
                    // player, so they always belong to the same song.
                    val song =
                        playbackInfo?.songName?.takeIf { it.isNotBlank() }
                            ?: model?.songName?.toString()
                    val artist =
                        playbackInfo?.artistName?.takeIf { it.isNotBlank() }
                            ?: model?.artistName?.toString()
                    val durationMs =
                        playbackInfo?.durationMs?.takeIf { it > 0L } ?: model?.durationMs ?: 0L
                    if (model != null && lyricsEnabled && !song.isNullOrBlank() &&
                        !artist.isNullOrBlank()
                    ) {
                        LyricsTrack(model.packageName.orEmpty(), song, artist, durationMs) to
                            LyricsRequest(state.token, artist, song, durationMs / 1000L, language)
                    } else {
                        null
                    }
                }
                .distinctUntilChanged()
                .collectLatest { request ->
                    currentLyrics.value = null
                    lyricAudioOffset.value = 0L
                    val (track, key) = request ?: return@collectLatest
                    val lyrics = lookUpLyrics(track, key.language) ?: return@collectLatest
                    if (mediaControlState.first().token != key.session) return@collectLatest
                    currentLyrics.value = lyrics
                    calibrateLyrics(track, lyrics, key.session)
                }
        }
    }

    /** Lyrics of the playing track: timed lines, or untimed text when only that was found. */
    private class IslandLyrics(val plain: String?, val lines: List<IslandLyricLine>?)

    /**
     * Looks the track up with the lookup shared with the Dynamic Bar and the other lyric features:
     * on the lyric servers set for the Dynamic Bar, then on LRCLIB, which scores its matches by
     * title, artist and length. Untimed lyrics are the fallback. A lookup that failed, such as
     * without a connection, is tried again later. The result is published by the caller, so a
     * lookup of a song that is no longer playing is dropped with its coroutine.
     */
    private suspend fun lookUpLyrics(track: LyricsTrack, language: String): IslandLyrics? {
        val servers = LyricsRepository.servers(context)
        while (true) {
            val result = LyricsRepository.lookUp(track, servers, context to language)
            if (result.conclusive) {
                val lyrics = result.lyrics ?: return null
                // The card shows the lines as sung, without a server's translation.
                return IslandLyrics(lyrics.plain, lyrics.lines?.let(LyricsLanguage::withoutExtras))
            }
            delay(LYRICS_RETRY_DELAY_MS)
        }
    }

    /**
     * Times the synced lyrics of [lyrics] on an eligible output route, using the first window with
     * enough line starts at normal playback speed. An offset found on that route can be reused.
     */
    private suspend fun calibrateLyrics(
        track: LyricsTrack, lyrics: IslandLyrics, session: MediaSession.Token?,
    ) {
        val parsed = ParsedLyrics(lyrics.lines.orEmpty().map { LyricLine(it.timeMs, it.text) })
        if (parsed.lines.isEmpty()) return
        // The lyrics are timed only while the session they were looked up for still plays.
        val state = mediaControlState.first()
        if (state.token != session) return
        val uid = session?.uid ?: return
        val key =
            LyricTrackKey(
                UserHandle.getUserId(uid),
                state.model?.packageName.orEmpty(),
                "${track.artist}\u0000${track.title}",
                track.durationMs,
                LyricTrackKey.contentHash(parsed.lines.joinToString("\n") { "${it.timestampMs}:${it.text}" }),
            )
        val audioManager = context.getSystemService(AudioManager::class.java) ?: return
        val starts =
            parsed.lines.filter { it.text.isNotBlank() }.map { it.timestampMs - parsed.lrcOffsetMs }
        var lastRoute: String? = null
        audioManager.lyricOutputs(uid).collectLatest { output ->
            val route = output.route ?: return@collectLatest
            if (lastRoute != null && route != lastRoute) {
                lyricAudioOffset.value = 0L
            }
            lastRoute = route
            if (output.lowLatency) return@collectLatest
            lyricOffsets[key, route]?.let {
                lyricAudioOffset.value = it
                return@collectLatest
            }
            if (!lyricAttempts.canAttempt(key, route)) return@collectLatest
            val anchor = calibrationAnchor(parsed) ?: return@collectLatest
            if (lyricPlaybackOutput(audioManager.activePlaybackConfigurations, uid) != output)
                return@collectLatest
            if (!lyricAttempts.begin(key, route)) return@collectLatest
            var completed = false
            try {
                val result = captureOffset(uid, anchor, starts) ?: return@collectLatest
                if (lyricPlaybackOutput(audioManager.activePlaybackConfigurations, uid) != output)
                    return@collectLatest
                completed = true
                if (result.accepted) {
                    lyricOffsets.put(key, route, result.offsetMs)
                    lyricAudioOffset.value = result.offsetMs
                }
            } finally {
                // Retry only on a later output notification or lyric lookup.
                if (!completed) lyricAttempts.allowRetry(key, route)
            }
        }
    }

    /** The playback at the start of the first window to capture, or null if there is none. */
    private suspend fun calibrationAnchor(parsed: ParsedLyrics): LyricPlaybackSnapshot? =
        livePlaybackInfo
            .transformLatest<PlaybackInfo?, LyricPlaybackSnapshot?> { playbackInfo ->
                if (playbackInfo == null || !playbackInfo.isPlaying ||
                    playbackInfo.playbackSpeed != 1f
                ) {
                    return@transformLatest
                }
                while (true) {
                    val now = playbackInfo.snapshot()
                    val start =
                        LyricCalibrationRules.windowStart(
                            parsed.lines,
                            parsed.lrcOffsetMs,
                            now.positionMs,
                            playbackInfo.durationMs,
                        )
                    if (start == null || playbackInfo.resolvedAtMs == 0L) {
                        emit(null)
                        return@transformLatest
                    }
                    if (start <= now.positionMs) {
                        emit(now)
                        return@transformLatest
                    }
                    delay(start - now.positionMs)
                }
            }
            .first()

    /**
     * Captures the playback of [uid] from [anchor] and estimates the lyric offset in it. Null when
     * the playback jumps or stops before the capture ends.
     */
    private suspend fun captureOffset(
        uid: Int,
        anchor: LyricPlaybackSnapshot,
        lineStartsMs: List<Long>,
    ): LyricOffsetEstimator.Result? = coroutineScope {
        val interrupted = async {
            livePlaybackInfo.first { LyricCalibrationRules.cancels(anchor, it?.snapshot()) }
        }
        val estimate = async {
            try {
                val window = lyricAudioCapture.capture(uid, anchor)
                if (window == null) {
                    LyricOffsetEstimator.Result()
                } else {
                    withContext(Dispatchers.Default) {
                        LyricOffsetEstimator.estimate(
                            window.pcm,
                            window.startPositionMs,
                            lineStartsMs,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LyricOffsetEstimator.Result()
            }
        }
        // The interruption wins a tie, and a playback that changed late in the capture is checked
        // again, so an offset of a captured window that was not played straight is not kept.
        select<LyricOffsetEstimator.Result?> {
                interrupted.onAwait { null }
                estimate.onAwait { it }
            }
            .takeUnless {
                it != null &&
                    LyricCalibrationRules.cancels(anchor, livePlaybackInfo.first()?.snapshot())
            }
            .also { coroutineContext.cancelChildren() }
    }

}

private fun MediaDataModel.toMediaControlState(
    context: Context,
    activityStarter: ActivityStarter,
    activityIntentHelper: ActivityIntentHelper,
    lockscreenUserManager: NotificationLockscreenUserManager,
    keyguardStateController: KeyguardStateController,
): MediaControlState {
    val notifActions = getNotificationActions(notificationActions, activityStarter)
    val nextAction =
        playbackStateActions?.getActionById(R.id.actionNext)
            ?: playbackStateActions?.actionsOrCustom?.firstOrNull { it.isNextAction() }
            ?: notifActions.firstOrNull { it.isNextAction() }
            ?: notifActions.getOrNull(2)
    val previousAction =
        playbackStateActions?.getActionById(R.id.actionPrev)
            ?: playbackStateActions?.actionsOrCustom?.firstOrNull { it.isPrevAction() }
            ?: notifActions.firstOrNull { it.isPrevAction() }
            ?: notifActions.getOrNull(0)
    val playOrPauseAction =
        playbackStateActions?.getActionById(R.id.actionPlayPause)
            ?: playbackStateActions?.actionsOrCustom?.firstOrNull { it.isPlayOrPauseAction() }
            ?: notifActions.firstOrNull { it.isPlayOrPauseAction() }
            ?: notifActions.getOrNull(1)

    return MediaControlState(
        model =
            MediaControlChipModel(
                packageName = packageName,
                sessionToken = token,
                appIcon = appIcon,
                artworkIcon = background ?: appIcon,
                appName = appName,
                artistName = subtitle,
                songName = title,
                playOrPause = playOrPauseAction,
                nextAction = nextAction,
                previousAction = previousAction,
                customActions =
                    playbackStateActions?.let { buttons ->
                        listOfNotNull(buttons.custom0, buttons.custom1)
                    } ?: notifActions.filterNot {
                        it == previousAction || it == playOrPauseAction || it == nextAction
                    }.take(2),
                openApp =
                    clickIntent.toAction(
                        activityStarter = activityStarter,
                        activityIntentHelper = activityIntentHelper,
                        lockscreenUserManager = lockscreenUserManager,
                        keyguardStateController = keyguardStateController,
                    ),
                seekTo = token.toSeekAction(context),
                durationMs = durationMs,
                positionMs = positionMs,
                canBeScrubbed = canBeScrubbed,
                isPlaying = state is MediaSessionState.Playing || state is MediaSessionState.Buffering,
                isPaused = state is MediaSessionState.Paused,
            ),
        token = token,
        outputDevice = outputDevice,
        isResume = isResume,
        appUid = appUid,
    )
}

private fun MediaData.toMediaControlState(
    context: Context,
    activityStarter: ActivityStarter,
    activityIntentHelper: ActivityIntentHelper,
    lockscreenUserManager: NotificationLockscreenUserManager,
    keyguardStateController: KeyguardStateController,
): MediaControlState {
    val openApp =
        clickIntent.toAction(
            activityStarter = activityStarter,
            activityIntentHelper = activityIntentHelper,
            lockscreenUserManager = lockscreenUserManager,
            keyguardStateController = keyguardStateController,
        )
    val appIcon =
        appIcon?.loadUiIcon(
            context = context,
            contentDescription = ContentDescription.Loaded(app),
        )
    val artworkIcon =
        artwork?.loadUiIcon(
            context = context,
            contentDescription =
                ContentDescription.Loaded(listOfNotNull(artist, song).joinToString(" - ")),
        ) ?: appIcon
    val notifActions = getNotificationActions(actions, activityStarter)
    val nextAction =
        semanticActions?.getActionById(R.id.actionNext)
            ?: semanticActions?.actionsOrCustom?.firstOrNull { it.isNextAction() }
            ?: notifActions.firstOrNull { it.isNextAction() }
            ?: notifActions.getOrNull(2)
    val previousAction =
        semanticActions?.getActionById(R.id.actionPrev)
            ?: semanticActions?.actionsOrCustom?.firstOrNull { it.isPrevAction() }
            ?: notifActions.firstOrNull { it.isPrevAction() }
            ?: notifActions.getOrNull(0)
    val playOrPauseAction =
        semanticActions?.getActionById(R.id.actionPlayPause)
            ?: semanticActions?.actionsOrCustom?.firstOrNull { it.isPlayOrPauseAction() }
            ?: notifActions.firstOrNull { it.isPlayOrPauseAction() }
            ?: notifActions.getOrNull(1)

    return MediaControlState(
        model =
            MediaControlChipModel(
                packageName = packageName,
                sessionToken = token,
                appIcon = appIcon,
                artworkIcon = artworkIcon,
                appName = app,
                artistName = artist,
                songName = song,
                playOrPause = playOrPauseAction,
                nextAction = nextAction,
                previousAction = previousAction,
                customActions =
                    semanticActions?.let { buttons ->
                        listOfNotNull(buttons.custom0, buttons.custom1)
                    } ?: notifActions.filterNot {
                        it == previousAction || it == playOrPauseAction || it == nextAction
                    }.take(2),
                openApp = openApp,
                seekTo = token.toSeekAction(context),
                durationMs = 0L,
                positionMs = 0L,
                canBeScrubbed = false,
                isPlaying = playOrPauseAction.isPauseAction(),
                isPaused = token == null && this.isPlaying == false,
            ),
        token = token,
        outputDevice = device,
        isResume = resumption,
        appUid = appUid,
    )
}

private val MediaButton.actionsOrCustom: List<MediaAction>
    get() = listOfNotNull(playOrPause, nextOrCustom, prevOrCustom, custom0, custom1)

private fun MediaAction?.isPlayOrPauseAction(): Boolean {
    val description = this?.contentDescription ?: return false
    return isPlayAction() || isPauseAction()
}

private fun MediaAction?.isPlayAction(): Boolean {
    val description = this?.contentDescription ?: return false
    return description.toString().lowercase().contains("play")
}

private fun MediaAction?.isPauseAction(): Boolean {
    val description = this?.contentDescription ?: return false
    return description.toString().lowercase().contains("pause")
}

private fun MediaAction?.isNextAction(): Boolean {
    val description = this?.contentDescription ?: return false
    return description.toString().lowercase().contains("next")
}

private fun MediaAction?.isPrevAction(): Boolean {
    val description = this?.contentDescription ?: return false
    val text = description.toString().lowercase()
    return text.contains("previous") || text.contains("prev")
}

private fun android.graphics.drawable.Icon?.loadUiIcon(
    context: Context,
    contentDescription: ContentDescription?,
): UiIcon? {
    return this?.loadDrawable(context)?.let { UiIcon.Loaded(it, contentDescription) }
}

private fun PendingIntent?.toAction(
    activityStarter: ActivityStarter,
    activityIntentHelper: ActivityIntentHelper,
    lockscreenUserManager: NotificationLockscreenUserManager,
    keyguardStateController: KeyguardStateController,
): (() -> Unit)? {
    return this?.let { pendingIntent ->
        {
            val showOverLockscreen =
                keyguardStateController.isShowing &&
                    activityIntentHelper.wouldPendingShowOverLockscreen(
                        pendingIntent,
                        lockscreenUserManager.currentUserId,
                    )

            if (showOverLockscreen) {
                activityStarter.startPendingIntentMaybeDismissingKeyguard(
                    pendingIntent,
                    null,
                    null,
                )
            } else {
                activityStarter.postStartActivityDismissingKeyguard(pendingIntent, null)
            }
        }
    }
}

private fun MediaSession.Token?.toSeekAction(context: Context): ((Long) -> Unit)? {
    return this?.let { token ->
        { targetPositionMs ->
            runCatching {
                MediaController(context, token)
                    .transportControls
                    .seekTo(targetPositionMs.coerceAtLeast(0L))
            }
        }
    }
}

private fun MediaSession.Token?.playbackInfoFlow(context: Context): Flow<PlaybackInfo?> {
    if (this == null) {
        return flowOf(null)
    }
    return callbackFlow {
        val controller =
            runCatching { MediaController(context, this@playbackInfoFlow) }.getOrNull()
                ?: run {
                    trySend(null)
                    close()
                    return@callbackFlow
                }
        var poller: Job? = null

        fun updatePolling(playbackInfo: PlaybackInfo) {
            if (playbackInfo.isPlaying) {
                if (poller?.isActive == true) {
                    return
                }
                poller =
                    launch {
                        while (isActive) {
                            delay(PLAYBACK_POSITION_POLL_INTERVAL_MS)
                            trySend(controller.resolvePlaybackInfo(context))
                        }
                    }
            } else {
                poller?.cancel()
                poller = null
            }
        }

        fun dispatchPlaybackInfo() {
            val playbackInfo = controller.resolvePlaybackInfo(context)
            trySend(playbackInfo)
            updatePolling(playbackInfo)
        }

        val callback =
            object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    dispatchPlaybackInfo()
                }

                override fun onMetadataChanged(metadata: MediaMetadata?) {
                    dispatchPlaybackInfo()
                }

                override fun onSessionDestroyed() {
                    trySend(null)
                    close()
                }
            }

        controller.registerCallback(callback, Handler(Looper.getMainLooper()))
        dispatchPlaybackInfo()

        awaitClose {
            poller?.cancel()
            runCatching { controller.unregisterCallback(callback) }
        }
    }
}

private fun MediaController.resolvePlaybackInfo(context: Context): PlaybackInfo {
    val metadata = metadata
    val playbackState = playbackState
    val durationMs =
        metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L
    val isPlaying = playbackState?.isActivePlaybackState() == true
    val transportControls = transportControls

    val playOrPauseAction =
        playbackState?.toPlayPauseAction(context = context, controller = this)
            ?: if (isPlaying) {
                MediaAction(
                    icon = context.getDrawable(R.drawable.ic_media_pause_button),
                    action = Runnable { transportControls.pause() },
                    contentDescription = context.getString(R.string.controls_media_button_pause),
                    background = context.getDrawable(R.drawable.ic_media_pause_button_container),
                )
            } else {
                MediaAction(
                    icon = context.getDrawable(R.drawable.ic_media_play_button),
                    action = Runnable { transportControls.play() },
                    contentDescription = context.getString(R.string.controls_media_button_play),
                    background = context.getDrawable(R.drawable.ic_media_play_button_container),
                )
            }

    val nextAction =
        MediaAction(
            icon = context.getDrawable(R.drawable.ic_skip_next_filled),
            action = Runnable { transportControls.skipToNext() },
            contentDescription = context.getString(R.string.controls_media_button_next),
            background = null,
        )

    val previousAction =
        MediaAction(
            icon = context.getDrawable(R.drawable.ic_skip_previous_filled),
            action = Runnable { transportControls.skipToPrevious() },
            contentDescription = context.getString(R.string.controls_media_button_prev),
            background = null,
        )

    return PlaybackInfo(
        songName = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE),
        artistName =
            metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
        resolvedAtMs =
            if (playbackState != null && playbackState.lastPositionUpdateTime > 0) {
                SystemClock.elapsedRealtime()
            } else {
                0L
            },
        playbackSpeed =
            if (playbackState != null && NotificationMediaManager.isPlayingState(playbackState.state))
                playbackState.playbackSpeed
            else 0f,
        durationMs = durationMs,
        positionMs = playbackState?.computeActualPosition(durationMs) ?: 0L,
        canSeek =
            (playbackState?.actions?.and(PlaybackState.ACTION_SEEK_TO) != 0L || durationMs > 0L) && durationMs > 0L,
        isPlaying = isPlaying,
        isPaused = playbackState?.state == PlaybackState.STATE_PAUSED,
        playOrPause = playOrPauseAction,
        nextAction = nextAction,
        previousAction = previousAction,
        customActions =
            playbackState?.customActions.orEmpty().take(2).map { customAction ->
                MediaAction(
                    icon = runCatching {
                        android.graphics.drawable.Icon.createWithResource(packageName, customAction.icon)
                            .loadDrawable(context)
                    }.getOrNull(),
                    action = Runnable {
                        transportControls.sendCustomAction(customAction, customAction.extras)
                    },
                    contentDescription = customAction.name,
                    background = null,
                )
            },
        heartAction = heartAction(context, metadata, playbackState),
    )
}

/**
 * A heart for a session that rates tracks with hearts, so an app without a button of its own for
 * it still gets one. The rating comes from the user rating of the track, and the heart sets the
 * opposite through the session.
 */
private fun MediaController.heartAction(
    context: Context,
    metadata: MediaMetadata?,
    playbackState: PlaybackState?,
): MediaAction? {
    val rating =
        metadata?.getRating(MediaMetadata.METADATA_KEY_USER_RATING)
            ?.takeIf { it.ratingStyle == Rating.RATING_HEART }
    val canRate =
        ratingType == Rating.RATING_HEART &&
            ((playbackState?.actions ?: 0L) and PlaybackState.ACTION_SET_RATING) != 0L
    if (rating == null && !canRate) return null
    val hearted = rating?.hasHeart() == true
    val controls = transportControls
    return MediaAction(
        icon =
            context.getDrawable(
                if (hearted) R.drawable.ic_heart else R.drawable.ic_media_heart_outline
            ),
        action = Runnable { controls.setRating(Rating.newHeartRating(!hearted)) },
        contentDescription =
            context.getString(
                if (hearted) R.string.accessibility_control_change_unfavorite
                else R.string.accessibility_control_change_favorite
            ),
        background = null,
    )
}

private fun PlaybackState.computeActualPosition(durationMs: Long): Long =
    LyricTiming.position(
        position, lastPositionUpdateTime, SystemClock.elapsedRealtime(), playbackSpeed,
        NotificationMediaManager.isPlayingState(state), durationMs,
    )

private fun PlaybackState.toPlayPauseAction(
    context: Context,
    controller: MediaController,
): MediaAction? {
    return when {
        NotificationMediaManager.isPlayingState(state) && supportsPlaybackAction(PlaybackState.ACTION_PAUSE) ->
            MediaAction(
                icon = context.getDrawable(R.drawable.ic_media_pause_button),
                action = Runnable { controller.togglePlayPause() },
                contentDescription = context.getString(R.string.controls_media_button_pause),
                background = context.getDrawable(R.drawable.ic_media_pause_button_container),
            )
        supportsPlaybackAction(PlaybackState.ACTION_PLAY) ->
            MediaAction(
                icon = context.getDrawable(R.drawable.ic_media_play_button),
                action = Runnable { controller.togglePlayPause() },
                contentDescription = context.getString(R.string.controls_media_button_play),
                background = context.getDrawable(R.drawable.ic_media_play_button_container),
            )
        else -> null
    }
}

// The action outlives the playback state it was built for, so decide at click time.
private fun MediaController.togglePlayPause() {
    if (playbackState?.let { NotificationMediaManager.isPlayingState(it.state) } == true) {
        transportControls.pause()
    } else {
        transportControls.play()
    }
}

private fun PlaybackState.supportsPlaybackAction(@PlaybackState.Actions action: Long): Boolean {
    if (
        (action == PlaybackState.ACTION_PLAY || action == PlaybackState.ACTION_PAUSE) &&
            (actions and PlaybackState.ACTION_PLAY_PAUSE) != 0L
    ) {
        return true
    }
    return (actions and action) != 0L
}

private fun PlaybackState.isActivePlaybackState(): Boolean {
    return state == PlaybackState.STATE_PLAYING ||
        state == PlaybackState.STATE_BUFFERING ||
        state == PlaybackState.STATE_FAST_FORWARDING ||
        state == PlaybackState.STATE_REWINDING ||
        state == PlaybackState.STATE_SKIPPING_TO_NEXT ||
        state == PlaybackState.STATE_SKIPPING_TO_PREVIOUS
}

private data class PlaybackInfo(
    val songName: String?,
    val artistName: String?,
    /**
     * When [positionMs] was read, on the [SystemClock.elapsedRealtime] clock, or 0 when the session
     * does not report when its position was last updated.
     */
    val resolvedAtMs: Long,
    val durationMs: Long,
    val positionMs: Long,
    val canSeek: Boolean,
    val isPlaying: Boolean,
    val isPaused: Boolean,
    /** Speed [positionMs] advances at, or 0 when the session is not playing. */
    val playbackSpeed: Float = 0f,
    val playOrPause: MediaAction?,
    val nextAction: MediaAction?,
    val previousAction: MediaAction?,
    val customActions: List<MediaAction>,
    val heartAction: MediaAction? = null,
)

/** The position now, as it runs on from the poll at [PlaybackInfo.resolvedAtMs]. */
private fun PlaybackInfo.snapshot(): LyricPlaybackSnapshot {
    val nowMs = SystemClock.elapsedRealtime()
    return LyricPlaybackSnapshot(
        LyricTiming.position(positionMs, resolvedAtMs, nowMs, playbackSpeed, isPlaying, durationMs),
        nowMs,
        isPlaying,
        playbackSpeed,
    )
}

private data class LyricPlaybackOutput(val route: String?, val lowLatency: Boolean)

private fun lyricPlaybackOutput(
    configs: List<AudioPlaybackConfiguration>,
    uid: Int,
): LyricPlaybackOutput {
    val players =
        configs.filter {
            it.clientUid == uid &&
                it.isActive &&
                it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA
        }
    return LyricPlaybackOutput(playerRoute(players), LyricAudioCapture.hasLowLatencyOutput(players))
}

/** The output devices of the supplied players, or null when none have a known route. */
private fun playerRoute(players: List<AudioPlaybackConfiguration>): String? =
    players
        .flatMap { it.audioDeviceInfos }
        .filter { it.type != AudioDeviceInfo.TYPE_REMOTE_SUBMIX }
        .map { it.id }
        .distinct()
        .sorted()
        .joinToString(",")
        .takeIf { it.isNotEmpty() }

/** Observe route eligibility even after the current track has a measured offset. */
private fun AudioManager.lyricOutputs(uid: Int): Flow<LyricPlaybackOutput> =
    callbackFlow<Pair<List<AudioPlaybackConfiguration>, Set<Int>>> {
        // The callbacks and initial publication share a handler. Route resolution runs downstream.
        var latestConfigs: List<AudioPlaybackConfiguration>? = null
        var outputDevices = emptySet<Int>()
        fun publish() {
            latestConfigs?.let { trySend(it to outputDevices) }
        }
        val playback =
            object : AudioManager.AudioPlaybackCallback() {
                override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
                    latestConfigs = configs
                    publish()
                }
            }
        val devices =
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
                    outputDevices = outputDevices + added.filter {
                        it.isSink && it.type != AudioDeviceInfo.TYPE_REMOTE_SUBMIX
                    }.map { it.id }
                    publish()
                }

                override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
                    outputDevices = outputDevices - removed.map { it.id }
                    publish()
                }
            }
        val handler = Handler(Looper.getMainLooper())
        registerAudioPlaybackCallback(playback, handler)
        registerAudioDeviceCallback(devices, handler)
        val initialConfigs = activePlaybackConfigurations
        handler.post {
            if (latestConfigs == null) {
                latestConfigs = initialConfigs
                publish()
            }
        }
        awaitClose {
            unregisterAudioPlaybackCallback(playback)
            unregisterAudioDeviceCallback(devices)
        }
    }
        .map { (configs, devices) -> lyricPlaybackOutput(configs, uid) to devices }
        .distinctUntilChanged()
        .map { (output, _) -> output }

/**
 * The line of [parsed] playing, at the poll [playbackInfo] and then at each line boundary, as the
 * position runs on from the poll. [offsetMs] delays the lines.
 */
private fun lyricTimeline(
    parsed: ParsedLyrics,
    plainLyrics: String?,
    playbackInfo: PlaybackInfo?,
    offsetMs: Long,
): Flow<LyricState> = flow {
    val playing = playbackInfo?.isPlaying == true
    val speed = playbackInfo?.playbackSpeed ?: 0f
    val durationMs = playbackInfo?.durationMs ?: 0L
    while (true) {
        val positionMs =
            playbackInfo?.let {
                LyricTiming.position(
                    it.positionMs,
                    it.resolvedAtMs,
                    SystemClock.elapsedRealtime(),
                    speed,
                    playing,
                    durationMs,
                )
            } ?: 0L
        emit(
            LyricState(
                lines = parsed.lines,
                activeIndex = LyricTiming.activeIndex(parsed.lines, positionMs, offsetMs),
                plainLyrics = plainLyrics,
                isPlaying = playing,
            )
        )
        val nextMs =
            LyricTiming.nextDelayMs(
                parsed.lines,
                positionMs,
                offsetMs,
                speed,
                playing && (playbackInfo?.resolvedAtMs ?: 0L) > 0L,
                durationMs,
            ) ?: break
        delay(nextMs)
    }
}

private typealias LyricsRequest = LyricLookupKey<MediaSession.Token>

private data class MediaControlState(
    val model: MediaControlChipModel?,
    val token: MediaSession.Token?,
    val outputDevice: MediaDeviceData? = null,
    val isResume: Boolean = false,
    val appUid: Int = -1,
) {
    companion object {
        val Hidden = MediaControlState(model = null, token = null)
    }
}

private fun MediaControlChipModel.withPlaybackInfo(playbackInfo: PlaybackInfo?): MediaControlChipModel {
    if (playbackInfo == null) {
        return this
    }
    return copy(
        playOrPause = playbackInfo.playOrPause ?: playOrPause,
        nextAction = playbackInfo.nextAction ?: nextAction,
        previousAction = playbackInfo.previousAction ?: previousAction,
        durationMs = durationMs.takeIf { it > 0L } ?: playbackInfo.durationMs,
        positionMs = playbackInfo.positionMs,
        positionUpdatedAtMs = playbackInfo.resolvedAtMs,
        playbackSpeed = playbackInfo.playbackSpeed,
        canBeScrubbed = canBeScrubbed || playbackInfo.canSeek,
        isPlaying = playbackInfo.isPlaying,
        isPaused = playbackInfo.isPaused,
        // The app's own buttons come first; the heart only fills in for an app that has none.
        customActions =
            playbackInfo.heartAction
                ?.takeIf { playbackInfo.customActions.none { it.action != null && it.icon != null } }
                ?.let { listOf(it) + playbackInfo.customActions }
                ?: playbackInfo.customActions,
    )
}
