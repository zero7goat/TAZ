package com.zero7goat.taz.features.autofill

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import com.zero7goat.taz.core.ui.ItemLooks
import com.zero7goat.taz.core.ui.TazIcons
import com.zero7goat.taz.core.ui.lookArgb

/**
 * The round badge shown next to a login in Android's autofill list and keyboard strip: the
 * login's own icon and colour (TAZ 2.5), or its first letter, like in the Passwords page.
 * Drawn as a bitmap because autofill suggestions are shown by Android, outside TAZ.
 */
object AutofillBadge {

    fun isDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** A login's badge. A locked login shows a lock, never its own icon or letter. */
    fun forLogin(context: Context, title: String, icon: String?, color: Int, locked: Boolean): Bitmap {
        val dark = isDark(context)
        val (fill, content) = lookArgb(if (locked) 8 else color, title, dark)
        val vector = if (locked) TazIcons.Lock else ItemLooks.iconVector(icon)
        return render(context, fill, content, vector, title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?")
    }

    /** The badge for "Search TAZ" / "Unlock TAZ to fill". */
    fun forTaz(context: Context, unlocked: Boolean): Bitmap {
        val dark = isDark(context)
        val fill = if (dark) 0xFF2A2A2E.toInt() else 0xFFEDEDF0.toInt()
        val content = if (dark) 0xFFEDEDF0.toInt() else 0xFF1B1B1F.toInt()
        return render(context, fill, content, if (unlocked) TazIcons.Search else TazIcons.Lock, "")
    }

    /** For "Make a strong password". */
    fun forNewPassword(context: Context): Bitmap {
        val dark = isDark(context)
        return render(context, if (dark) 0xFF2A2A2E.toInt() else 0xFFEDEDF0.toInt(), if (dark) 0xFFEDEDF0.toInt() else 0xFF1B1B1F.toInt(), TazIcons.Key, "")
    }

    private fun render(context: Context, fill: Int, content: Int, vector: ImageVector?, letter: String): Bitmap {
        val size = (36 * context.resources.displayMetrics.density).toInt().coerceAtLeast(24)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val r = size / 2f
        canvas.drawCircle(r, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill })
        if (vector != null) {
            // Icons are 24x24 outlines; draw them at half the badge size, centred.
            val iconSize = size * 0.52f
            val scale = iconSize / vector.viewportWidth
            canvas.save()
            canvas.translate((size - iconSize) / 2f, (size - iconSize) / 2f)
            canvas.scale(scale, scale)
            drawGroup(canvas, vector.root, content)
            canvas.restore()
        } else {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = content
                textSize = size * 0.46f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val y = r - (paint.descent() + paint.ascent()) / 2f
            canvas.drawText(letter, r, y, paint)
        }
        return bitmap
    }

    private fun drawGroup(canvas: Canvas, group: VectorGroup, color: Int) {
        for (child in group) {
            when (child) {
                is VectorGroup -> drawGroup(canvas, child, color)
                is VectorPath -> {
                    val path = PathParser().addPathNodes(child.pathData).toPath().asAndroidPath()
                    if (child.stroke != null) {
                        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            this.color = color
                            style = Paint.Style.STROKE
                            strokeWidth = child.strokeLineWidth
                            strokeCap = Paint.Cap.ROUND
                            strokeJoin = Paint.Join.ROUND
                        })
                    }
                    if (child.fill != null) {
                        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL })
                    }
                }
            }
        }
    }
}
