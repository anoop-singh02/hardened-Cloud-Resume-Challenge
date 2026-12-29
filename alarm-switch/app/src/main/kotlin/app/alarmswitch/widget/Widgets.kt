package app.alarmswitch.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration.ORIENTATION_LANDSCAPE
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
import android.widget.RemoteViews
import androidx.annotation.StringRes
import app.alarmswitch.Alarms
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
) {
    SWITCH(SwitchWidget::class.java, R.string.widget_name, R.string.widget_description, SizeF(360f, 96f), ::SwitchDrawing),
    SUN(SunWidget::class.java, R.string.sun_name, R.string.sun_description, SizeF(172f, 172f), ::SunDrawing),
    WEEK(WeekWidget::class.java, R.string.week_name, R.string.week_description, SizeF(360f, 96f), ::WeekDrawing),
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
        playing = null

        val old = alarms.memory.shown
        val from = old?.first?.takeIf { moving && old.second == colours && it != scene && maySeeIt(context, it, scene) }
        for ((kind, ids) in placed) {
            val drawing = kind.drawing(context, scene, palette)
            val before = from?.let { kind.drawing(context, it, palette) }?.takeIf { it.shown != drawing.shown }
            for (id in ids) manager.updateAppWidget(id, manager.views(context, kind, id, drawing, before))
        }
        if (old?.first != scene || old.second != colours) alarms.memory.shown = scene to colours
        if (from != null) {
            val film = Playing(scene, colours, SystemClock.uptimeMillis() + FILM_MILLIS)
            playing = film
            main.postDelayed({ if (isPlaying(film)) redraw(context, moving = false) }, FILM_MILLIS)
        }
    }

    /** False if something has changed since, and another film shows that or a still picture. */
    @Synchronized
    private fun isPlaying(film: Playing) = playing === film

    /** Whether a film from [before] to [now] makes sense: only if somebody is looking, and wide awake. */
    private fun maySeeIt(context: Context, before: Scene, now: Scene): Boolean =
        !before.morning && !now.morning && context.getSystemService(PowerManager::class.java).isInteractive && canMove(context)

    /** Whether this phone can play films, and its owner likes to see things move. */
    fun canMove(context: Context): Boolean =
        SDK_INT >= BAKLAVA && RemoteViews.DrawInstructions.getSupportedVersion() >= FILM_VERSION &&
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0

    /** One widget, on its way from [before] if there is one. */
    fun draw(now: WidgetDrawing, size: SizeF, before: WidgetDrawing? = null): RemoteViews =
        now.draw(size, before?.let { film(it, now, size) })

    private fun AppWidgetManager.views(context: Context, kind: Kind, id: Int, drawing: WidgetDrawing, before: WidgetDrawing?): RemoteViews {
        val sizes = sizes(id, kind)
        // The home screen picks one of them, depending on how the phone is held.
        val seen = if (context.resources.configuration.orientation == ORIENTATION_LANDSCAPE) sizes.maxBy { it.width / it.height } else sizes.minBy { it.width / it.height }
        fun views(size: SizeF) = draw(drawing, size, before?.takeIf { size == seen })
        return if (sizes.size == 1) views(seen) else RemoteViews(sizes.associateWith(::views))
    }

    private fun film(before: WidgetDrawing, now: WidgetDrawing, size: SizeF): ByteArray? = try {
        val began = SystemClock.uptimeMillis()
        now.film(before, size, Time.now()).also { Log.i(TAG, "FILM ${now::class.java.simpleName} ${SystemClock.uptimeMillis() - began} ms ${it.size} bytes") }
    } catch (e: Exception) {
        Log.e(TAG, "Could not make a film", e)
        null
    } catch (e: LinkageError) {
        Log.e(TAG, "This phone cannot make films", e)
        null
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
            val views = kind.drawing(context, scene, alarms.palette()).draw(kind.usualSize)
            // Android allows this about twice an hour, and otherwise keeps the picture it has.
            manager.setWidgetPreview(ComponentName(context, kind.provider), AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, views)
        }
    }

    fun arePlaced(context: Context): Boolean =
        AppWidgetManager.getInstance(context)?.let { manager -> Kind.entries.any { manager.ids(context, it).isNotEmpty() } } ?: false

    /** Asks the home screen to add one. False if this home screen cannot be asked. */
    fun offer(context: Context, kind: Kind): Boolean {
        val manager = AppWidgetManager.getInstance(context) ?: return false
        if (!manager.isRequestPinAppWidgetSupported) return false
        // Called once it is placed, to draw it straight away.
        val placed = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, kind.provider).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return manager.requestPinAppWidget(ComponentName(context, kind.provider), null, placed)
    }

    private fun AppWidgetManager.ids(context: Context, kind: Kind) = getAppWidgetIds(ComponentName(context, kind.provider))

    /** Every size the home screen may show this widget at, such as upright and on its side. */
    private fun AppWidgetManager.sizes(id: Int, kind: Kind): List<SizeF> =
        getAppWidgetOptions(id).getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java).orEmpty()
            .filter { it.width > 0 && it.height > 0 }.distinct().take(16).ifEmpty { listOf(kind.usualSize) }
}
