package app.alarmswitch

import android.app.NotificationManager
import android.app.PendingIntent
import android.service.quicksettings.TileService
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowNotificationManager
import org.robolectric.shadows.ShadowTileService

// Two things a phone does and the stand-in for one does not.

/** Lets alarms fill the screen, as Android does for alarm clocks. */
@Implements(NotificationManager::class)
class PhoneNotifications : ShadowNotificationManager() {
    @Implementation
    fun canUseFullScreenIntent() = true
}

/** Opens the screen that a tile asks for. */
@Implements(TileService::class)
class PhoneTiles : ShadowTileService() {
    @Implementation
    fun startActivityAndCollapse(screen: PendingIntent) = screen.send()
}
