package app.alarmswitch.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration.ORIENTATION_LANDSCAPE
import android.os.Build
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.BAKLAVA
import android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import android.util.SizeF
import android.view.accessibility.AccessibilityManager
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import app.alarmswitch.Alarms
import app.alarmswitch.BuildConfig
import app.alarmswitch.R
import app.alarmswitch.TAG
import app.alarmswitch.Time
import app.alarmswitch.aside
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Scene
import app.alarmswitch.core.Why
import app.alarmswitch.core.scene
import app.alarmswitch.ring.RingService
import app.alarmswitch.wording
import java.time.ZoneId

/** The kinds of widgets there are. */
internal enum class Kind(
    val provider: Class<out AppWidgetProvider>,
    @StringRes val title: Int,
    @StringRes val description: Int,
    /** In case the home screen does not say how large it is. */
    val usualSize: SizeF,
    val drawing: (Context, Scene, Palette) -> WidgetDrawing,
    /** Whether it tells the time, which goes on while nothing else changes. */
    val ticks: Boolean = false,
) {
    SWITCH(SwitchWidget::class.java, R.string.switch_name, R.string.switch_description, SizeF(360f, 96f), ::SwitchDrawing),
    SUNRISE(SunriseWidget::class.java, R.string.sunrise_name, R.string.sunrise_description, SizeF(360f, 204f), ::SwitchDrawing),
    CLOCK(
        ClockWidget::class.java, R.string.clock_name, R.string.clock_description, SizeF(360f, 204f),
        { context, scene, palette -> SwitchDrawing(context, scene, palette, clock = true) }, ticks = true,
    ),
    DIAL(SunWidget::class.java, R.string.dial_name, R.string.dial_description, SizeF(172f, 172f), ::DialDrawing, ticks = true),
    WEEK(WeekWidget::class.java, R.string.week_name, R.string.week_description, SizeF(360f, 96f), ::WeekDrawing),
    BUTTON(ButtonWidget::class.java, R.string.button_name, R.string.button_description, SizeF(76f, 96f), ::SwitchDrawing),
}

/**
 * All widgets on the home screen. When something changes they get a film that leads from what they
 * showed to what is true now, and as soon as it is over a still picture takes its place. So everything
 * that lasts is drawn the plain way, which has to work on any phone, and only the way there is not.
 */
internal object Widgets {
    /** Longer than any film. */
    private const val FILM_MILLIS = 3_000L

    private val main = Handler(Looper.getMainLooper())

    /** The film that has not made way for a still picture yet. */
    private var playing: Playing? = null

    private class Playing(val scene: Scene, val colours: Int, val until: Long)

    /** Whatever goes wrong here ends here. The alarms must not suffer from it. */
    fun redraw(context: Context, moving: Boolean = true) {
        val alarms = Alarms.of(context)
        alarms.aside("Drawing the widgets") { redraw(context, alarms, moving) }
    }

    @Synchronized
    private fun redraw(context: Context, alarms: Alarms, moving: Boolean) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val placed = Kind.entries.associateWith { manager.ids(context, it) }.filterValues { it.isNotEmpty() }
        if (placed.isEmpty()) return
        val scene = alarms.book.value.scene(Time.now(), ZoneId.systemDefault(), context.wording(), RingService.ringing.value)
        val palette = alarms.palette()
        val colours = palette.hashCode()
        // One change often leads to several calls. They must not cut off the film that shows it.
        if (moving && playing?.let { it.scene == scene && it.colours == colours && SystemClock.uptimeMillis() < it.until } == true) return
        if (playing != null) alarms.scheduler.widgetsHaveSettled()
        playing = null

