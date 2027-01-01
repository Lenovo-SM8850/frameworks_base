// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.qs.tiles.ringer

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.compose.ui.platform.SoundEffect
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.tiles.RemixSoundTile
import com.android.systemui.qs.tiles.SoundTile

/** Keeps clicks quiet on what changes the sound mode, as [RingerModeFeedback] answers them. */
internal object QuietSoundEffect : SoundEffect {
    override fun playClickSound() {}
}

/** Answers a change of the sound mode in the new mode: with a sound, a vibration or not at all. */
class RingerModeFeedback(private val context: Context) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val vibrator = context.getSystemService(Vibrator::class.java)

    fun onModePicked(mode: Int) {
        handler.removeCallbacksAndMessages(null)
        when (mode) {
            // The streams are muted for a moment longer than the mode says.
            AudioManager.RINGER_MODE_NORMAL ->
                handler.postDelayed(
                    { audioManager?.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD) },
                    SETTLE_MS,
                )
            // After the vibration of the touch itself, which would end this one.
            AudioManager.RINGER_MODE_VIBRATE ->
                handler.postDelayed(
                    {
                        if (!isHapticOn()) return@postDelayed
                        vibrator?.vibrate(
                            VibrationEffect.get(VibrationEffect.EFFECT_DOUBLE_CLICK),
                            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH),
                        )
                    },
                    SETTLE_MS,
                )
        }
    }

    private fun isHapticOn(): Boolean =
        Settings.System.getIntForUser(
            context.contentResolver,
            Settings.System.QS_TILE_HAPTIC,
            1,
            UserHandle.USER_CURRENT,
        ) != 0

    companion object {
        private const val SETTLE_MS = 100L

        /** One for all controls, as the last change is the one to answer. */
        private val handler = Handler(Looper.getMainLooper())

        /** Whether a click on the tile changes the sound mode, so that it has no feedback of its own. */
        fun isAnsweredBy(spec: TileSpec): Boolean =
            spec.spec == SoundTile.TILE_SPEC || spec.spec == RemixSoundTile.TILE_SPEC
    }
}
