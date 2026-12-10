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

/** Liebevolle, minimalistische Dackel-Illustration für den Kopfbereich. */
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

        // Sanfter cremefarbener Hintergrundkreis
        fill.color = 0x26FFF8EE
        canvas.drawCircle(ox + s * 0.52f, oy + s * 0.54f, s * 0.44f, fill)

        // Weicher Boden-Schatten
        fill.color = 0x263A2010
        rect.set(ox + s * 0.16f, oy + s * 0.77f, ox + s * 0.84f, oy + s * 0.85f)
        canvas.drawOval(rect, fill)

        val cream = 0xFFFFF7EB.toInt()
        val creamShadow = 0xFFEEDBC2.toInt()
        val earBrown = 0xFF6E3D20.toInt()
        val espresso = 0xFF3A2416.toInt()
        val collarSage = 0xFF6B8E6E.toInt()
        val gold = 0xFFF2C66D.toInt()
        val blush = 0x55E28B7E

        // Hintere Beine (leicht abgedunkelt für Tiefe)
        fill.color = creamShadow
        rect.set(ox + s * 0.25f, oy + s * 0.62f, ox + s * 0.34f, oy + s * 0.80f)
        canvas.drawRoundRect(rect, s * 0.045f, s * 0.045f, fill)
        rect.set(ox + s * 0.58f, oy + s * 0.62f, ox + s * 0.67f, oy + s * 0.80f)
        canvas.drawRoundRect(rect, s * 0.045f, s * 0.045f, fill)

        // Wedelnder Dackelschwanz
        val wagDeg = sin(tailPhase * Math.PI * 2.0).toFloat() * 14f
        canvas.save()
        canvas.rotate(wagDeg, ox + s * 0.22f, oy + s * 0.56f)
        stroke.color = cream
        stroke.strokeWidth = s * 0.065f
        path.reset()
        path.moveTo(ox + s * 0.22f, oy + s * 0.56f)
        path.quadTo(ox + s * 0.10f, oy + s * 0.49f, ox + s * 0.13f, oy + s * 0.38f)
        canvas.drawPath(path, stroke)
        canvas.restore()

        // Langer Dackelkörper
        fill.color = cream
        rect.set(ox + s * 0.19f, oy + s * 0.47f, ox + s * 0.72f, oy + s * 0.68f)
        canvas.drawRoundRect(rect, s * 0.11f, s * 0.11f, fill)

        // Vordere Beine (helles Creme)
        rect.set(ox + s * 0.21f, oy + s * 0.60f, ox + s * 0.31f, oy + s * 0.81f)
        canvas.drawRoundRect(rect, s * 0.05f, s * 0.05f, fill)
        rect.set(ox + s * 0.54f, oy + s * 0.60f, ox + s * 0.64f, oy + s * 0.81f)
        canvas.drawRoundRect(rect, s * 0.05f, s * 0.05f, fill)

        // Brust & Hals
        path.reset()
        path.moveTo(ox + s * 0.56f, oy + s * 0.53f)
        path.quadTo(ox + s * 0.64f, oy + s * 0.34f, ox + s * 0.74f, oy + s * 0.35f)
        path.lineTo(ox + s * 0.76f, oy + s * 0.56f)
        path.quadTo(ox + s * 0.68f, oy + s * 0.66f, ox + s * 0.56f, oy + s * 0.63f)
        path.close()
        canvas.drawPath(path, fill)

        // Kopf & lange Dackelschnauze
        canvas.drawCircle(ox + s * 0.73f, oy + s * 0.38f, s * 0.125f, fill)
        rect.set(ox + s * 0.73f, oy + s * 0.34f, ox + s * 0.94f, oy + s * 0.47f)
        canvas.drawRoundRect(rect, s * 0.065f, s * 0.065f, fill)

        // Salbeigrünes Halsband + goldene Marke
        stroke.color = collarSage
        stroke.strokeWidth = s * 0.052f
        canvas.drawLine(ox + s * 0.61f, oy + s * 0.48f, ox + s * 0.74f, oy + s * 0.53f, stroke)
        fill.color = gold
        canvas.drawCircle(ox + s * 0.75f, oy + s * 0.55f, s * 0.032f, fill)

        // Typisches Schlappohr (warmes Kastanienbraun)
        fill.color = earBrown
        rect.set(ox + s * 0.62f, oy + s * 0.34f, ox + s * 0.74f, oy + s * 0.55f)
        canvas.save()
        canvas.rotate(10f, ox + s * 0.68f, oy + s * 0.40f)
        canvas.drawRoundRect(rect, s * 0.065f, s * 0.065f, fill)
        canvas.restore()

        // Rosiges Bäckchen
        fill.color = blush
        canvas.drawCircle(ox + s * 0.79f, oy + s * 0.43f, s * 0.028f, fill)

        // Auge + Glanzpunkt
        fill.color = espresso
        if (celebrate) {
            // Fröhliches geschlossenes Lach-Auge bei 100 %
            stroke.color = espresso
            stroke.strokeWidth = s * 0.025f
            rect.set(ox + s * 0.755f, oy + s * 0.355f, ox + s * 0.815f, oy + s * 0.405f)
            canvas.drawArc(rect, 200f, 140f, false, stroke)
        } else {
            canvas.drawCircle(ox + s * 0.785f, oy + s * 0.375f, s * 0.024f, fill)
            fill.color = Color.WHITE
            canvas.drawCircle(ox + s * 0.792f, oy + s * 0.368f, s * 0.009f, fill)
        }

        // Nasenspitze
        fill.color = espresso
        canvas.drawCircle(ox + s * 0.925f, oy + s * 0.388f, s * 0.027f, fill)

        // Kleine Herzen über dem Rücken bei 100 % erledigt
        if (celebrate) {
            drawMiniHeart(canvas, ox + s * 0.44f, oy + s * 0.27f, s * 0.085f, gold)
            drawMiniHeart(canvas, ox + s * 0.56f, oy + s * 0.20f, s * 0.060f, cream)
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

/** Spielerischer Dackel-Fortschrittspfad mit Pfotenspur und Knochen-Ziel. */
class DackelProgressTrackView(ctx: Context) : View(ctx) {
    var progress = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val pad = h * 0.45f
        val barH = h * 0.32f
        val cy = h / 2f
        val startX = pad
        val endX = w - pad
        val span = (endX - startX).coerceAtLeast(1f)

        // Hintergrund-Pfad
        paint.style = Paint.Style.FILL
        paint.color = 0x38FFF8EE
        rect.set(startX, cy - barH / 2f, endX, cy + barH / 2f)
        canvas.drawRoundRect(rect, barH / 2f, barH / 2f, paint)

        // Gefüllter Fortschrittspfad
        val fillEnd = startX + span * progress
        paint.color = 0xFFFFE5B8.toInt()
        rect.set(startX, cy - barH / 2f, fillEnd.coerceAtLeast(startX + barH), cy + barH / 2f)
        canvas.drawRoundRect(rect, barH / 2f, barH / 2f, paint)

        // Zielpunkt rechts (goldener Punkt)
        paint.color = if (progress >= 0.99f) 0xFFF7D179.toInt() else 0x80FFF8EE.toInt()
        canvas.drawCircle(endX, cy, h * 0.24f, paint)

        // Laufender Marker auf dem Pfad
        val knobX = startX + span * progress
        paint.color = 0xFFFFFBF4.toInt()
        canvas.drawCircle(knobX, cy, h * 0.36f, paint)
        paint.color = 0xFF8C512F.toInt()
        canvas.drawCircle(knobX, cy, h * 0.16f, paint)
    }
}

