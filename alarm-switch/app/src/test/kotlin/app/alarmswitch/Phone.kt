package app.alarmswitch

import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.media.AudioManager
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAppWidgetManager
import org.robolectric.shadows.ShadowAudioManager
import org.robolectric.shadows.ShadowNotificationManager
import org.robolectric.shadows.ShadowTileService
import org.robolectric.shadows.ShadowViewGroup

// Things a phone does and the stand-in for one does not.

/** Lets alarms fill the screen, as Android does for alarm clocks. */
@Implements(NotificationManager::class)
class PhoneNotifications : ShadowNotificationManager() {
    @Implementation
    fun canUseFullScreenIntent() = true
}

/** Refuses to say anything about widgets, if it is told to. Whoever wants to can look at what they show. */
@Implements(AppWidgetManager::class)
class PhoneWidgets : ShadowAppWidgetManager() {
    @Implementation
    public override fun getAppWidgetIds(name: ComponentName): IntArray =
        if (broken) error("No paper") else super.getAppWidgetIds(name)

    @Implementation
    public override fun updateAppWidget(id: Int, views: RemoteViews) = shows(id, views)

    /** Android counts these. */
    @Implementation
    fun noteAppWidgetTapped(id: Int) = Unit

    companion object {
        var broken = false
        var shows: (Int, RemoteViews) -> Unit = { _, _ -> }
    }
}

/** The usual stand-in draws widgets in a way of its own. This one leaves that to Android. */
@Implements(AppWidgetHostView::class)
class PhoneWidgetView : ShadowViewGroup()

/** Lets an app change the volume only while it rings or is on the screen, and does not say so, like Android 17. */
@Implements(AudioManager::class)
class PhoneAudio : ShadowAudioManager() {
    @Implementation
    public override fun setStreamVolume(stream: Int, volume: Int, flags: Int) {
        if (listens()) super.setStreamVolume(stream, volume, flags)
    }

    companion object {
        var listens = { true }
    }
}

/** Opens the screen that a tile asks for. */
@Implements(TileService::class)
class PhoneTiles : ShadowTileService() {
    @Implementation
    fun startActivityAndCollapse(screen: PendingIntent) = screen.send()
}
