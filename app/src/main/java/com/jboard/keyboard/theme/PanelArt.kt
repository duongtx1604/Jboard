package com.jboard.keyboard.theme

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * A drawing of thin lines behind the keys. It starts in the upper right corner and fades out
 * towards the lower left. Ten motifs come from Modern Ditto's themes, five are traditional
 * Japanese patterns and five Chinese ones. Made from code, so there are no pictures to ship.
 * [lines] is the colour in the corner, then the colour further away.
 */
data class PanelArt(val kind: Kind, val lines: Fill, val onDark: Boolean = false) {
    /** The lines at their strongest. Light lines on dark stand out more, so they are fainter. */
    val strength: Float get() = if (onDark) 0.32f else 0.55f

    enum class Kind(val id: String) {
        SAKURA("sakura"), SNOW("snow"), STARS("stars"), WAVES("waves"), MAPLE("maple"),
        LOTUS("lotus"), AURORA("aurora"), BAMBOO("bamboo"), NEW_YEAR("newyear"), PEAKS("peaks"),
        SEIGAIHA("seigaiha"), ASANOHA("asanoha"), SHIPPO("shippo"), KIKKO("kikko"), ZEN("zen"),
        CLOUDS("clouds"), CRACKLE("crackle"), FRET("fret"), LATTICE("lattice"), PORCELAIN("porcelain");

        companion object { fun of(id: String?): Kind? = entries.firstOrNull { it.id == id } }
    }

    companion object {
        /** The light behind the lines. */
        const val GLOW = 0.12f
    }
}

/** Draws a [PanelArt]. The lines are made once per width and theme; after that it is one bitmap copy. */
class PanelArtPainter {
    private var mask: Bitmap? = null
    private var maskKind: PanelArt.Kind? = null
    private var maskScale = 0f
    private var shadersFor: List<Any>? = null
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Fills [width] × [height] px from 0, 0. [scale] is px per dp; smaller shows more of the drawing. */
    fun draw(canvas: Canvas, width: Int, height: Int, scale: Float, art: PanelArt) {
        if (width <= 0 || height <= 0 || scale <= 0f) return
        val w = width / scale
        val reach = reach(w)
        val lines = maskFor(width, min(height, ceil(reach * scale).toInt()), scale, art.kind)
        val key = listOf(art, width, scale)
        if (shadersFor != key) {
            val near = ColorMath.withAlpha(art.lines.colors.first(), 0xFF)
            val far = ColorMath.withAlpha(art.lines.colors.last(), 0xFF)
            linePaint.shader = LinearGradient(width + 10f * scale, 0f, width - 300f * scale, 110f * scale, near, far, Shader.TileMode.CLAMP)
            linePaint.alpha = (art.strength * 255).toInt()
            glowPaint.shader = RadialGradient(width - 40f * scale, 0f, reach * 0.9f * scale,
                ColorMath.withAlpha(near, (PanelArt.GLOW * 255).toInt()), ColorMath.withAlpha(near, 0), Shader.TileMode.CLAMP)
            shadersFor = key
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glowPaint)
        // An alpha-only bitmap takes its colour from the paint.
        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawBitmap(lines, 0f, 0f, linePaint)
        canvas.restore()
    }

    private fun maskFor(width: Int, height: Int, scale: Float, kind: PanelArt.Kind): Bitmap {
        val old = mask
        val same = old != null && maskKind == kind && maskScale == scale && old.width == width
        // The panel gets taller and shorter as panels open; only a taller one needs new lines.
        if (same && old!!.height >= height) return old
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8)
        bmp.density = Bitmap.DENSITY_NONE // already in px: never scaled when drawn
        val c = Canvas(bmp)
        c.scale(scale, scale)
        val w = width / scale; val h = height / scale
        ArtLines(c, w, h).draw(kind)
        val reach = reach(w)
        c.drawRect(0f, 0f, w, h, Paint().apply {
            shader = RadialGradient(w - 70f, 14f, reach, intArrayOf(OPAQUE, OPAQUE, 0x8C000000.toInt(), 0x30000000, 0), floatArrayOf(0f, 0.16f, 0.45f, 0.75f, 1f), Shader.TileMode.CLAMP)
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        })
        mask = bmp; maskKind = kind; maskScale = scale
        return bmp
    }

    /** How far from the corner the lines go, in dp. */
    private fun reach(w: Float) = (w * 0.98f).coerceIn(150f, 480f)

    private companion object { const val OPAQUE = 0xFF000000.toInt() }
}

