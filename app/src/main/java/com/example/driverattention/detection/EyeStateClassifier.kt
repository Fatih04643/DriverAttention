package com.example.driverattention.detection

import android.content.Context
import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/** İki gözün CNN sonucu */
data class CnnEyeResult(
    val closedProb: Float,     // iki gözün ortalaması
    val leftProb: Float,
    val rightProb: Float,
    val inferenceMs: Float,    // iki çıkarımın toplam süresi
    val threshold: Float,      // model_info.json eşiği (ekranda renklendirme için)
)

/**
 * CNN göz durumu sınıflandırıcısı (Colab'da MRL Eye Dataset ile eğitilen eye_state.tflite).
 *
 * Giriş  [1, 64, 64, 1] float32 — gri, /255 (ön işleme: EyePreprocessing)
 * Çıkış  [1, 1]                 — gözün KAPALI olma olasılığı (0–1)
 * Eşik   model_info.json'daki "threshold" (doğrulama setinde F1'i en yüksek yapan değer)
 *
 * Hızlandırma: Cihaz destekliyorsa GPU delegate, değilse XNNPACK ile CPU.
 * ÖNEMLİ: GPU delegate'i oluşturulduğu thread'e bağlıdır; bu sınıf tek bir thread'de
 * oluşturulup kullanılmalı (ViewModel'deki cnnExecutor).
 */
class EyeStateClassifier private constructor(
    private val interpreter: Interpreter,
    private val gpuDelegate: GpuDelegate?,
    val threshold: Float,
) {
    /** "GPU" veya "CPU" — debug ekranında ve raporda gösterilir */
    val acceleratorName: String = if (gpuDelegate != null) "GPU" else "CPU"

    private val inputBuffer: ByteBuffer = ByteBuffer
        .allocateDirect(4 * EyePreprocessing.INPUT_SIZE * EyePreprocessing.INPUT_SIZE)
        .order(ByteOrder.nativeOrder())
    private val output = Array(1) { FloatArray(1) }

    /** Tek göz: 4096 değerlik ön işlenmiş giriş → kapalı olasılığı */
    fun closedProbability(input: FloatArray): Float {
        inputBuffer.rewind()
        inputBuffer.asFloatBuffer().put(input)
        interpreter.run(inputBuffer, output)
        return output[0][0]
    }

    /** İki gözü ayrı çalıştırır, olasılıkların ortalamasını alır (model_info.json) */
    fun classify(leftInput: FloatArray, rightInput: FloatArray): CnnEyeResult {
        val start = SystemClock.elapsedRealtimeNanos()
        val left = closedProbability(leftInput)
        val right = closedProbability(rightInput)
        val ms = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000f
        return CnnEyeResult((left + right) / 2f, left, right, ms, threshold)
    }

    fun close() {
        interpreter.close()
        gpuDelegate?.close()
    }

    companion object {
        private const val TAG = "EyeStateClassifier"
        const val MODEL_FILE = "eye_state.tflite"
        const val INFO_FILE = "model_info.json"

        /** Modeli yükler; dosya yoksa veya bozuksa null (uygulama EAR ile devam eder) */
        fun create(context: Context): EyeStateClassifier? = try {
            val model = loadModel(context)
            val threshold = JSONObject(context.assets.open(INFO_FILE).bufferedReader().use { it.readText() })
                .getDouble("threshold").toFloat()

            val (interpreter, delegate) = createWithGpu(model) ?: (createCpu(model) to null)
            logTensorShapes(interpreter)
            EyeStateClassifier(interpreter, delegate, threshold).also {
                Log.i(TAG, "Model yüklendi: ${it.acceleratorName}, eşik=$threshold")
            }
        } catch (e: Exception) {
            Log.e(TAG, "CNN göz modeli yüklenemedi, EAR kullanılacak", e)
            null
        }

        private fun loadModel(context: Context): MappedByteBuffer {
            // Model APK'da sıkıştırılmadan durur (build.gradle: noCompress "tflite"); doğrudan bellek eşlenir
            val fd = context.assets.openFd(MODEL_FILE)
            FileInputStream(fd.fileDescriptor).use { stream ->
                return stream.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
            }
        }

        private fun createWithGpu(model: MappedByteBuffer): Pair<Interpreter, GpuDelegate>? {
            var delegate: GpuDelegate? = null
            return try {
                val compat = CompatibilityList()
                if (!compat.isDelegateSupportedOnThisDevice) return null
                delegate = GpuDelegate(compat.bestOptionsForThisDevice)
                Interpreter(model, Interpreter.Options().addDelegate(delegate)) to delegate
            } catch (e: Throwable) {
                Log.w(TAG, "GPU delegate kullanılamadı, CPU'ya geçiliyor: ${e.message}")
                delegate?.close()
                null
            }
        }

        private fun createCpu(model: MappedByteBuffer) = Interpreter(
            model,
            Interpreter.Options().setUseXNNPACK(true).setNumThreads(2),
        )

        /** Modelin gerçek giriş/çıkış boyutlarını log'a yaz (model_info.json ile uyuşuyor mu?) */
        private fun logTensorShapes(interpreter: Interpreter) {
            val input = interpreter.getInputTensor(0)
            val output = interpreter.getOutputTensor(0)
            Log.i(
                TAG,
                "Giriş ${input.shape().contentToString()} ${input.dataType()} · " +
                    "çıkış ${output.shape().contentToString()} ${output.dataType()}",
            )
        }
    }
}
