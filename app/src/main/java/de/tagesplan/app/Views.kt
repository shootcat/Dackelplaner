package de.tagesplan.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.min
import kotlin.math.sin

/**
 * Individuelle Illustration eures schwarzen Dackels:
 * glänzend schwarzes Fell, zarter weißer Kinnbart, weißer Brustfleck,
 * bernsteinfarbene Augen, weiche Schlappohren und das rote Geschirr mit weißer Borte.
 */
class DackelIllustrationView(ctx: Context) : View(ctx) {
    var celebrate: Boolean = false
        set(v) { field = v; invalidate() }
    var tailPhase: Float = 0f
        set(v) { field = v; invalidate() }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val s = min(w, h)
        val ox = (w - s) / 2f
        val oy = (h - s) / 2f

        // Sanfter heller Medaillon-Kreis hinter dem schwarzen Hund für optimalen Kontrast
        fill.color = 0x38FFF8EE
        canvas.drawCircle(ox + s * 0.52f, oy + s * 0.54f, s * 0.45f, fill)

        // Weicher Boden-Schatten
        fill.color = 0x2E2E180B
        rect.set(ox + s * 0.16f, oy + s * 0.78f, ox + s * 0.85f, oy + s * 0.86f)
        canvas.drawOval(rect, fill)

        val coat = 0xFF231F1E.toInt()
        val coatDark = 0xFF171413.toInt()
        val coatSheen = 0xFF3E3835.toInt()
        val whiteFur = 0xFFF7F2EA.toInt()
        val chinFrost = 0xFFEAE3D8.toInt()
        val harnessRed = 0xFFD42B34.toInt()
        val harnessDarkRed = 0xFF9F1D24.toInt()
        val amberEye = 0xFFB06729.toInt()
        val noseBlack = 0xFF110F0F.toInt()
        val gold = 0xFFF2C66D.toInt()

        // Hintere Beine (leicht dunkler für Tiefe)
        fill.color = coatDark
        rect.set(ox + s * 0.25f, oy + s * 0.62f, ox + s * 0.34f, oy + s * 0.81f)
        canvas.drawRoundRect(rect, s * 0.045f, s * 0.045f, fill)
        rect.set(ox + s * 0.58f, oy + s * 0.62f, ox + s * 0.67f, oy + s * 0.81f)
        canvas.drawRoundRect(rect, s * 0.045f, s * 0.045f, fill)

        // Wedelnder schwarzer Schwanz
        val wagDeg = sin(tailPhase * Math.PI * 2.0).toFloat() * 14f
        canvas.save()
        canvas.rotate(wagDeg, ox + s * 0.22f, oy + s * 0.57f)
        stroke.color = coat
        stroke.strokeWidth = s * 0.064f
        path.reset()
        path.moveTo(ox + s * 0.22f, oy + s * 0.57f)
        path.quadTo(ox + s * 0.10f, oy + s * 0.50f, ox + s * 0.13f, oy + s * 0.37f)
        canvas.drawPath(path, stroke)
        canvas.restore()

        // Rotes Geschirr-Haltegriff-Bögelchen oben am Rücken
        stroke.color = harnessRed
        stroke.strokeWidth = s * 0.036f
        path.reset()
        path.moveTo(ox + s * 0.49f, oy + s * 0.48f)
        path.quadTo(ox + s * 0.55f, oy + s * 0.37f, ox + s * 0.60f, oy + s * 0.48f)
        canvas.drawPath(path, stroke)

        // Schlanker schwarzer Dackelkörper
        fill.color = coat
        rect.set(ox + s * 0.19f, oy + s * 0.47f, ox + s * 0.72f, oy + s * 0.68f)
        canvas.drawRoundRect(rect, s * 0.11f, s * 0.11f, fill)

        // Seidiger Fellglanz am Rücken
        stroke.color = coatSheen
        stroke.strokeWidth = s * 0.025f
        canvas.drawLine(ox + s * 0.29f, oy + s * 0.51f, ox + s * 0.47f, oy + s * 0.51f, stroke)

        // Vordere Beine
        fill.color = coat
        rect.set(ox + s * 0.21f, oy + s * 0.61f, ox + s * 0.31f, oy + s * 0.82f)
        canvas.drawRoundRect(rect, s * 0.05f, s * 0.05f, fill)
        rect.set(ox + s * 0.54f, oy + s * 0.61f, ox + s * 0.64f, oy + s * 0.82f)
        canvas.drawRoundRect(rect, s * 0.05f, s * 0.05f, fill)