/** Runder Fortschrittsring (z. B. für den Gassi- und Spiel-Timer). */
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

            // Track
            barPaint.color = trackColor
            rect.set(cx - barW / 2f, topPad, cx + barW / 2f, topPad + barAreaH)
            canvas.drawRoundRect(rect, radius, radius, barPaint)

            // Gefüllter Balken
            if (ratio > 0f) {
                val filledH = (barAreaH * ratio).coerceAtLeast(barW)
                barPaint.color = if (pct >= 75) sageColor else caramelColor
                rect.set(cx - barW / 2f, topPad + barAreaH - filledH, cx + barW / 2f, topPad + barAreaH)
                canvas.drawRoundRect(rect, radius, radius, barPaint)
            }

            // Prozent oben
            valuePaint.color = if (isToday) textColor else subtextColor
            valuePaint.typeface = if (isToday) Typeface.create("sans-serif-medium", Typeface.BOLD)
            else Typeface.create("sans-serif", Typeface.NORMAL)
            canvas.drawText(if (pct > 0) "$pct%" else "", cx, topPad - 7f * density, valuePaint)

            // Wochentag unten
            val dayName = day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.GERMAN)
                .replace(".", "")
            labelPaint.color = if (isToday) textColor else subtextColor
            labelPaint.typeface = if (isToday) Typeface.create("sans-serif-medium", Typeface.BOLD)
            else Typeface.create("sans-serif", Typeface.NORMAL)
            canvas.drawText(if (isToday) "Heute" else dayName, cx, height - 7f * density, labelPaint)
        }
    }
}
