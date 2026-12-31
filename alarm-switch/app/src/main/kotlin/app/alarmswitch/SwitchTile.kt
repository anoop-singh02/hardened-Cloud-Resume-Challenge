package app.alarmswitch

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.alarmswitch.core.Where
import app.alarmswitch.core.Why
import app.alarmswitch.core.face
import app.alarmswitch.ring.RingActivity
import app.alarmswitch.ring.RingService
import app.alarmswitch.ui.MainActivity
import java.time.ZoneId

/** The same switch in Quick Settings, one swipe down from anywhere. */
class SwitchTile : TileService() {
    override fun onStartListening() = show()

    override fun onClick() {
        val alarms = Alarms.of(this)
        val face = face()
        when {
            RingService.ringing.value != null -> RingService.stop(Where.TILE)
            // A second tap on Stop must not be taken for one on the switch.
            RingService.justStopped -> Unit
            face.why == Why.EMPTY -> startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
            face.begun || face.soon -> startActivityAndCollapse(RingActivity.ask(this, Where.TILE))
            else -> alarms.switch(!face.on, Where.TILE)
        }
        show()
    }

    private fun face() = Alarms.of(this).book.value.face(Time.now(), ZoneId.systemDefault(), wording())

    private fun show() {
        val tile = qsTile ?: return
        val face = face()
        tile.state = if (face.on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_name)
        tile.subtitle = when {
            RingService.ringing.value != null -> "Ringing, tap to stop"
            face.on -> "${face.day} ${face.digits} ${face.half}".trim()
            else -> face.headline
        }
        tile.updateTile()
    }

    companion object {
        fun redraw(context: Context) = requestListeningState(context, ComponentName(context, SwitchTile::class.java))
    }
}
