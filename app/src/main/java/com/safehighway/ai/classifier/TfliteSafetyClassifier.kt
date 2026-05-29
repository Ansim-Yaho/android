package com.safehighway.ai.classifier

import android.content.Context
import android.util.Log
import org.json.JSONObject
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class LocalInferenceResult(
    val riskProbabilityLocal: Double,
    val safetyRiskScoreLocal: Double,
    val modelVersion: String,
    val isValid: Boolean = true,
    val errorMessage: String? = null
)

class TfliteSafetyClassifier(private val context: Context) {
    private val tag = "TfliteSafetyClassifier"

    private val modelFileName = "safehighway_sensor8_binary_gru_dynamic_quant.tflite"
    private val versionFileName = "model_version_binary.json"
    private val statsFileName = "preprocess_stats.json"

    private var interpreter: Interpreter? = null
    private var modelVersion: String = "0.2.0-binary-risk"
    private var preprocessMean = FloatArray(8) { 0.0f }
    private var preprocessStd = FloatArray(8) { 1.0f }
    private var initializationError: String? = null

    init {
        try {
            loadModelVersion()
            loadPreprocessStats()
            val options = Interpreter.Options().apply {
                setNumThreads(2)
                setUseNNAPI(false)
            }
            interpreter = Interpreter(loadModelFile(modelFileName), options)
            Log.i(tag, "TFLite model loaded. version=$modelVersion")
        } catch (e: Exception) {
            initializationError = e.message
            Log.e(tag, "TFLite model initialization failed: ${e.message}", e)
        }
    }

    fun isReady(): Boolean = interpreter != null

    fun initializationErrorMessage(): String? = initializationError

    fun modelVersionName(): String = modelVersion

    fun tensorSummary(): String {
        val engine = interpreter ?: return "interpreter=not_initialized, error=${initializationError ?: "unknown"}"
        return try {
            val inputShape = engine.getInputTensor(0).shape().contentToString()
            val outputShape = engine.getOutputTensor(0).shape().contentToString()
            "interpreter=ready, input=$inputShape, output=$outputShape"
        } catch (e: Exception) {
            "interpreter=ready, tensor_summary_failed=${e.message ?: "unknown"}"
        }
    }

    fun executeLocalInference(flattenedFeatures: FloatArray): LocalInferenceResult {
        return executeInferenceInternal(normalizeFlattenedFeatures(flattenedFeatures))
    }

    fun executeNormalizedInference(normalizedFlattenedFeatures: FloatArray): LocalInferenceResult {
        return executeInferenceInternal(normalizedFlattenedFeatures)
    }

    private fun executeInferenceInternal(normalizedFlattenedFeatures: FloatArray): LocalInferenceResult {
        val engine = interpreter
        if (engine == null) {
            return invalidResult(initializationError ?: "TFLite interpreter is not initialized")
        }

        val inputTensorShape = Array(1) { Array(100) { FloatArray(8) } }
        var sourceIndex = 0
        for (timestep in 0 until 100) {
            for (featureIndex in 0 until 8) {
                inputTensorShape[0][timestep][featureIndex] =
                    if (sourceIndex < normalizedFlattenedFeatures.size) normalizedFlattenedFeatures[sourceIndex++] else 0.0f
            }
        }

        val outputTensorBuffer = Array(1) { FloatArray(2) }
        val startTime = System.nanoTime()
        try {
            engine.run(inputTensorShape, outputTensorBuffer)
        } catch (e: Exception) {
            Log.e(tag, "TFLite inference failed: ${e.message}", e)
            return invalidResult(e.message ?: "TFLite inference failed")
        }
        val durationMs = (System.nanoTime() - startTime) / 1_000_000.0

        val riskProbability = outputTensorBuffer[0][1].toDouble()
        if (!riskProbability.isFinite()) {
            return invalidResult("TFLite output is not finite")
        }
        val clippedRiskProbability = riskProbability.coerceIn(0.0, 1.0)
        val safetyRiskScore = clippedRiskProbability * 100.0
        Log.d(tag, "TFLite inference done: ${String.format("%.2f", durationMs)}ms, risk=$clippedRiskProbability")
        return LocalInferenceResult(
            riskProbabilityLocal = clippedRiskProbability,
            safetyRiskScoreLocal = safetyRiskScore,
            modelVersion = modelVersion
        )
    }

    private fun invalidResult(reason: String): LocalInferenceResult {
        Log.e(tag, "Local AI unavailable: $reason")
        return LocalInferenceResult(
            riskProbabilityLocal = 0.0,
            safetyRiskScoreLocal = 0.0,
            modelVersion = modelVersion,
            isValid = false,
            errorMessage = reason
        )
    }

    private fun normalizeFlattenedFeatures(flattenedFeatures: FloatArray): FloatArray {
        return FloatArray(flattenedFeatures.size) { index ->
            val featureIndex = index % 8
            val mean = preprocessMean.getOrNull(featureIndex) ?: 0.0f
            val std = preprocessStd.getOrNull(featureIndex)?.takeIf { it != 0.0f } ?: 1.0f
            (flattenedFeatures[index] - mean) / std
        }
    }

    private fun loadModelVersion() {
        val jsonText = loadAssetText(versionFileName)
        if (jsonText.isNotEmpty()) {
            modelVersion = JSONObject(jsonText).optString("model_version", modelVersion)
        }
    }

    private fun loadPreprocessStats() {
        val jsonText = loadAssetText(statsFileName)
        if (jsonText.isEmpty()) return
        val json = JSONObject(jsonText)
        val meanJson = json.getJSONArray("mean")
        val stdJson = json.getJSONArray("std")
        preprocessMean = FloatArray(meanJson.length()) { meanJson.getDouble(it).toFloat() }
        preprocessStd = FloatArray(stdJson.length()) { stdJson.getDouble(it).toFloat() }
    }

    private fun loadAssetText(fileName: String): String {
        return context.assets.open(fileName).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun loadModelFile(modelPath: String): ByteBuffer {
        val modelBytes = context.assets.open(modelPath).use { inputStream ->
            inputStream.readBytes()
        }
        return ByteBuffer.allocateDirect(modelBytes.size)
            .order(ByteOrder.nativeOrder())
            .apply {
                put(modelBytes)
                rewind()
            }
    }

    fun closeClassifier() {
        interpreter?.close()
        interpreter = null
    }
}