        // Brust & Hals
        path.reset()
        path.moveTo(ox + s * 0.56f, oy + s * 0.53f)
        path.quadTo(ox + s * 0.64f, oy + s * 0.34f, ox + s * 0.74f, oy + s * 0.35f)
        path.lineTo(ox + s * 0.76f, oy + s * 0.57f)
        path.quadTo(ox + s * 0.68f, oy + s * 0.67f, ox + s * 0.56f, oy + s * 0.64f)
        path.close()
        canvas.drawPath(path, fill)

        // Typischer weißer Brustfleck
        fill.color = whiteFur
        path.reset()
        path.moveTo(ox + s * 0.67f, oy + s * 0.55f)
        path.quadTo(ox + s * 0.74f, oy + s * 0.57f, ox + s * 0.72f, oy + s * 0.63f)
        path.quadTo(ox + s * 0.66f, oy + s * 0.63f, ox + s * 0.67f, oy + s * 0.55f)
        path.close()
        canvas.drawPath(path, fill)

        // Rotes Geschirr mit weißer Reflex-Borte & Schnalle
        fill.color = harnessRed
        // Brustgurt
        path.reset()
        path.moveTo(ox + s * 0.59f, oy + s * 0.47f)
        path.lineTo(ox + s * 0.75f, oy + s * 0.53f)
        path.lineTo(ox + s * 0.73f, oy + s * 0.60f)
        path.lineTo(ox + s * 0.57f, oy + s * 0.54f)
        path.close()
        canvas.drawPath(path, fill)
        // Bauchgurt
        rect.set(ox + s * 0.50f, oy + s * 0.47f, ox + s * 0.59f, oy + s * 0.68f)
        canvas.drawRoundRect(rect, s * 0.025f, s * 0.025f, fill)
        // Weiße Reflex-Naht auf dem roten Geschirr
        stroke.color = whiteFur
        stroke.strokeWidth = s * 0.015f
        canvas.drawLine(ox + s * 0.61f, oy + s * 0.505f, ox + s * 0.725f, oy + s * 0.55f, stroke)
        canvas.drawLine(ox + s * 0.545f, oy + s * 0.495f, ox + s * 0.545f, oy + s * 0.655f, stroke)
        // Dunkle Schnalle am Geschirr
        fill.color = coatDark
        rect.set(ox + s * 0.515f, oy + s * 0.56f, ox + s * 0.575f, oy + s * 0.61f)
        canvas.drawRoundRect(rect, s * 0.012f, s * 0.012f, fill)
        // Kleiner roter Halsband-Akzent
        stroke.color = harnessDarkRed
        stroke.strokeWidth = s * 0.018f
        canvas.drawLine(ox + s * 0.62f, oy + s * 0.46f, ox + s * 0.73f, oy + s * 0.495f, stroke)

        // Kopf & lange schwarze Schnauze
        fill.color = coat
        canvas.drawCircle(ox + s * 0.73f, oy + s * 0.37f, s * 0.125f, fill)
        rect.set(ox + s * 0.73f, oy + s * 0.33f, ox + s * 0.945f, oy + s * 0.465f)
        canvas.drawRoundRect(rect, s * 0.065f, s * 0.065f, fill)

        // Typisches kleines weißes Kinnbärtchen unter der Schnauze
        fill.color = chinFrost
        rect.set(ox + s * 0.81f, oy + s * 0.438f, ox + s * 0.925f, oy + s * 0.468f)
        canvas.drawRoundRect(rect, s * 0.022f, s * 0.022f, fill)

        // Weiches schwarzes Schlappohr + seidiger Glanzstreifen
        fill.color = coatDark
        rect.set(ox + s * 0.615f, oy + s * 0.335f, ox + s * 0.74f, oy + s * 0.545f)
        canvas.save()
        canvas.rotate(10f, ox + s * 0.68f, oy + s * 0.40f)
        canvas.drawRoundRect(rect, s * 0.065f, s * 0.065f, fill)
        stroke.color = coatSheen
        stroke.strokeWidth = s * 0.018f
        canvas.drawLine(ox + s * 0.665f, oy + s * 0.385f, ox + s * 0.665f, oy + s * 0.49f, stroke)
        canvas.restore()

