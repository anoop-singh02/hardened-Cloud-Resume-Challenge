package app.alarmswitch

import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import android.os.UserHandle
import android.service.quicksettings.TileService
import android.text.format.DateFormat
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.AnalogClock
import android.widget.RemoteViews
import android.widget.TextClock
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.RemoteComposeWriter.HTag
import androidx.compose.remote.creation.dsl.RcProfile
import androidx.compose.remote.creation.dsl.RcProfileFlags
import androidx.compose.remote.creation.modifiers.RecordingModifier
import java.time.ZoneId
import java.util.Calendar
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAppWidgetManager
import org.robolectric.shadows.ShadowAudioManager
import org.robolectric.shadows.ShadowNotificationManager
import org.robolectric.shadows.ShadowTextView
import org.robolectric.shadows.ShadowTileService
import org.robolectric.shadows.ShadowView
import org.robolectric.shadows.ShadowViewGroup
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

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

    /** The usual stand-in adds every widget it is asked for. A home screen asks first. */
    @Implementation
    public override fun requestPinAppWidget(name: ComponentName, extras: Bundle?, added: PendingIntent?): Boolean =
        if (wanted) super.requestPinAppWidget(name, extras, added) else isRequestPinAppWidgetSupported

    @Implementation
    public override fun updateAppWidget(id: Int, views: RemoteViews) = shows(id, views)

    /** Android counts these. */
    @Implementation
    fun noteAppWidgetTapped(id: Int) = Unit

    /** For the list of widgets. The usual stand-in has only one for all of them. */
    private val pictures = mutableMapOf<ComponentName, RemoteViews>()

    @Implementation
    public override fun setWidgetPreview(name: ComponentName, categories: Int, picture: RemoteViews): Boolean {
        pictures[name] = picture
        return true
    }

    @Implementation
    public override fun getWidgetPreview(name: ComponentName, profile: UserHandle?, category: Int): RemoteViews? = pictures[name]

    companion object {
        var broken = false
        var wanted = true
        var shows: (Int, RemoteViews) -> Unit = { _, _ -> }
    }
}

/** The usual stand-in draws widgets in a way of its own. This one leaves that to Android. */
@Implements(AppWidgetHostView::class)
class PhoneWidgetView : ShadowViewGroup()

/** Shows the time that a test has set. */
@Implements(AnalogClock::class)
class PhoneClock : ShadowView() {
    @RealObject private lateinit var clock: AnalogClock

    @Implementation
    fun createClock() {
        val zone: ZoneId? = ReflectionHelpers.getField(clock, "mTimeZone")
        ReflectionHelpers.setField(clock, "mClock", Time.clock.withZone(zone ?: ZoneId.systemDefault()))
    }
}

/** So does this one. */
@Implements(TextClock::class)
class PhoneTextClock : ShadowTextView() {
    @RealObject private lateinit var clock: TextClock

    @Implementation
    fun onTimeChanged() {
        val time = Calendar.getInstance().apply { timeInMillis = Time.now().toEpochMilli() }
        clock.text = DateFormat.format(ReflectionHelpers.getField<CharSequence>(clock, "mFormat"), time)
    }
}

/** Refuses a film that is only a part of a widget, like Android 17 since its second update. */
@Implements(RemoteViews::class)
class PhoneViews {
    @RealObject private lateinit var views: RemoteViews

    @Implementation
    fun __constructor__(sizes: Map<SizeF, RemoteViews>) {
        require(sizes.values.none { it.isFilm }) { "Cannot mix RemoteViews with DrawInstructions and classic RemoteViews" }
        Shadow.invokeConstructor(RemoteViews::class.java, views, ClassParameter.from(Map::class.java, sizes))
    }

    @Implementation
    fun addView(id: Int, part: RemoteViews) {
        require(!views.isFilm && !part.isFilm) { "Cannot add a nested view that has DrawInstructions" }
        Shadow.directlyOn<Unit, RemoteViews>(
            views, RemoteViews::class.java, "addView",
            ClassParameter.from(Int::class.javaPrimitiveType, id), ClassParameter.from(RemoteViews::class.java, part),
        )
    }

    @Implementation
    fun apply(context: Context, parent: ViewGroup?): View {
        if (views.isFilm && !PhoneFilms.shows) throw RemoteViews.ActionException("What film?")
        return Shadow.directlyOn(
            views, RemoteViews::class.java, "apply",
            ClassParameter.from(Context::class.java, context), ClassParameter.from(ViewGroup::class.java, parent),
        )
    }
}

val RemoteViews.isFilm: Boolean get() = ReflectionHelpers.callInstanceMethod(this, "hasDrawInstructions")

/** Can neither make films nor show nor play them, if it is told so. */
@Implements(RemoteViews.DrawInstructions.Builder::class)
class PhoneFilms {
    @RealObject private lateinit var builder: RemoteViews.DrawInstructions.Builder

    @Implementation
    fun build(): RemoteViews.DrawInstructions {
        trouble?.let { throw it }
        if (!plays) ReflectionHelpers.setField(builder, "mInstructions", listOf(endless))
        return Shadow.directlyOn(builder, RemoteViews.DrawInstructions.Builder::class.java, "build")
    }

    companion object {
        /** What happens when somebody makes one. */
        var trouble: Throwable? = null
        var shows = true
        var plays = true

        /** Nothing seems to be wrong with this one until it is drawn. Then it takes more than Android allows. */
        private val endless: ByteArray by lazy {
            val player = RcProfile.core(docApiLevel = 6, profileFlags = RcProfileFlags.Baseline)
            RemoteComposeWriter(player.profile, HTag(Header.DOC_WIDTH, 100), HTag(Header.DOC_HEIGHT, 100)).run {
                root {
                    startCanvas(RecordingModifier().fillMaxSize())
                    startLoop(30_000f)
                    drawRect(0f, 0f, 100f, 100f)
                    endLoop()
                    endCanvas()
                }
                encodeToByteArray()
            }
        }

        fun reset() {
            trouble = null
            shows = true
            plays = true
        }
    }
}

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
