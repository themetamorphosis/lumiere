package app.lumiere.ui.home

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import app.lumiere.R
import app.lumiere.core.dash.Dashboard
import app.lumiere.ui.theme.LumiereDark
import java.io.File

private const val SIDE = 1080
private const val EDGE = 96f

/** The stats as a square picture, always in the dark colours. */
internal fun statsImage(
    context: Context,
    d: Dashboard,
): Bitmap {
    val picture = createBitmap(SIDE, SIDE)
    val canvas = Canvas(picture)
    canvas.drawColor(LumiereDark.surface.toArgb())
    val face = ResourcesCompat.getFont(context, R.font.manrope)

    fun write(
        text: String,
        y: Float,
        size: Float,
        weight: Int,
        color: Color = LumiereDark.onSurface,
        x: Float = EDGE,
    ) {
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = face
                fontVariationSettings = "'wght' $weight"
                textSize = size
                this.color = color.toArgb()
            }
        canvas.drawText(text, x, y, paint)
    }

    val muted = LumiereDark.onSurfaceVariant
    write("LUMIÈRE", 156f, 40f, 800)
    write(d.hoursWatched.toString(), 440f, 240f, 800)
    write(if (d.hoursWatched == 1) "hour watched" else "hours watched", 520f, 52f, 300, muted)
    if (d.episodesWatched > 0) {
        write(if (d.episodesWatched == 1) "1 episode" else "${d.episodesWatched} episodes", 600f, 52f, 700)
    }
    d.statuses.forEachIndexed { i, status ->
        val x = EDGE + i * (SIDE - 2 * EDGE) / d.statuses.size
        write(status.count.toString(), 720f, 96f, 800, x = x)
        write(status.of.label, 780f, 36f, 400, muted, x)
    }
    d.genres.firstOrNull()?.let {
        write("Favourite genre", 910f, 36f, 400, muted)
        write(it.of, 980f, 56f, 700)
    }
    return picture
}

/** Saves the picture where other apps may be let in to read it, and offers it to them. */
internal fun statsShare(
    context: Context,
    d: Dashboard,
): Intent {
    val file = File(context.cacheDir, "shared/lumiere-stats.png")
    file.parentFile!!.mkdirs()
    file.outputStream().use { statsImage(context, d).compress(Bitmap.CompressFormat.PNG, 100, it) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)
    val send =
        Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // The clip is what lets the share sheet show a preview.
    send.clipData = ClipData.newRawUri(null, uri)
    return Intent.createChooser(send, "Share my stats")
}