        // Warmes bernsteinfarbenes Auge + Glanzpunkt
        if (celebrate) {
            stroke.color = whiteFur
            stroke.strokeWidth = s * 0.024f
            rect.set(ox + s * 0.755f, oy + s * 0.345f, ox + s * 0.815f, oy + s * 0.395f)
            canvas.drawArc(rect, 200f, 140f, false, stroke)
        } else {
            fill.color = amberEye
            canvas.drawCircle(ox + s * 0.788f, oy + s * 0.368f, s * 0.030f, fill)
            fill.color = noseBlack
            canvas.drawCircle(ox + s * 0.788f, oy + s * 0.368f, s * 0.016f, fill)
            fill.color = Color.WHITE
            canvas.drawCircle(ox + s * 0.797f, oy + s * 0.359f, s * 0.009f, fill)
        }

        // Glänzende schwarze Nasenspitze + winziger Lichtpunkt
        fill.color = noseBlack
        canvas.drawCircle(ox + s * 0.928f, oy + s * 0.382f, s * 0.028f, fill)
        fill.color = 0x66FFFFFF
        canvas.drawCircle(ox + s * 0.922f, oy + s * 0.373f, s * 0.008f, fill)

        // Kleine goldene Herzen über dem Rücken bei 100 % erledigt
        if (celebrate) {
            drawMiniHeart(canvas, ox + s * 0.41f, oy + s * 0.25f, s * 0.085f, gold)
            drawMiniHeart(canvas, ox + s * 0.53f, oy + s * 0.18f, s * 0.062f, whiteFur)
        }
    }

    private fun drawMiniHeart(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        fill.color = color
        val r = size * 0.5f
        path.reset()
        path.moveTo(cx, cy + r * 0.85f)
        path.cubicTo(cx - r * 1.4f, cy - r * 0.1f, cx - r * 0.9f, cy - r * 1.15f, cx, cy - r * 0.35f)
        path.cubicTo(cx + r * 0.9f, cy - r * 1.15f, cx + r * 1.4f, cy - r * 0.1f, cx, cy + r * 0.85f)
        path.close()
        canvas.drawPath(path, fill)
    }
}

/** Spielerischer Dackel-Fortschrittspfad mit Pfotenspuren und kleinem Knochen am Ziel. */
class DackelProgressTrackView(ctx: Context) : View(ctx) {
    var progress = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val barH = h * 0.44f
        val cy = h / 2f
        val startX = h * 0.25f
        val boneSpace = h * 1.15f
        val endX = (w - boneSpace).coerceAtLeast(startX + 10f)
        val span = (endX - startX).coerceAtLeast(1f)

        // Hintergrund-Pfad
        paint.style = Paint.Style.FILL
        paint.color = 0x38FFF8EE
        rect.set(startX, cy - barH / 2f, endX, cy + barH / 2f)
        canvas.drawRoundRect(rect, barH / 2f, barH / 2f, paint)

        // Gefüllter Fortschrittspfad
        val fillEnd = startX + span * progress
        if (progress > 0f) {
            paint.color = 0xFFFFE7BE.toInt()
            rect.set(startX, cy - barH / 2f, fillEnd.coerceAtLeast(startX + barH), cy + barH / 2f)
            canvas.drawRoundRect(rect, barH / 2f, barH / 2f, paint)
        }

        // Kleine Pfotenspuren entlang des Pfads
        val pawCount = 7
        for (i in 0 until pawCount) {
            val frac = (i + 0.5f) / pawCount
            val px = startX + span * frac
            val reached = frac <= progress + 0.02f
            paint.color = if (reached) 0xFF7B4425.toInt() else 0x55FFF8EE
            val pr = barH * 0.22f
            canvas.drawCircle(px, cy + pr * 0.2f, pr, paint)
            canvas.drawCircle(px - pr * 1.05f, cy - pr * 0.85f, pr * 0.48f, paint)
            canvas.drawCircle(px, cy - pr * 1.15f, pr * 0.48f, paint)
            canvas.drawCircle(px + pr * 1.05f, cy - pr * 0.85f, pr * 0.48f, paint)
        }

        // Kleiner Knochen am Ziel rechts
        val bx = endX + boneSpace * 0.54f
        val bw = h * 0.36f
        val kr = h * 0.17f
        paint.color = if (progress >= 0.99f) 0xFFF7D179.toInt() else 0xFFFFF5E4.toInt()
        rect.set(bx - bw, cy - kr * 0.65f, bx + bw, cy + kr * 0.65f)
        canvas.drawRoundRect(rect, kr * 0.5f, kr * 0.5f, paint)
        canvas.drawCircle(bx - bw, cy - kr * 0.62f, kr, paint)
        canvas.drawCircle(bx - bw, cy + kr * 0.62f, kr, paint)
        canvas.drawCircle(bx + bw, cy - kr * 0.62f, kr, paint)
        canvas.drawCircle(bx + bw, cy + kr * 0.62f, kr, paint)
    }
}

