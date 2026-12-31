package app.alarmswitch.widget

import android.app.PendingIntent
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.os.Build.VERSION_CODES.BAKLAVA
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import app.alarmswitch.Picture
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Scene
import java.time.Instant
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** What one kind of widget makes of a [scene]. */
internal abstract class WidgetDrawing(protected val context: Context, val scene: Scene, val palette: Palette) {
    /** The part of the scene that can be seen on it. If two are equal, they look the same. */
    abstract val shown: Any

    /** How it looks. */
    abstract fun draw(size: SizeF): Sheet

    /** The same for a list of widgets, which does not say how much room there is. */
    open fun preview(usual: SizeF): RemoteViews = draw(usual).views

    /** How it comes to look like this. [before] is the same kind of widget, as it looked until now. */
    @RequiresApi(BAKLAVA)
    abstract fun film(before: WidgetDrawing, size: SizeF, since: Instant): RemoteViews

    protected fun sheet(layout: Int, fill: Sheet.() -> Unit): Sheet =
        Sheet(RemoteViews(context.packageName, layout)).apply(fill)

    protected val dp = context.resources.displayMetrics.density
    private val pictures = mutableMapOf<Any, Bitmap>()

    /** A picture this large, in dp. It is made only once: a widget may use it several times, but Android limits how much memory they take. */
    protected fun picture(what: Any, width: Float, height: Float, draw: Picture.() -> Unit): Bitmap = pictures.getOrPut(what) {
        val (w, h) = width * dp to height * dp
        val scale = min(1f, sqrt(MOST_PIXELS / (w * h)))
        createBitmap((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1)).apply {
            density = context.resources.displayMetrics.densityDpi
            applyCanvas {
                scale(scale, scale)
                Picture(this).draw()
            }
        }
    }

    private companion object {
        /** The pictures of a widget must not take more memory than one and a half screens. There may be one for each way to hold the phone. */
        const val MOST_PIXELS = 1_000_000f
    }
}

/** A layout of a widget, to be filled in. It remembers what a tap does, because a film has to do the same. */
internal class Sheet(val views: RemoteViews) {
    class Button(val does: PendingIntent, val spoken: String?)

    /** By the view that is tapped. A later one lies on top of those before it. */
    val buttons = mutableMapOf<Int, Button>()

    /** Smaller sheets that were put into this one, and into which view. */
    val parts = mutableListOf<Pair<Int, Sheet>>()

    /** What a tap on a view [does], and what a screen reader says there if the texts in it will not do. */
    fun button(id: Int, does: PendingIntent, spoken: String? = null) {
        buttons[id] = Button(does, spoken)
        views.setOnClickPendingIntent(id, does)
        if (spoken != null) views.setContentDescription(id, spoken)
    }

    fun add(id: Int, part: Sheet) {
        parts += id to part
        views.addView(id, part.views)
    }

    fun write(id: Int, text: String, colour: Int) {
        views.setTextViewText(id, text)
        views.setTextColor(id, colour)
    }

    /** A button with a word on it, unless there is nothing to say. */
    fun pill(id: Int, text: String?, colour: Int, ground: Int, does: PendingIntent) {
        show(id, text != null)
        if (text == null) return
        write(id, text, colour)
        views.setColorStateList(id, "setBackgroundTintList", ColorStateList.valueOf(ground))
        button(id, does)
    }

    fun show(id: Int, visible: Boolean) = views.setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)
}
