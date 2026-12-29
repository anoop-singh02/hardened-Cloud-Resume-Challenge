package app.alarmswitch.widget

import android.app.PendingIntent
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.os.Build.VERSION_CODES.BAKLAVA
import android.util.SizeF
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Scene
import java.time.Instant

/** What one kind of widget makes of a [scene]. */
internal abstract class WidgetDrawing(protected val context: Context, val scene: Scene, val palette: Palette) {
    /** The part of the scene that can be seen on it. If two are equal, they look the same. */
    abstract val shown: Any

    /** How it looks. */
    abstract fun draw(size: SizeF): Sheet

    /** The same for a list of widgets, which does not say how much room there is. */
    abstract fun preview(): RemoteViews

    /** How it comes to look like this. [before] is the same kind of widget, as it looked until now. */
    @RequiresApi(BAKLAVA)
    abstract fun film(before: WidgetDrawing, size: SizeF, since: Instant): RemoteViews

    protected fun sheet(layout: Int, fill: Sheet.() -> Unit): Sheet =
        Sheet(RemoteViews(context.packageName, layout)).apply(fill)

    private val pictures = mutableMapOf<Any, Bitmap>()

    /** A picture that is made only once. A widget may use it several times, but Android limits how much memory all of them take. */
    protected fun once(what: Any, make: () -> Bitmap): Bitmap = pictures.getOrPut(what, make)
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

    /** Colours what is behind a view. */
    fun ground(id: Int, colour: Int) = colours(id, "setBackgroundTintList", colour)

    fun icon(id: Int, drawing: Int, colour: Int) {
        views.setImageViewResource(id, drawing)
        colours(id, "setImageTintList", colour)
    }

    /** A colour, or one for each state of a switch: [on] and [off]. */
    fun colours(id: Int, what: String, on: Int, off: Int = on) = views.setColorStateList(
        id, what,
        if (on == off) ColorStateList.valueOf(on)
        else ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(on, off)),
    )
}