        val old = alarms.memory.shown
        val from = old?.first?.takeIf { moving && old.second == colours && it != scene && maySeeIt(context, it, scene) }
        for ((kind, ids) in placed) {
            val drawing = kind.drawing(context, scene, palette)
            val before = from?.let { kind.drawing(context, it, palette) }?.takeIf { it.shown != drawing.shown }
            for (id in ids) {
                val sizes = manager.sizes(id, kind)
                val plays = SDK_INT >= BAKLAVA && before != null &&
                    attempt { manager.updateAppWidget(id, drawing.film(before, seen(context, sizes), Time.now())) }
                if (!plays) manager.updateAppWidget(id, drawing.still(sizes))
            }
        }
        if (old?.first != scene || old.second != colours) alarms.memory.shown = scene to colours
        if (from != null) {
            val film = Playing(scene, colours, SystemClock.uptimeMillis() + FILM_MILLIS)
            playing = film
            // A clock in a film stands still, and must not stay there.
            if (placed.keys.any { it.ticks }) alarms.scheduler.settleWidgets()
            main.postDelayed({ if (isPlaying(film)) redraw(context, moving = false) }, FILM_MILLIS)
        }
    }

    /** False if something has changed since, and another film shows that or a still picture. */
    @Synchronized
    private fun isPlaying(film: Playing) = playing === film

    /** Whether a film from [before] to [now] makes sense: only if somebody is looking, and wide awake. */
    private fun maySeeIt(context: Context, before: Scene, now: Scene): Boolean =
        !before.morning && !now.morning && context.getSystemService(PowerManager::class.java).isInteractive &&
            // Whoever finds their way by touch would lose their place in the widget.
            !context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled && canMove(context)

    /** Whether this phone can play films, and its owner likes to see things move. */
    fun canMove(context: Context): Boolean =
        SDK_INT >= BAKLAVA && RemoteViews.DrawInstructions.getSupportedVersion() >= FILM_VERSION &&
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0 &&
            hasRehearsed(context.applicationContext)

    /**
     * Whether films look right on this phone. The app finds out before anybody sees one, and does so again
     * whenever there is a new version of it, or of Android.
     */
    @RequiresApi(BAKLAVA)
    private fun hasRehearsed(context: Context): Boolean {
        val memory = Alarms.of(context).memory
        val version = "${BuildConfig.VERSION_NAME} on ${Build.FINGERPRINT}"
        memory.rehearsal?.takeIf { it.version == version }?.let { return it.wrong == null }
        // Views belong on this thread.
        if (!Looper.getMainLooper().isCurrentThread) {
            main.post { hasRehearsed(context) }
            return false
        }
        // Should this end the app, there will be no second time.
        memory.rehearsal = Rehearsal(version, "It ended the app")
        val wrong = try {
            rehearse(context)
        } catch (e: Exception) {
            e.toString()
        } catch (e: LinkageError) {
            e.toString()
        }
        if (wrong != null) Log.w(TAG, "The widgets will not move here: $wrong")
        memory.rehearsal = Rehearsal(version, wrong)
        return wrong == null
    }

    /**
     * For the home screen to choose from, depending on how the phone is held. It takes the largest one that
     * fits. But there may be a little less room than it has said, and then none of them would, and it would
     * take whichever is the smallest. So each of them also claims to be a little smaller than it is.
     */
    private fun WidgetDrawing.still(sizes: List<SizeF>): RemoteViews {
        if (sizes.size == 1) return draw(sizes[0]).views
        return RemoteViews(sizes.associate { SizeF(it.width * 0.88f, it.height * 0.88f) to draw(it).views } + sizes.associateWith { draw(it).views })
    }

    /** The size that can be seen right now. A film comes in one size only. */
    private fun seen(context: Context, sizes: List<SizeF>): SizeF {
        val lies = context.resources.configuration.orientation == ORIENTATION_LANDSCAPE
        return if (lies) sizes.maxBy { it.width / it.height } else sizes.minBy { it.width / it.height }
    }

    /** Does something with a film, and says whether that went well. If not, the new picture is simply there. */
    fun attempt(film: () -> Unit): Boolean = try {
        film()
        true
    } catch (e: Exception) {
        Log.e(TAG, "Could not show a film", e)
        false
    }

    /** Lets the home screen's list of widgets show them the way they look here. */
    fun advertise(context: Context) {
        // There are no home screens before that.
        if (!context.getSystemService(UserManager::class.java).isUserUnlocked) return
        val alarms = Alarms.of(context)
        alarms.aside("Drawing the widgets for the list") { advertise(context, alarms) }
    }

    private fun advertise(context: Context, alarms: Alarms) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val scene = alarms.book.value.scene(Time.now(), ZoneId.systemDefault(), context.wording())
        if (SDK_INT < VANILLA_ICE_CREAM || scene.face.why == Why.EMPTY || scene.morning) return
        for (kind in Kind.entries) {
            val preview = kind.drawing(context, scene, alarms.palette()).preview(kind.usualSize)
            // Android allows this about twice an hour, and otherwise keeps the picture it has.
            manager.setWidgetPreview(ComponentName(context, kind.provider), AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, preview)
        }
    }

    /** How many of this kind are on the home screen. */
    fun placed(context: Context, kind: Kind): Int = AppWidgetManager.getInstance(context)?.ids(context, kind)?.size ?: 0

    fun arePlaced(context: Context): Boolean = Kind.entries.any { placed(context, it) > 0 }

    /** Asks the home screen to add one. False if this home screen cannot be asked. */
    fun offer(context: Context, kind: Kind): Boolean {
        val manager = AppWidgetManager.getInstance(context) ?: return false
        return manager.isRequestPinAppWidgetSupported && manager.requestPinAppWidget(ComponentName(context, kind.provider), null, null)
    }

    private fun AppWidgetManager.ids(context: Context, kind: Kind) = getAppWidgetIds(ComponentName(context, kind.provider))

    /** Every size the home screen may show this widget at, such as upright and on its side. */
    private fun AppWidgetManager.sizes(id: Int, kind: Kind): List<SizeF> =
        getAppWidgetOptions(id).getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java).orEmpty()
            .filter { it.width > 0 && it.height > 0 }.distinct().take(8).ifEmpty { listOf(kind.usualSize) }
}
