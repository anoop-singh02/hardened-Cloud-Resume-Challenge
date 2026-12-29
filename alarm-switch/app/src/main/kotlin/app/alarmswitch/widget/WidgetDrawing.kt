package app.alarmswitch.widget

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build.VERSION.SDK_INT
import android.os.Build.VERSION_CODES.BAKLAVA
import android.util.SizeF
import android.widget.RemoteViews
import app.alarmswitch.R
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Scene
import java.time.Instant

/** What one kind of widget makes of a [scene]. */
internal abstract class WidgetDrawing(protected val context: Context, val scene: Scene, val palette: Palette) {
    /** The part of the scene that can be seen on it. If two are equal, they look the same. */
    abstract val shown: Any

    /** How it looks. With a [film] of it, only that can be seen, and the rest is there to be tapped and read aloud. */
    abstract fun draw(size: SizeF, film: ByteArray? = null): RemoteViews

    /** How it comes to look like this. [before] is the same kind of widget, as it looked until now. */
    abstract fun film(before: WidgetDrawing, size: SizeF, since: Instant): ByteArray

    protected fun sheet(layout: Int, film: ByteArray?, fill: Sheet.() -> Unit): RemoteViews =
        Sheet(RemoteViews(context.packageName, layout), film).apply(fill).views
}

/** A layout of a widget, to be filled in. If a [film] runs in it, whatever lies above that is see-through. */
internal class Sheet(val views: RemoteViews, private val film: ByteArray?) {
    init {
        views.removeAllViews(R.id.film)
        if (film != null && SDK_INT >= BAKLAVA) {
            views.addView(R.id.film, RemoteViews(RemoteViews.DrawInstructions.Builder(listOf(film)).build()))
        }
    }

    val still: Boolean get() = film == null

    private fun seen(colour: Int) = if (still) colour else Color.TRANSPARENT

    fun write(id: Int, text: String, colour: Int) {
        views.setTextViewText(id, text)
        views.setTextColor(id, seen(colour))
    }

    /** Colours what is behind a view. */
    fun ground(id: Int, colour: Int) = colours(id, "setBackgroundTintList", colour)

    fun icon(id: Int, drawing: Int, colour: Int) {
        views.setImageViewResource(id, drawing)
        colours(id, "setImageTintList", colour)
    }

    /** A colour, or one for each state of a switch: [on] and [off]. */
    fun colours(id: Int, what: String, on: Int, off: Int = on) = views.setColorStateList(
        id, what,
        if (on == off) ColorStateList.valueOf(seen(on))
        else ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(seen(on), seen(off))),
    )
}
