package com.example.driverattention.detection

import com.example.driverattention.analysis.Point2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * CNN göz modeli için ön işleme — model_info.json ve eğitim not defteriyle BİREBİR aynı.
 *
 * Neden bu kadar titiz? Bir CNN, eğitimde gördüğü girdi dağılımını bekler. Telefonda farklı
 * bir yeniden boyutlandırma ya da normalizasyon kullanılırsa model "hiç görmediği" görüntüler
 * alır ve doğruluğu sessizce düşer (hata vermez, sadece yanlış tahmin eder).
 *
 * Eğitimdeki zincir (goz_modeli_egitimi.ipynb → load_image + make_ds):
 *   1) 8 bit gri görüntü            (MRL görüntüleri zaten gri; telefonda 0.299R+0.587G+0.114B)
 *   2) tf.image.resize(64, 64)      (bilineer, yarım-piksel merkezli, yumuşatmasız)
 *   3) tf.round → uint8             (tf.round: tam yarımı ÇİFT sayıya yuvarlar: 126.5→126, 127.5→128)
 *   4) / 255.0                      → [0, 1]
 *
 * Göz kutusu (model_info.json):
 *   - Sol göz landmark 33, 133, 159, 145 · sağ göz 362, 263, 386, 374 (köşeler + üst/alt kapak)
 *   - Bu noktaları çevreleyen kutu → kare yapılır → her yöne göz genişliğinin %30'u kadar pay
 *   - Görüntü sınırlarına kırpılır (clamp)
 *   - Kırpma AYNALANMAMIŞ görüntüden yapılır
 *
 * Bu sınıf Android'e bağımlı değildir (pikseller IntArray ARGB): birim testleriyle doğrulanır.
 */
object EyePreprocessing {

    const val INPUT_SIZE = 64
    const val MARGIN_RATIO = 0.30f

    val LEFT_EYE_BOX = intArrayOf(33, 133, 159, 145)
    val RIGHT_EYE_BOX = intArrayOf(362, 263, 386, 374)

    /** Piksel kutusu: [left, right) × [top, bottom) — sağ/alt kenar hariç */
    data class EyeBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
    }

    /**
     * Göz kutusunu hesaplar.
     * @param points göz landmark'ları, AYNALANMAMIŞ görüntünün piksel koordinatlarında
     * @return kutu; göz görüntü dışındaysa ya da çok küçükse null
     */
    fun eyeBox(points: List<Point2>, imageWidth: Int, imageHeight: Int): EyeBox? {
        val minX = points.minOf { it.x }
        val maxX = points.maxOf { it.x }
        val minY = points.minOf { it.y }
        val maxY = points.maxOf { it.y }
        val eyeWidth = maxX - minX
        if (eyeWidth < 2f) return null

        // Kare yap (uzun kenar), sonra her yöne göz genişliğinin %30'u kadar pay ekle
        val cx = (minX + maxX) / 2f
        val cy = (minY + maxY) / 2f
        val half = max(eyeWidth, maxY - minY) / 2f + MARGIN_RATIO * eyeWidth

        val box = EyeBox(
            left = floor(cx - half).toInt().coerceIn(0, imageWidth),
            top = floor(cy - half).toInt().coerceIn(0, imageHeight),
            right = ceil(cx + half).toInt().coerceIn(0, imageWidth),
            bottom = ceil(cy + half).toInt().coerceIn(0, imageHeight),
        )
        return if (box.width >= 2 && box.height >= 2) box else null
    }

    /**
     * MediaPipe noktasını (aynalı karede, normalize) aynalanmamış görüntünün pikseline çevirir.
     * Aynalama x'i ters çevirir:  x_aynasız = (1 − x_aynalı) · genişlik
     */
    fun toUnmirroredPixel(nx: Float, ny: Float, imageWidth: Int, imageHeight: Int, sourceMirrored: Boolean) =
        Point2(if (sourceMirrored) (1f - nx) * imageWidth else nx * imageWidth, ny * imageHeight)

    /** 8 bit gri değer: round(0.299·R + 0.587·G + 0.114·B) */
    fun gray8(argb: Int): Int {
        val r = argb shr 16 and 0xFF
        val g = argb shr 8 and 0xFF
        val b = argb and 0xFF
        return Math.rint(0.299 * r + 0.587 * g + 0.114 * b).toInt().coerceIn(0, 255)
    }

    /**
     * Kutuyu gri olarak kırpar. Kutu AYNALANMAMIŞ görüntünün koordinatlarındadır.
     *
     * Elimizdeki kare aynalıysa ([sourceMirrored]), aynalanmamış görüntünün (x, y) pikseli
     * aynalı karede (genişlik − 1 − x, y) konumundadır. Bu yüzden ayrı bir aynasız kopya
     * oluşturmadan, doğrudan doğru pikselleri okuyarak "aynalanmamış görüntüden" kırpmış oluruz.
     */
    fun cropGray(pixels: IntArray, imageWidth: Int, box: EyeBox, sourceMirrored: Boolean): IntArray {
        val out = IntArray(box.width * box.height)
        var i = 0
        for (y in box.top until box.bottom) {
            val row = y * imageWidth
            for (x in box.left until box.right) {
                val srcX = if (sourceMirrored) imageWidth - 1 - x else x
                out[i++] = gray8(pixels[row + srcX])
            }
        }
        return out
    }

    /**
     * tf.image.resize(method=bilinear, antialias=False) ile aynı formül (TF2, yarım-piksel merkez):
     *   kaynak = (hedef + 0.5) · ölçek − 0.5
     *   alt = max(floor(kaynak), 0),  üst = min(ceil(kaynak), boyut − 1),  oran = kaynak − floor(kaynak)
     * Sonuç ondalıklıdır (0..255), yuvarlama ayrı adımdır.
     */
    fun resizeBilinear(gray: IntArray, width: Int, height: Int, outSize: Int = INPUT_SIZE): FloatArray {
        val out = FloatArray(outSize * outSize)
        val scaleX = width.toFloat() / outSize
        val scaleY = height.toFloat() / outSize
        for (oy in 0 until outSize) {
            val inY = (oy + 0.5f) * scaleY - 0.5f
            val y0 = max(floor(inY).toInt(), 0)
            val y1 = min(ceil(inY).toInt(), height - 1)
            val fy = inY - floor(inY)
            for (ox in 0 until outSize) {
                val inX = (ox + 0.5f) * scaleX - 0.5f
                val x0 = max(floor(inX).toInt(), 0)
                val x1 = min(ceil(inX).toInt(), width - 1)
                val fx = inX - floor(inX)
                val top = gray[y0 * width + x0] + (gray[y0 * width + x1] - gray[y0 * width + x0]) * fx
                val bottom = gray[y1 * width + x0] + (gray[y1 * width + x1] - gray[y1 * width + x0]) * fx
                out[oy * outSize + ox] = top + (bottom - top) * fy
            }
        }
        return out
    }

    /** tf.round (yarımı çifte) → uint8 → / 255 */
    fun normalize(resized: FloatArray): FloatArray =
        FloatArray(resized.size) { (Math.rint(resized[it].toDouble()).coerceIn(0.0, 255.0) / 255.0).toFloat() }

    /** Tam zincir: kırp → gri → 64×64 → yuvarla → /255. Sonuç modele verilecek 4096 değer. */
    fun preprocess(pixels: IntArray, imageWidth: Int, box: EyeBox, sourceMirrored: Boolean): FloatArray =
        normalize(resizeBilinear(cropGray(pixels, imageWidth, box, sourceMirrored), box.width, box.height))
}
