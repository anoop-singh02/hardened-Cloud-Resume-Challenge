package app.alarmswitch.ring

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.alarmswitch.Alarms
import app.alarmswitch.core.Where
import app.alarmswitch.ui.Shades
import app.alarmswitch.ui.SwitchTheme

/**
 * The alarm screen. Android opens it over the lock screen and turns the display on for it. "I'm up"
 * outside the app opens it too, because it has to say, or ask, what that leads to.
 *
 * It is dark and leaves the brightness to the phone, because it is the first thing that somebody
 * sees who has just been asleep.
 */
class RingActivity : ComponentActivity() {
    private var said by mutableStateOf<After?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (savedInstanceState == null) take(intent)
        val shades = Shades(Alarms.of(this).palette())
        setContent {
            // A sleepy swipe must not hide the Stop button.
            BackHandler {}
            SwitchTheme(shades) { RingScreen(said, onClose = ::finish) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    private fun take(intent: Intent) {
        if (intent.action == ASK) said = Alarms.of(this).imUp(Where.valueOf(intent.identifier!!))
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_VOLUME_UP -> true.also { RingService.nudge(+10) }
        KeyEvent.KEYCODE_VOLUME_DOWN -> true.also { RingService.nudge(-10) }
        else -> super.onKeyDown(keyCode, event)
    }

    companion object {
        private const val ASK = "app.alarmswitch.ASK"

        /** "I'm up", said [where]. Before a morning begins it asks whether to switch that off. */
        fun ask(context: Context, where: Where): PendingIntent = PendingIntent.getActivity(
            context, 0, Intent(context, RingActivity::class.java).setAction(ASK).setIdentifier(where.name),
            PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
