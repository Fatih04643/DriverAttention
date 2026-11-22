package com.example.driverattention.detection

import com.example.driverattention.analysis.Point2
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ön işlemenin eğitimle (model_info.json + not defteri) birebir aynı olduğunu doğrular */
class EyePreprocessingTest {

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun gray(v: Int) = rgb(v, v, v)

    // ---- Gri tonlama ----

    @Test
    fun gray8_usesModelInfoFormula() {
        assertEquals(76, EyePreprocessing.gray8(rgb(255, 0, 0)))  // 0.299 × 255 = 76.2
        assertEquals(150, EyePreprocessing.gray8(rgb(0, 255, 0))) // 0.587 × 255 = 149.7
        assertEquals(29, EyePreprocessing.gray8(rgb(0, 0, 255)))  // 0.114 × 255 = 29.1
        assertEquals(200, EyePreprocessing.gray8(gray(200)))      // gri zaten gri
    }

    // ---- Göz kutusu ----

    @Test
    fun eyeBox_isSquareWithThirtyPercentMargin() {
        // Göz: 40 px geniş, 10 px yüksek, merkez (200, 100)
        val eye = listOf(Point2(180f, 100f), Point2(220f, 100f), Point2(200f, 95f), Point2(200f, 105f))
        val box = EyePreprocessing.eyeBox(eye, 480, 640)!!
        // Kenar = max(40, 10) + 2 × 0.3 × 40 = 64 → merkez ± 32
        assertEquals(168, box.left)
        assertEquals(232, box.right)
        assertEquals(68, box.top)
        assertEquals(132, box.bottom)
        assertEquals(box.width, box.height) // kare
    }

    @Test
    fun eyeBox_isClampedToImage() {
        val eye = listOf(Point2(2f, 10f), Point2(42f, 10f), Point2(22f, 5f), Point2(22f, 15f))
        val box = EyePreprocessing.eyeBox(eye, 480, 640)!!
        assertEquals(0, box.left)
        assertEquals(0, box.top)
        assertTrue(box.right <= 480)
    }

    @Test
    fun eyeBox_tooSmall_isNull() {
        val eye = List(4) { Point2(100f, 100f) }
        assertNull(EyePreprocessing.eyeBox(eye, 480, 640))
    }

    @Test
    fun unmirroredPixel_flipsX() {
        val p = EyePreprocessing.toUnmirroredPixel(0.25f, 0.5f, 480, 640, sourceMirrored = true)
        assertEquals(360f, p.x, 1e-3f) // (1 − 0.25) × 480
        assertEquals(320f, p.y, 1e-3f)
    }

    // ---- Aynalanmamış görüntüden kırpma ----

    @Test
    fun cropFromMirroredFrame_equalsCropFromUnmirroredFrame() {
        val w = 50
        val h = 30
        val unmirrored = IntArray(w * h) { i -> gray((i * 37) % 256) } // desenli görüntü
        // Kamera karesini aynala (FrameAnalyzer'ın yaptığı gibi): x → w − 1 − x
        val mirrored = IntArray(w * h) { i -> unmirrored[(i / w) * w + (w - 1 - i % w)] }
        val box = EyePreprocessing.EyeBox(left = 5, top = 4, right = 25, bottom = 24)

        val fromUnmirrored = EyePreprocessing.cropGray(unmirrored, w, box, sourceMirrored = false)
        val fromMirrored = EyePreprocessing.cropGray(mirrored, w, box, sourceMirrored = true)
        assertArrayEquals(fromUnmirrored, fromMirrored)
    }

    // ---- tf.image.resize (bilineer, yarım-piksel merkezli) ----

    @Test
    fun resize_sameSize_isIdentity() {
        val img = IntArray(64 * 64) { it % 256 }
        val out = EyePreprocessing.resizeBilinear(img, 64, 64)
        for (i in img.indices) assertEquals(img[i].toFloat(), out[i], 1e-3f)
    }

    @Test
    fun resize_halfSize_averages2x2Blocks() {
        // 128 → 64: kaynak = 2i + 0.5 → iki pikselin tam ortası → 2×2 blok ortalaması
        val w = 128
        val img = IntArray(w * w) { i -> if ((i % w) % 2 == 0) 100 else 200 }
        val out = EyePreprocessing.resizeBilinear(img, w, w)
        out.forEach { assertEquals(150f, it, 1e-3f) }
    }

    @Test
    fun resize_matchesTensorFlowFormula_atEdges() {
        // 4 piksellik satır [0, 100, 200, 300] → 2 piksel: kaynak 0.5 ve 2.5 → 50 ve 250
        val img = IntArray(4 * 4) { i -> (i % 4) * 100 }
        val out = EyePreprocessing.resizeBilinear(img, 4, 4, outSize = 2)
        assertEquals(50f, out[0], 1e-3f)
        assertEquals(250f, out[1], 1e-3f)
        // Büyütmede kenar: kaynak < 0 → ilk pikselin değeri (TF ile aynı clamp)
        val up = EyePreprocessing.resizeBilinear(IntArray(2 * 2) { i -> (i % 2) * 100 }, 2, 2, outSize = 4)
        assertEquals(0f, up[0], 1e-3f)     // kaynak −0.25 → 0. piksel
        assertEquals(25f, up[1], 1e-3f)    // kaynak 0.25
        assertEquals(100f, up[3], 1e-3f)   // kaynak 1.25 → son piksel
    }

    // ---- tf.round + /255 ----

    @Test
    fun normalize_roundsHalfToEven_likeTfRound() {
        val out = EyePreprocessing.normalize(floatArrayOf(126.5f, 127.5f, 0f, 255f, 10.4f))
        assertEquals(126f / 255f, out[0], 1e-6f) // 126.5 → 126 (çift)
        assertEquals(128f / 255f, out[1], 1e-6f) // 127.5 → 128 (çift)
        assertEquals(0f, out[2], 0f)
        assertEquals(1f, out[3], 0f)
        assertEquals(10f / 255f, out[4], 1e-6f)
    }

    @Test
    fun preprocess_producesModelInputShapeAndRange() {
        val w = 480
        val h = 640
        val pixels = IntArray(w * h) { gray(128) }
        val box = EyePreprocessing.eyeBox(
            listOf(Point2(180f, 100f), Point2(220f, 100f), Point2(200f, 95f), Point2(200f, 105f)), w, h,
        )
        assertNotNull(box)
        val input = EyePreprocessing.preprocess(pixels, w, box!!, sourceMirrored = true)
        assertEquals(64 * 64, input.size) // [1, 64, 64, 1]
        input.forEach { assertEquals(128f / 255f, it, 1e-6f) }
    }
}
