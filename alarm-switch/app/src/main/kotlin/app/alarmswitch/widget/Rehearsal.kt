package app.alarmswitch.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build.VERSION_CODES.BAKLAVA
import android.util.SizeF
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import app.alarmswitch.core.AlarmSet
import app.alarmswitch.core.Book
import app.alarmswitch.core.Colour
import app.alarmswitch.core.Palette
import app.alarmswitch.core.Wording
import app.alarmswitch.core.scene
import app.alarmswitch.core.switchOff
import app.alarmswitch.wording
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** What came of a [rehearse]: with which [version] of everything, and what was [wrong], if anything was. */
internal data class Rehearsal(val version: String, val wrong: String?)

/**
 * Plays films to nobody and says what is wrong with them, or null. If a phone cannot play one, it shows
 * a black box with a warning sign instead, and nothing would tell the app.
 */
@RequiresApi(BAKLAVA)
internal fun rehearse(context: Context): String? {
    // Always the same ones, so that they tell something about the phone.
    val zone = ZoneId.systemDefault()
    val sunday = LocalDateTime.of(2026, 6, 7, 21, 0).atZone(zone).toInstant()
    val book = Book(sets = listOf(AlarmSet(id = 1, start = 6 * 60, end = 8 * 60, days = Wording.WEEKDAYS)))
    val scenes = listOf(book.switchOff(sunday, zone), book).map { it.scene(sunday, zone, context.wording()) }
    for (kind in Kind.entries) {
        val (before, now) = scenes.map { kind.drawing(context, it, Palette.of(Colour.SUNRISE, emptyList())) }
        // It has been over for ages, so it has to look like the picture that stays.
        val film = now.film(before, kind.usualSize, since = Instant.EPOCH.minusSeconds(3600))
        val different = difference(film.picture(context, kind.usualSize), now.draw(kind.usualSize).views.picture(context, kind.usualSize))
        if (different > 10) return "$different percent of a $kind looked different"
    }
    return null
}

private fun RemoteViews.picture(context: Context, size: SizeF): Bitmap {
    val density = context.resources.displayMetrics.density
    val width = (size.width * density).roundToInt()
    val height = (size.height * density).roundToInt()
    val host = FrameLayout(context).apply { addView(apply(context, this)) }
    host.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    host.layout(0, 0, width, height)
    // Whatever goes wrong while it is drawn can only be seen the next time.
    host.picture()
    return host.picture()
}

/** What somebody would see of a widget in this view. Android cuts off round corners only when it draws on a screen. */
internal fun ViewGroup.picture(): Bitmap = createBitmap(width, height).applyCanvas {
    draw(this)
    getChildAt(0)?.takeIf { it.clipToOutline }?.let { widget ->
        val outline = Outline().also { widget.outlineProvider.getOutline(widget, it) }
        val box = Rect().also(outline::getRect)
        clipOutPath(Path().apply { addRoundRect(RectF(box), outline.radius, outline.radius, Path.Direction.CW) })
        drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
    }
}

/** How many pixels in a hundred look different. */
private fun difference(a: Bitmap, b: Bitmap): Int {
    fun Bitmap.all() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
    val (p, q) = a.all() to b.all()
    return 100 * p.indices.count { i -> CHANNELS.any { abs((p[i] ushr it and 255) - (q[i] ushr it and 255)) > 40 } } / p.size
}

private val CHANNELS = intArrayOf(24, 16, 8, 0)
