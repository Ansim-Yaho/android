package com.safehighway.ai

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.safehighway.ai.classifier.TfliteSafetyClassifier
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GoldenTfliteInstrumentedTest {
    @Test
    fun tfliteOutputsMatchPythonGoldenFiles() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val appContext = instrumentation.targetContext
        val testContext = instrumentation.context
        val expected = JSONObject(readAsset(testContext, "golden_tests/golden_expected_outputs.json"))
        val outputs = expected.getJSONArray("outputs")

        val classifier = TfliteSafetyClassifier(appContext)
        try {
            for (i in 0 until outputs.length()) {
                val item = outputs.getJSONObject(i)
                val inputFile = item.getString("input_file")
                val input = parseNormalizedInput(readAsset(testContext, "golden_tests/$inputFile"))
                val result = classifier.executeNormalizedInference(input)
                val probabilities = item.getJSONArray("probabilities")
                val expectedRisk = probabilities.getDouble(1)

                assertEquals("risk probability for $inputFile", expectedRisk, result.riskProbabilityLocal, TOLERANCE)
                assertEquals("risk score for $inputFile", expectedRisk * 100.0, result.safetyRiskScoreLocal, TOLERANCE * 100.0)
                assertTrue("risk probability must be finite", result.riskProbabilityLocal.isFinite())
            }
        } finally {
            classifier.closeClassifier()
        }
    }

    private fun parseNormalizedInput(text: String): FloatArray {
        val rows = JSONObject(text).getJSONArray("normalized_input")
        val flattened = FloatArray(100 * 8)
        var index = 0
        for (rowIndex in 0 until rows.length()) {
            val row = rows.getJSONArray(rowIndex)
            for (featureIndex in 0 until row.length()) {
                flattened[index++] = row.getDouble(featureIndex).toFloat()
            }
        }
        return flattened
    }

    private fun readAsset(context: android.content.Context, path: String): String {
        return context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    companion object {
        private const val TOLERANCE = 1e-4
    }
}
