package app.alarmswitch.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.alarmswitch.TapReceiver
import app.alarmswitch.core.Scene
import app.alarmswitch.core.Where
import app.alarmswitch.core.Why
import app.alarmswitch.ring.RingActivity
import app.alarmswitch.tap
import app.alarmswitch.ui.MainActivity

/**
 * What one tap on a widget does. While an alarm rings it stops that one, and until the last alarm of
 * the morning it asks before it switches off the rest, so a second tap can never do any harm.
 */
internal class Turn(context: Context, scene: Scene) {
    private val face = scene.face

    /** What to call it while it is no switch, or null. */
    val word: String? = if (scene.ringing != null) "Stop" else if (face.begun) "I'm up" else null

    val onTap: PendingIntent = when {
        scene.ringing != null -> tap(context, TapReceiver.STOP, Where.WIDGET)
        face.begun -> RingActivity.ask(context, Where.WIDGET)
        face.why == Why.EMPTY -> openApp(context)
        else -> tap(context, if (face.on) TapReceiver.SWITCH_OFF else TapReceiver.SWITCH_ON, Where.WIDGET)
    }

    /** For screen readers, if the whole widget does this. */
    val spoken: String = "${scene.ringing ?: "${face.headline}. ${face.detail}"}. " +
        (word ?: if (face.why == Why.EMPTY) "Set up" else "Switch ${if (face.on) "off" else "on"}")
}

internal fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
    context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
)
