package com.chessbot.app

import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.RectF
import com.chessbot.app.chess.Piece
import com.chessbot.app.chess.Position
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class Calibration(
    val corners: FloatArray,
    val screenW: Int,
    val screenH: Int
) {
    fun valid(): Boolean = corners.size == 8 && screenW > 0 && screenH > 0
}

class BoardGeometry(
    private val calib: Calibration,
    val flipped: Boolean
) {
    private val tlX = calib.corners[0]
    private val tlY = calib.corners[1]
    private val trX = calib.corners[2]
    private val trY = calib.corners[3]
    private val brX = calib.corners[4]
    private val brY = calib.corners[5]
    private val blX = calib.corners[6]
    private val blY = calib.corners[7]

    fun screenPoint(u: Float, v: Float): PointF {
        val x = (1 - u) * (1 - v) * tlX + u * (1 - v) * trX + u * v * brX + (1 - u) * v * blX
        val y = (1 - u) * (1 - v) * tlY + u * (1 - v) * trY + u * v * brY + (1 - u) * v * blY
        return PointF(x, y)
    }

    fun cellUv(square: Int): Pair<Float, Float> {
        val file = square and 7
        val rank = square shr 3
        val u = if (flipped) (7 - file) / 8f else file / 8f
        val v = if (flipped) rank / 8f else (7 - rank) / 8f
        return u to v
    }

    fun squareCenter(square: Int): PointF {
        val (u, v) = cellUv(square)
        return screenPoint(u + 1f / 16f, v + 1f / 16f)
    }

    fun sample(bitmap: Bitmap, pixels: IntArray, square: Int, size: Int, out: IntArray) {
        val (u0, v0) = cellUv(square)
        val scaleX = bitmap.width.toFloat() / calib.screenW
        val scaleY = bitmap.height.toFloat() / calib.screenH
        val w = bitmap.width
        val h = bitmap.height
        var idx = 0
        for (py in 0 until size) {
            for (px in 0 until size) {
                val u = u0 + (px + 0.5f) / size / 8f
                val v = v0 + (py + 0.5f) / size / 8f
                val p = screenPoint(u, v)
                val x = (p.x * scaleX).roundToInt().coerceIn(0, w - 1)
                val y = (p.y * scaleY).roundToInt().coerceIn(0, h - 1)
                out[idx++] = pixels[y * w + x]
            }
        }
    }

    fun aspectMatches(bitmap: Bitmap): Boolean {
        if (calib.screenW <= 0 || calib.screenH <= 0) return false
        val shot = bitmap.width.toFloat() / bitmap.height
        val calibrated = calib.screenW.toFloat() / calib.screenH
        return abs(shot - calibrated) < 0.05f
    }

    fun boardBounds(): RectF {
        val xs = floatArrayOf(tlX, trX, brX, blX)
        val ys = floatArrayOf(tlY, trY, brY, blY)
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (x in xs) {
            if (x < minX) minX = x
            if (x > maxX) maxX = x
        }
        for (y in ys) {
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        return RectF(minX, minY, maxX, maxY)
    }
}

private const val PATCH = 24
private const val BG_THRESHOLD_SQ = 32 * 32

class Patch(
    val mask: BooleanArray,
    val hist: FloatArray,
    val meanR: Float,
    val meanG: Float,
    val meanB: Float,
    val fg: Float
)

class Recognition(
    val pieces: IntArray,
    val dists: FloatArray,
    val reliable: BooleanArray
) {
    fun reliableCount(): Int {
        var n = 0
        for (r in reliable) if (r) n++
        return n
    }

    fun matches(position: Position, minReliable: Int = 55): Boolean {
        var n = 0
        for (i in 0..63) {
            if (reliable[i]) {
                n++
                if (pieces[i] != position.squares[i]) return false
            }
        }
        return n >= minReliable
    }
}

class BoardRecognizer(private val geometry: BoardGeometry) {
    private class Template(val piece: Int, val patch: Patch)

    private var pixels = IntArray(0)
    private val templates = ArrayList<Template>(32)
    private val patchPixels = IntArray(PATCH * PATCH)
    private val bins = IntArray(32768)
    private val touched = IntArray(PATCH * PATCH)

    private fun ensurePixels(bitmap: Bitmap) {
        val size = bitmap.width * bitmap.height
        if (pixels.size != size) pixels = IntArray(size)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    fun buildTemplates(bitmap: Bitmap, position: Position) {
        ensurePixels(bitmap)
        templates.clear()
        for (sq in 0..63) {
            val piece = position.squares[sq]
            if (piece == Piece.EMPTY) continue
            geometry.sample(bitmap, pixels, sq, PATCH, patchPixels)
            templates.add(Template(piece, extract(patchPixels)))
        }
    }

    fun recognize(bitmap: Bitmap): Recognition {
        ensurePixels(bitmap)
        val pieces = IntArray(64)
        val dists = FloatArray(64) { 1f }
        val reliable = BooleanArray(64)
        val bestPerPiece = HashMap<Int, Float>(16)

        for (sq in 0..63) {
            geometry.sample(bitmap, pixels, sq, PATCH, patchPixels)
            val patch = extract(patchPixels)

            if (patch.fg < 0.012f) {
                pieces[sq] = Piece.EMPTY
                dists[sq] = 0f
                reliable[sq] = true
                continue
            }
            if (templates.isEmpty()) {
                pieces[sq] = Piece.EMPTY
                reliable[sq] = false
                continue
            }

            bestPerPiece.clear()
            for (t in templates) {
                val d = distance(patch, t.patch)
                val prev = bestPerPiece[t.piece]
                if (prev == null || d < prev) bestPerPiece[t.piece] = d
            }

            var bestPiece = Piece.EMPTY
            var bestD = Float.MAX_VALUE
            var secondD = Float.MAX_VALUE
            for ((p, d) in bestPerPiece) {
                if (d < bestD) {
                    secondD = bestD
                    bestD = d
                    bestPiece = p
                } else if (d < secondD) {
                    secondD = d
                }
            }

            pieces[sq] = bestPiece
            dists[sq] = bestD
            val margin = if (secondD == Float.MAX_VALUE) 1f else secondD - bestD
            reliable[sq] = bestD < 0.58f && margin > 0.015f
        }

        return Recognition(pieces, dists, reliable)
    }

    private fun extract(px: IntArray): Patch {
        var touchedCount = 0
        for (c in px) {
            val key = (((c shr 19) and 31) shl 10) or
                (((c shr 11) and 31) shl 5) or
                ((c shr 3) and 31)
            if (bins[key] == 0) touched[touchedCount++] = key
            bins[key]++
        }

        var modalKey = 0
        var modalCount = -1
        for (i in 0 until touchedCount) {
            val k = touched[i]
            val cnt = bins[k]
            if (cnt > modalCount) {
                modalCount = cnt
                modalKey = k
            }
        }

        var sr = 0L
        var sg = 0L
        var sb = 0L
        var bn = 0
        for (c in px) {
            val key = (((c shr 19) and 31) shl 10) or
                (((c shr 11) and 31) shl 5) or
                ((c shr 3) and 31)
            if (key == modalKey) {
                sr += (c shr 16) and 0xFF
                sg += (c shr 8) and 0xFF
                sb += c and 0xFF
                bn++
            }
        }
        for (i in 0 until touchedCount) bins[touched[i]] = 0

        val bgR = if (bn > 0) (sr / bn).toInt() else 0
        val bgG = if (bn > 0) (sg / bn).toInt() else 0
        val bgB = if (bn > 0) (sb / bn).toInt() else 0

        val mask = BooleanArray(px.size)
        val hist = FloatArray(27)
        var count = 0
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L

        for (i in px.indices) {
            val c = px[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val dr = r - bgR
            val dg = g - bgG
            val db = b - bgB
            if (dr * dr + dg * dg + db * db > BG_THRESHOLD_SQ) {
                mask[i] = true
                count++
                sumR += r
                sumG += g
                sumB += b
                val ri = (r * 3 / 256).coerceIn(0, 2)
                val gi = (g * 3 / 256).coerceIn(0, 2)
                val bi = (b * 3 / 256).coerceIn(0, 2)
                hist[ri * 9 + gi * 3 + bi] += 1f
            }
        }

        val fg = count.toFloat() / px.size
        if (count > 0) {
            for (i in hist.indices) hist[i] /= count.toFloat()
        }
        val mr = if (count > 0) sumR.toFloat() / count else 0f
        val mg = if (count > 0) sumG.toFloat() / count else 0f
        val mb = if (count > 0) sumB.toFloat() / count else 0f

        return Patch(mask, hist, mr, mg, mb, fg)
    }

    private fun distance(a: Patch, b: Patch): Float {
        var inter = 0
        var union = 0
        for (i in a.mask.indices) {
            val x = a.mask[i]
            val y = b.mask[i]
            if (x && y) inter++
            if (x || y) union++
        }
        val iou = if (union == 0) 1f else inter.toFloat() / union
        var hd = 0f
        for (i in 0..26) hd += abs(a.hist[i] - b.hist[i])
        hd *= 0.5f
        val dr = a.meanR - b.meanR
        val dg = a.meanG - b.meanG
        val db = a.meanB - b.meanB
        val md = sqrt(dr * dr + dg * dg + db * db) / 441f
        return 0.55f * (1f - iou) + 0.30f * hd + 0.15f * md
    }
}