/** The drawings, in dp, anchored to the upper right corner of a [w] × [h] area. */
private class ArtLines(private val c: Canvas, private val w: Float, private val h: Float) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.9f; color = 0xFF000000.toInt() }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
    private val path = Path()
    /** Takes away what is drawn already, for shapes that cover the ones behind. */
    private val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }

    fun draw(kind: PanelArt.Kind) = when (kind) {
        PanelArt.Kind.SAKURA -> sakura()
        PanelArt.Kind.SNOW -> snow()
        PanelArt.Kind.STARS -> stars()
        PanelArt.Kind.WAVES -> waves()
        PanelArt.Kind.MAPLE -> maple()
        PanelArt.Kind.LOTUS -> lotus()
        PanelArt.Kind.AURORA -> aurora()
        PanelArt.Kind.BAMBOO -> bamboo()
        PanelArt.Kind.NEW_YEAR -> newYear()
        PanelArt.Kind.PEAKS -> peaks()
        PanelArt.Kind.SEIGAIHA -> seigaiha()
        PanelArt.Kind.ASANOHA -> asanoha()
        PanelArt.Kind.SHIPPO -> shippo()
        PanelArt.Kind.KIKKO -> kikko()
        PanelArt.Kind.ZEN -> zen()
        PanelArt.Kind.CLOUDS -> clouds()
        PanelArt.Kind.CRACKLE -> crackle()
        PanelArt.Kind.FRET -> fret()
        PanelArt.Kind.LATTICE -> lattice()
        PanelArt.Kind.PORCELAIN -> porcelain()
    }

    /** The same numbers on every phone and every run. */
    private class Numbers(private var value: Int) {
        fun next(from: Float, to: Float): Float {
            value = value * 1103515245 + 12345
            return from + (to - from) * ((value ushr 16) and 0x7fff) / 32767f
        }
    }

    private inline fun ring(x: Float, y: Float, steps: Int, turn: Float = 0f, radius: (Float) -> Float) {
        path.reset()
        for (i in 0 until steps) {
            val a = i * 2f * PI / steps; val r = radius(a)
            val px = x + r * cos(a + turn); val py = y + r * sin(a + turn)
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        c.drawPath(path, pen)
    }

    /** From left to right along [height]. */
    private inline fun across(height: (Float) -> Float) {
        path.reset()
        var x = -6f
        path.moveTo(x, height(x))
        while (x <= w + 6f) { x += 3f; path.lineTo(x, height(x)) }
    }

    /** Five soft petals that turn a little from line to line. */
    private fun sakura() {
        for (k in 0 until 58) ring(w - 84f, 22f, 150) { a -> (14 + k * 8.5f) * (1 + 0.2f * cos(5 * a + k * 0.13f) + 0.05f * cos(10 * a + k * 0.26f)) }
    }

    /** Turned hexagons, a crystal seen from above. */
    private fun snow() {
        for (k in 0 until 50) { val r = 6f * 1.095f.pow(k); ring(w - 88f, 24f, 6, turn = k * 0.105f) { r } }
    }

    /** Traces of the stars in a photo with a long exposure. */
    private fun stars() {
        val n = Numbers(5)
        var r = 6f
        while (r < 520f) {
            pen.strokeWidth = n.next(0.5f, 1.5f)
            val count = if (r < 60f) 2 else 4
            for (i in 0 until count) c.drawArc(w - 96f - r, 6f - r, w - 96f + r, 6f + r, i * 360f / count + n.next(0f, 60f), n.next(18f, 64f), false, pen)
            r += n.next(1.6f, 4.6f)
        }
    }

    /** A sheet of lines that turns over. */
    private fun waves() {
        for (k in 0 until 64) {
            across { x -> val u = (x - w) / 150f; 40f + (k - 16) * (4.4f + 2.9f * sin(u * 1.5f + 0.4f)) + 20f * sin(u * 1.9f + k * 0.07f) }
            c.drawPath(path, pen)
        }
    }

    /** Growth rings of a tree. */
    private fun maple() {
        val n = Numbers(9)
        var r = 3f; var k = 0
        while (r < 520f) {
            r += n.next(3.2f, 8.5f)
            pen.strokeWidth = n.next(0.6f, 1.5f)
            val s = min(1f, r / 90f); val d = k * 0.035f; val size = r
            ring(w - 104f, 18f, 160) { a -> size * (1 + 0.10f * cos(a + 0.6f)) + s * (7 * sin(2 * a + d) + 4 * sin(3 * a - 1.4f * d + 1) + 1.8f * sin(7 * a + 2 * d)) }
            k++
        }
    }

    /** Two rings on water that meet. */
    private fun lotus() {
        for ((x, y) in listOf(w - 58f to 8f, w - 196f to 58f)) {
            var r = 5f
            while (r < 420f) { c.drawOval(x - r, y - r * 0.8f, x + r, y + r * 0.8f, pen); r += 7.5f }
        }
    }

    /** Rays of light that hang from a bent line. */
    private fun aurora() {
        for (layer in 0 until 8) {
            val shift = layer % 2 * 1.3f
            var x = 0f
            while (x < w) {
                val u = (w - x) / 62f + layer * 1.7f
                val top = 14f + layer % 2 * 12 + layer / 2 * 88 + 15 * sin(u) + 7 * sin(u * 2.3f + 1)
                val length = 34 + 26 * sin(u * 1.4f + 2) + 14 * sin(u * 5.1f)
                c.drawLine(x + shift, top - length * 0.35f, x + shift, top + max(8f, length), pen)
                x += 2.6f
            }
        }
    }

    /** Two sets of stems with a small angle between them, and a few fireflies. */
    private fun bamboo() {
        var x = -40f
        while (x < w + 60f) {
            c.drawLine(x, -10f, x, LONG, pen)
            c.drawLine(x + 22f, -10f, x + 22f - (LONG + 10f) * 0.11f, LONG, pen)
            x += 5f
        }
        val n = Numbers(11)
        for (i in 0 until 16) c.drawCircle(w - n.next(10f, 300f), n.next(6f, 220f), n.next(1.2f, 2.6f), dot)
    }

    /** Fireworks: bursts of thin rays with a spark at the end of each. */
    private fun newYear() {
        val n = Numbers(3)
        val x = w - 92f; val y = 24f
        for (ring in 0 until 5) {
            val count = 60 + ring * 36
            val from = 10f + ring * 62f; val to = 58f + ring * 74f
            for (i in 0 until count) {
                val a = (i + ring * 0.5f) * 2f * PI / count; val r = to + n.next(-14f, 10f)
                c.drawLine(x + from * cos(a), y + from * sin(a), x + r * cos(a), y + r * sin(a), pen)
                c.drawCircle(x + (r + 3f) * cos(a), y + (r + 3f) * sin(a), 1f, dot)
            }
        }
    }

    /** Profiles of a mountain range; the front ones cover the ones behind. */
    private fun peaks() {
        for (k in 0 until 58) {
            val base = 22f + k * 6.4f
            val line: (Float) -> Float = { x ->
                val u = (x - w + 110) / 74 + 0.25f * sin(k * 0.7f); val v = (x - w + 220) / 60 - 0.2f * sin(k * 0.5f + 1)
                val height = 34 * exp(-u * u) * (0.75f + 0.25f * sin(k * 1.3f)) + 20 * exp(-v * v) * (0.7f + 0.3f * cos(k * 0.9f))
                base - height * (1 + 0.22f * sin(x * 0.21f + k * 2.1f) + 0.14f * sin(x * 0.47f + k * 1.1f))
            }
            across(line)
            path.lineTo(w + 9f, base + 60f); path.lineTo(-6f, base + 60f); path.close()
            c.drawPath(path, clear)
            across(line)
            c.drawPath(path, pen)
        }
    }

    // ---------------------------------------------------------------- Japan

    /** Blue sea waves: rows of fans, each over the row above. */
    private fun seigaiha() {
        val r = 32f
        var y = -r / 2; var row = 0
        while (y < h + r) {
            var x = w + r - if (row % 2 == 0) 0f else r
            while (x > -r) {
                c.drawCircle(x, y + r, r, clear)
                for (k in 0 until 4) c.drawCircle(x, y + r, r * (1f - k * 0.24f), pen)
                x -= 2 * r
            }
            y += r / 2; row++
        }
    }

    /** Hemp leaf: a net of triangles with a line from each middle to its corners. */
    private fun asanoha() {
        val s = 54f; val rise = s * 0.8660254f
        var y = -rise * 0.4f; var row = 0
        while (y < h) {
            var x = w + s * if (row % 2 == 0) 0.5f else 1f
            while (x > -s) {
                // The triangle that points down from this corner, then the one that points up.
                spokes(x - s, y, x, y, x - s / 2, y + rise)
                spokes(x - s / 2, y + rise, x + s / 2, y + rise, x, y)
                c.drawLine(x - s, y, x, y, pen); c.drawLine(x, y, x - s / 2, y + rise, pen); c.drawLine(x, y, x + s / 2, y + rise, pen)
                x -= s
            }
            y += rise; row++
        }
    }
    private fun spokes(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float) {
        val mx = (x0 + x1 + x2) / 3; val my = (y0 + y1 + y2) / 3
        c.drawLine(mx, my, x0, y0, pen); c.drawLine(mx, my, x1, y1, pen); c.drawLine(mx, my, x2, y2, pen)
    }

    /** Seven treasures: circles that overlap by a quarter, with a small flower in each gap. */
    private fun shippo() {
        val r = 27f
        for (j in -1..(h / r).toInt() + 1) for (i in -1..(w / r).toInt() + 1) {
            val x = w - 20f - i * r; val y = 14f + j * r
            if ((i + j) % 2 == 0) { c.drawCircle(x, y, r, pen); c.drawCircle(x, y, r - 2.6f, pen) }
            else ring(x, y, 40) { a -> 3.6f + 1.6f * cos(4 * a) }
        }
    }

    /** Tortoise shell: hexagons in hexagons around a flower. */
    private fun kikko() {
        val r = 30f; val dx = r * 1.7320508f
        for (j in -1..(h / (r * 1.5f)).toInt() + 1) for (i in -1..(w / dx).toInt() + 1) {
            val x = w - 22f - i * dx - if (j % 2 == 0) 0f else dx / 2; val y = 12f + j * r * 1.5f
            for (k in floatArrayOf(1f, 0.8f, 0.7f)) ring(x, y, 6, turn = PI / 6) { r * k }
            ring(x, y, 60, turn = PI / 6) { a -> 7.5f + 3.2f * cos(6 * a) }
            c.drawCircle(x, y, 2f, pen)
        }
    }

    /** A dry garden: raked sand that runs around the stones. */
    private fun zen() {
        var y = 3f
        while (y < h) { val at = y; across { x -> at + 2.2f * sin(x / 46f) }; c.drawPath(path, pen); y += 6f }
        for ((x, sy, size) in listOf(Triple(w - 92f, 26f, 11f), Triple(w - 226f, 118f, 8f), Triple(w - 44f, 176f, 9f))) {
            val turns = 9
            c.drawCircle(x, sy, size + turns * 6f + 2f, clear)
            for (k in 0..turns) ring(x, sy, 90) { a -> (size + k * 6f) * (1 + (0.12f * cos(2 * a + 0.5f) + 0.05f * cos(3 * a)) * (1f - k / (turns + 1f))) }
            ring(x, sy, 60) { a -> size * 0.45f * (1 + 0.1f * cos(3 * a)) }
        }
    }

    // ---------------------------------------------------------------- China

    /** Lucky clouds: curls that sit on a flat base with long tails. */
    private fun clouds() {
        for (j in -1..(h / 58f).toInt() + 1) for (i in -1..(w / 150f).toInt() + 1) {
            val x = w - 78f - i * 150f - if (j % 2 == 0) 0f else 75f; val y = 44f + j * 58f
            for (k in 0 until 3) c.drawLine(x - 58f + k * 9f, y + k * 4.5f, x + 66f - k * 15f, y + k * 4.5f, pen)
            curl(x - 31f, y, 15f, 1f); curl(x + 33f, y, 13f, -1f); curl(x + 15f, y - 7f, 18f, -1f); curl(x - 9f, y - 11f, 23f, 1f)
        }
    }
    /** A round puff cut flat at the base, with a spiral inside. */
    private fun curl(x: Float, y: Float, r: Float, side: Float) {
        c.drawCircle(x, y, r, clear)
        c.drawCircle(x, y, r, pen)
        spiral(x, y, r - 3.2f, 1.6f, if (side > 0) 0f else PI, side * 2.4f)
    }
    /** From radius [from] in to [to], starting at angle [at]; [turns] below 0 runs the other way. */
    private fun spiral(x: Float, y: Float, from: Float, to: Float, at: Float, turns: Float) {
        path.reset()
        for (i in 0..70) {
            val t = i / 70f; val a = at + t * turns * 2f * PI; val r = from + (to - from) * t
            if (i == 0) path.moveTo(x + r * cos(a), y + r * sin(a)) else path.lineTo(x + r * cos(a), y + r * sin(a))
        }
        c.drawPath(path, pen)
    }

    /** Cracked ice, as in celadon glaze: pieces split again and again. */
    private fun crackle() {
        val n = Numbers(21)
        // Always the same height, so the cracks stay where they are when the panel grows.
        split(floatArrayOf(w - 520f, -20f, w + 20f, -20f, w + 20f, 500f, w - 520f, 500f), n, 0)
    }
    private fun split(p: FloatArray, n: Numbers, depth: Int) {
        val size = p.size / 2
        var area = 0f; var longest = 0; var best = -1f
        for (i in 0 until size) {
            val x = p[i * 2]; val y = p[i * 2 + 1]; val k = (i + 1) % size; val dx = p[k * 2] - x; val dy = p[k * 2 + 1] - y
            area += x * p[k * 2 + 1] - p[k * 2] * y
            if (dx * dx + dy * dy > best) { best = dx * dx + dy * dy; longest = i }
        }
        if (kotlin.math.abs(area) / 2 < 950f || depth > 14) return
        // From the longest side to the one across from it.
        val other = (longest + size / 2) % size
        fun on(i: Int, t: Float): Pair<Float, Float> { val k = (i + 1) % size; return p[i * 2] + (p[k * 2] - p[i * 2]) * t to p[i * 2 + 1] + (p[k * 2 + 1] - p[i * 2 + 1]) * t }
        val (ax, ay) = on(longest, n.next(0.3f, 0.7f)); val (bx, by) = on(other, n.next(0.25f, 0.75f))
        pen.strokeWidth = max(0.7f, 1.5f - depth * 0.08f)
        c.drawLine(ax, ay, bx, by, pen)
        fun piece(from: Int, to: Int, x0: Float, y0: Float, x1: Float, y1: Float): FloatArray {
            val out = ArrayList<Float>(); out += x0; out += y0
            var i = (from + 1) % size
            while (true) { out += p[i * 2]; out += p[i * 2 + 1]; if (i == to) break; i = (i + 1) % size }
            out += x1; out += y1
            return out.toFloatArray()
        }
        split(piece(longest, other, ax, ay, bx, by), n, depth + 1)
        split(piece(other, longest, bx, by, ax, ay), n, depth + 1)
    }

    /** Thunder fret, as on old bronzes: square spirals in pairs. */
    private fun fret() {
        val s = 44f; val step = 5.5f
        for (j in -1..(h / s).toInt() + 1) for (i in -1..(w / s).toInt() + 1) {
            val m = if ((i + j) % 2 == 0) 1f else -1f
            val x = w - 26f - i * s; val y = 18f + j * s
            path.reset()
            var a = s / 2 - step / 2
            path.moveTo(x - m * (a + step), y + a)
            path.lineTo(x + m * a, y + a)
            while (a > step * 0.6f) {
                path.lineTo(x + m * a, y - a); path.lineTo(x - m * a, y - a)
                path.lineTo(x - m * a, y + a - step); a -= step
                path.lineTo(x + m * a, y + a)
            }
            c.drawPath(path, pen)
        }
    }

    /** A garden window: eight-sided frames held together by small squares. */
    private fun lattice() {
        val s = 66f; val r = s / 2; val cut = r * 0.4142136f
        for (j in -1..(h / s).toInt() + 1) for (i in -1..(w / s).toInt() + 1) {
            val x = w - 30f - i * s; val y = 20f + j * s
            for (k in floatArrayOf(1f, 0.9f, 0.52f)) {
                val a = r * k; val b = cut * k
                path.reset()
                path.moveTo(x - b, y - a); path.lineTo(x + b, y - a); path.lineTo(x + a, y - b); path.lineTo(x + a, y + b)
                path.lineTo(x + b, y + a); path.lineTo(x - b, y + a); path.lineTo(x - a, y + b); path.lineTo(x - a, y - b)
                path.close(); c.drawPath(path, pen)
            }
            val near = r * 0.52f; val far = r * 0.9f
            c.drawLine(x, y - near, x, y - far, pen); c.drawLine(x, y + near, x, y + far, pen)
            c.drawLine(x - near, y, x - far, y, pen); c.drawLine(x + near, y, x + far, y, pen)
            ring(x, y, 60) { a -> 7.5f + 3f * cos(4 * a) }
            // The small square in the gap between four frames.
            ring(x + r, y + r, 4) { (r - cut) * 0.62f }
        }
    }

    /** Blue and white porcelain: a winding vine with a flower in every bend. */
    private fun porcelain() {
        val half = 62f; val rowGap = 74f
        for (j in -1..(h / rowGap).toInt() + 1) {
            val base = 34f + j * rowGap; val shift = if (j % 2 == 0) 0f else half
            across { x -> base + 17f * sin((x - w + shift) * PI / half) }
            c.drawPath(path, pen)
            for (i in -1..(w / half).toInt() + 2) {
                val x = w - shift - half * (i + 0.5f)
                val up = if (((i % 2) + 2) % 2 == 0) -1f else 1f // where the vine is
                val y = base - up * 7f
                // Tendrils that leave the vine and curl around the flower.
                spiral(x, y, 25f, 17f, up * PI * 0.5f, 0.62f); spiral(x, y, 25f, 17f, up * PI * 0.5f, -0.3f)
                ring(x, y, 80) { a -> 11f + 3.4f * cos(8 * a) }
                ring(x, y, 80) { a -> 6.4f + 1.8f * cos(8 * a) }
                c.drawCircle(x, y, 2.4f, pen)
                // Leaves on the outside of the bend.
                for (side in floatArrayOf(-1f, 1f)) leaf(x + side * 9f, base + up * 17f, side * 0.9f, up)
            }
        }
    }
    private fun leaf(x: Float, y: Float, lean: Float, up: Float) {
        val tx = x + lean * 13f; val ty = y + up * 11f
        path.reset(); path.moveTo(x, y)
        path.lineTo(x + lean * 10f, y + up * 2.5f); path.lineTo(tx + lean * 1.5f, ty - up * 3.5f); path.lineTo(tx, ty)
        path.lineTo(x + lean * 6f, y + up * 9f); path.lineTo(x + lean * 1f, y + up * 5f); path.close()
        c.drawPath(path, pen)
    }

    private companion object {
        const val PI = 3.14159265f
        /** Lower than any keyboard, so the slant doesn't change with the height. */
        const val LONG = 500f
    }
}
