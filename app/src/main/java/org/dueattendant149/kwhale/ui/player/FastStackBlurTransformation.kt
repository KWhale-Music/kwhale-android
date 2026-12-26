package org.dueattendant149.kwhale.ui.player

import android.graphics.Bitmap
import coil.size.Size
import coil.transform.Transformation

/**
 * Lightweight off-main box-blur transformation applied to tiny (64x64) artwork bitmaps.
 * Eliminates the per-frame GPU RenderEffect `Modifier.blur(32.dp)` stutter during player
 * transitions and drag gestures while keeping a rich ambient tonal backdrop.
 */
internal class FastStackBlurTransformation(
    private val radius: Int = 6,
    private val passes: Int = 2,
) : Transformation {

    override val cacheKey: String = "FastStackBlurTransformation(r=$radius,p=$passes)"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val src = if (input.config == Bitmap.Config.ARGB_8888 && input.isMutable) {
            input
        } else {
            input.copy(Bitmap.Config.ARGB_8888, true) ?: return input
        }
        val w = src.width
        val h = src.height
        if (w <= 2 || h <= 2 || radius <= 0) return src

        val pixels = IntArray(w * h)
        val tmp = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val r = radius.coerceAtMost((minOf(w, h) - 1).coerceAtLeast(1))
        val div = r * 2 + 1

        repeat(passes) {
            // Horizontal pass
            for (y in 0 until h) {
                var rs = 0
                var gs = 0
                var bs = 0
                val rowOff = y * w
                for (i in -r..r) {
                    val c = pixels[rowOff + i.coerceIn(0, w - 1)]
                    rs += (c ushr 16) and 0xFF
                    gs += (c ushr 8) and 0xFF
                    bs += c and 0xFF
                }
                for (x in 0 until w) {
                    tmp[rowOff + x] = (0xFF shl 24) or ((rs / div) shl 16) or ((gs / div) shl 8) or (bs / div)
                    val add = pixels[rowOff + (x + r + 1).coerceIn(0, w - 1)]
                    val sub = pixels[rowOff + (x - r).coerceIn(0, w - 1)]
                    rs += ((add ushr 16) and 0xFF) - ((sub ushr 16) and 0xFF)
                    gs += ((add ushr 8) and 0xFF) - ((sub ushr 8) and 0xFF)
                    bs += (add and 0xFF) - (sub and 0xFF)
                }
            }
            // Vertical pass
            for (x in 0 until w) {
                var rs = 0
                var gs = 0
                var bs = 0
                for (i in -r..r) {
                    val c = tmp[i.coerceIn(0, h - 1) * w + x]
                    rs += (c ushr 16) and 0xFF
                    gs += (c ushr 8) and 0xFF
                    bs += c and 0xFF
                }
                for (y in 0 until h) {
                    pixels[y * w + x] = (0xFF shl 24) or ((rs / div) shl 16) or ((gs / div) shl 8) or (bs / div)
                    val add = tmp[(y + r + 1).coerceIn(0, h - 1) * w + x]
                    val sub = tmp[(y - r).coerceIn(0, h - 1) * w + x]
                    rs += ((add ushr 16) and 0xFF) - ((sub ushr 16) and 0xFF)
                    gs += ((add ushr 8) and 0xFF) - ((sub ushr 8) and 0xFF)
                    bs += (add and 0xFF) - (sub and 0xFF)
                }
            }
        }
        src.setPixels(pixels, 0, w, 0, 0, w, h)
        return src
    }
}
