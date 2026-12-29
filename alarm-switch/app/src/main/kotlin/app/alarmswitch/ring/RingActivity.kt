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
 * outside the app opens it too, because it asks before it switches anything off.
 */
class RingActivity : ComponentActivity() {
    private var asked by mutableStateOf<Asked?>(null)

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
            SwitchTheme(shades) { RingScreen(asked, onClose = ::finish, onLevel = ::brighten) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    private fun take(intent: Intent) {
        if (intent.action != ASK) return
        val where = Where.valueOf(intent.identifier!!)
        RingService.stop(where)
        asked = Asked(where)
    }

    /** The screen brightens along with the sound, like a lamp being turned up. Null hands it back. */
    private fun brighten(level: Float?) {
        window.attributes = window.attributes.apply {
            screenBrightness = if (level == null) {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            } else {
                0.05f + 0.75f * level / 100
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_VOLUME_UP -> true.also { RingService.nudge(+10) }
        KeyEvent.KEYCODE_VOLUME_DOWN -> true.also { RingService.nudge(-10) }
        else -> super.onKeyDown(keyCode, event)
    }

    companion object {
        private const val ASK = "app.alarmswitch.ASK"

        /** "I'm up", said [where]. Stops the alarm that is ringing, if any, and asks about the ones after it. */
        fun ask(context: Context, where: Where): PendingIntent = PendingIntent.getActivity(
            context, 0, Intent(context, RingActivity::class.java).setAction(ASK).setIdentifier(where.name),
            PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