/** Runder Fortschrittsring für den Gassi- und Spiel-Timer. */
class ProgressRing(ctx: Context) : View(ctx) {
    var progress = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var trackColor = 0x30B87447
    var ringColor = 0xFFB87447.toInt()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val s = min(width, height).toFloat()
        if (s <= 0f) return
        val sw = s * 0.085f
        val l = (width - s) / 2f + sw / 2f
        val t = (height - s) / 2f + sw / 2f
        rect.set(l, t, l + s - sw, t + s - sw)
        paint.strokeWidth = sw
        paint.color = trackColor
        canvas.drawArc(rect, 0f, 360f, false, paint)
        if (progress > 0f) {
            paint.color = ringColor
            canvas.drawArc(rect, -90f, 360f * progress, false, paint)
        }
    }
}

/** Runder, taktiler Abhak-Kreis. */
class CheckView(ctx: Context) : View(ctx) {
    var checked = false
        set(v) { field = v; invalidate() }
    var color = Color.GRAY
    var outlineColor = Color.LTGRAY

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        val s = min(width, height).toFloat()
        if (s <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        val r = s / 2f - s * 0.08f
        if (checked) {
            paint.style = Paint.Style.FILL
            paint.color = color
            canvas.drawCircle(cx, cy, r, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = s * 0.095f
            paint.color = Color.WHITE
            path.reset()
            path.moveTo(cx - r * 0.44f, cy + r * 0.02f)
            path.lineTo(cx - r * 0.12f, cy + r * 0.35f)
            path.lineTo(cx + r * 0.46f, cy - r * 0.30f)
            canvas.drawPath(path, paint)
        } else {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = s * 0.075f
            paint.color = outlineColor
            canvas.drawCircle(cx, cy, r, paint)
        }
    }
}

/** 7-Tage-Balkendiagramm in warmen Beige-, Karamell- und Salbeitönen. */
class WeekChartView(ctx: Context) : View(ctx) {
    var stats: List<DayStat> = emptyList()
        set(v) { field = v; invalidate() }
    var trackColor = 0xFFEFE5D4.toInt()
    var sageColor = 0xFF6B8E6E.toInt()
    var caramelColor = 0xFFC98A54.toInt()
    var textColor = 0xFF3A281C.toInt()
    var subtextColor = 0xFF826C59.toInt()

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        if (stats.isEmpty() || width <= 0 || height <= 0) return
        val density = resources.displayMetrics.density
        val count = stats.size
        val colW = width.toFloat() / count
        val barW = min(colW * 0.44f, 26f * density)
        val topPad = 24f * density
        val bottomPad = 26f * density
        val barAreaH = (height - topPad - bottomPad).coerceAtLeast(24f * density)
        val radius = barW / 2f

        labelPaint.textSize = 12f * density
        valuePaint.textSize = 10.5f * density

        stats.forEachIndexed { idx, day ->
            val cx = colW * idx + colW / 2f
            val ratio = if (day.total <= 0) 0f else (day.done.toFloat() / day.total).coerceIn(0f, 1f)
            val pct = (ratio * 100f).toInt()
            val isToday = idx == count - 1

            barPaint.color = trackColor
            rect.set(cx - barW / 2f, topPad, cx + barW / 2f, topPad + barAreaH)
            canvas.drawRoundRect(rect, radius, radius, barPaint)

            if (ratio > 0f) {
                val filledH = (barAreaH * ratio).coerceAtLeast(barW)
                barPaint.color = if (pct >= 75) sageColor else caramelColor
                rect.set(cx - barW / 2f, topPad + barAreaH - filledH, cx + barW / 2f, topPad + barAreaH)
                canvas.drawRoundRect(rect, radius, radius, barPaint)
            }

            valuePaint.color = if (isToday) textColor else subtextColor
            valuePaint.typeface = if (isToday) Typeface.create("sans-serif-medium", Typeface.BOLD)
            else Typeface.create("sans-serif", Typeface.NORMAL)
            canvas.drawText(if (pct > 0) "$pct%" else "", cx, topPad - 7f * density, valuePaint)

            val dayName = day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.GERMAN)
                .replace(".", "")
            labelPaint.color = if (isToday) textColor else subtextColor
            labelPaint.typeface = if (isToday) Typeface.create("sans-serif-medium", Typeface.BOLD)
            else Typeface.create("sans-serif", Typeface.NORMAL)
            canvas.drawText(if (isToday) "Heute" else dayName, cx, height - 7f * density, labelPaint)
        }
    }
}
