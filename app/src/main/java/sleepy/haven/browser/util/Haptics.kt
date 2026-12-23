package sleepy.haven.browser.util

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/**
 * Haptic helpers mapping the iOS feedback generators:
 *  - UISelectionFeedbackGenerator.selectionChanged → CLOCK_TICK
 *  - UINotificationFeedbackGenerator(.success)     → CONFIRM
 *  - UINotificationFeedbackGenerator(.error)       → REJECT
 */
object Haptics {
    enum class Kind { SELECTION, CLICK, CONFIRM, REJECT }

    fun perform(context: Context, kind: Kind) {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return

        if (!vibrator.hasVibrator()) return
        runCatching {
            when (kind) {
                Kind.SELECTION -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
                    } else {
                        vibrator.vibrate(VibrationEffect.createOneShot(8, 64))
                    }
                }
                Kind.CLICK, Kind.CONFIRM -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
                    } else {
                        vibrator.vibrate(VibrationEffect.createOneShot(18, 160))
                    }
                }
                Kind.REJECT -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK))
                    } else {
                        vibrator.vibrate(VibrationEffect.createOneShot(34, 220))
                    }
                }
            }
        }
    }

    /**
     * The same feedback through the view, which follows the phone's own
     * "touch feedback" setting: someone who turned vibration on touch off
     * gets none. Used for everything that happens on a touch.
     */
    @Volatile
    private var lastViewHapticAt = 0L

    fun perform(view: View, kind: Kind) {
        // One touch can reach here twice (the button's own call and the press
        // feedback every button gets): the second is dropped.
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastViewHapticAt < 80) return
        lastViewHapticAt = now
        val constant = when (kind) {
            Kind.SELECTION -> HapticFeedbackConstants.CLOCK_TICK
            Kind.CLICK -> HapticFeedbackConstants.VIRTUAL_KEY
            Kind.CONFIRM ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
                else HapticFeedbackConstants.VIRTUAL_KEY
            Kind.REJECT ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.REJECT
                else HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(constant)
    }

    /** Selection ticks respect the system "touch feedback" volume on some devices. */
    fun isSilentMode(context: Context): Boolean {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return audio.ringerMode != AudioManager.RINGER_MODE_NORMAL
    }
}

/** Haptics bound to the view they are played on. */
class Haptic(private val view: View) {
    /** A button pressed. */
    fun click() = Haptics.perform(view, Haptics.Kind.CLICK)

    /** A step between choices, or a page passing by. */
    fun tick() = Haptics.perform(view, Haptics.Kind.SELECTION)

    /** Something done: a long press taking effect. */
    fun confirm() = Haptics.perform(view, Haptics.Kind.CONFIRM)
}

@Composable
fun rememberHaptic(): Haptic {
    val view = LocalView.current
    return remember(view) { Haptic(view) }
}
