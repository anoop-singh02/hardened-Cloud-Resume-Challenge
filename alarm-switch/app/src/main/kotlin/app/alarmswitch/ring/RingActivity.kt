package app.alarmswitch.ring

import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.alarmswitch.Alarms
import app.alarmswitch.ui.Shades
import app.alarmswitch.ui.SwitchTheme

/** The alarm screen. Android opens it over the lock screen and turns the display on for it. */
class RingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val shades = Shades(Alarms.of(this).palette())
        setContent {
            // A sleepy swipe must not hide the Stop button.
            BackHandler {}
            SwitchTheme(shades) { RingScreen(onClose = ::finish, onLevel = ::brighten) }
        }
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
}
