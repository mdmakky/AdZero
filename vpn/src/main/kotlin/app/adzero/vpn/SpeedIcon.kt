package app.adzero.vpn

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import java.util.Locale

/** Number and unit, at most three digits and a point: the status bar has room for little more. */
internal fun shortSpeed(bytesPerSecond: Long): Pair<String, String> {
    val kb = bytesPerSecond / 1_000.0
    val mb = kb / 1_000
    return when {
        kb < 999.5 -> "%.0f".format(Locale.ROOT, kb) to "KB/s"
        mb < 9.95 -> "%.1f".format(Locale.ROOT, mb) to "MB/s"
        mb < 999.5 -> "%.0f".format(Locale.ROOT, mb) to "MB/s"
        else -> "%.1f".format(Locale.ROOT, mb / 1_000) to "GB/s"
    }
}

/**
 * The download speed as the notification's small icon, which is the only thing an app can put in the status bar.
 * There is room for one number; the notification shows upload as well. Android uses only the shape and colours it
 * itself.
 */
internal fun speedIcon(context: Context, speed: Speed): Icon {
    val (number, unit) = shortSpeed(speed.down)
    val size = (24 * context.resources.displayMetrics.density).toInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }
    fun line(text: String, height: Float, baseline: Float) {
        paint.textSize = size * height
        paint.textScaleX = 1f
        paint.textScaleX = (size / paint.measureText(text)).coerceAtMost(1f)
        canvas.drawText(text, size / 2f, size * baseline, paint)
    }
    line(number, height = 0.72f, baseline = 0.54f)
    line(unit, height = 0.46f, baseline = 0.96f)
    return Icon.createWithBitmap(bitmap)
}
