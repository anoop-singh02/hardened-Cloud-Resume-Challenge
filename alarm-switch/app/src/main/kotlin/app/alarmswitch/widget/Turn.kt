package app.alarmswitch.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.alarmswitch.R
import app.alarmswitch.TapReceiver
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Palette.Companion.WHITE
import app.alarmswitch.core.Scene
import app.alarmswitch.core.Where
import app.alarmswitch.core.Why
import app.alarmswitch.core.faded
import app.alarmswitch.core.over
import app.alarmswitch.ring.RingActivity
import app.alarmswitch.tap
import app.alarmswitch.ui.MainActivity

/**
 * What one tap on a widget does. While an alarm rings it stops that one. From shortly before the first alarm
 * of a morning until the last it never switches anything off by itself, so no tap can do any harm.
 */
internal class Turn(context: Context, scene: Scene, private val palette: Palette) {
    private val face = scene.face
    private val stops = scene.ringing != null

    /** What to call it while it is no switch, or null. */
    val word: String? = if (stops) "Stop" else if (face.begun) "I'm up" else null

    val onTap: PendingIntent = when {
        stops -> tap(context, TapReceiver.STOP, Where.WIDGET)
        face.begun || face.soon -> RingActivity.ask(context, Where.WIDGET)
        face.why == Why.EMPTY -> openApp(context)
        else -> tap(context, if (face.on) TapReceiver.SWITCH_OFF else TapReceiver.SWITCH_ON, Where.WIDGET)
    }

    /** For screen readers, if the whole widget does this. */
    val spoken: String = "${scene.ringing ?: "${face.headline}. ${face.detail}"}. " +
        (word ?: if (face.why == Why.EMPTY) "Set up" else "Switch ${if (face.on) "off" else "on"}")

    /** Puts a button with that [word] where the switch usually is. It is bright only while an alarm rings. */
    fun put(sheet: Sheet) =
        sheet.pill(R.id.pill, word, if (stops) palette.ink else WHITE, if (stops) palette.sun else WHITE.faded(0.12f).over(palette.ink), onTap)
}

internal fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
    context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
)
