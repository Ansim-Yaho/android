package com.safehighway.ai

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.safehighway.ai.classifier.TfliteSafetyClassifier
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TfliteSafetyClassifierInstrumentedTest {

    @Test
    fun tfliteModelLoadsAndRunsOnAndroidRuntime() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val classifier = TfliteSafetyClassifier(context)
        val result = classifier.executeNormalizedInference(FloatArray(100 * 8))
        classifier.closeClassifier()

        assertTrue("TFLite inference failed: ${result.errorMessage}", result.isValid)
        assertTrue(result.riskProbabilityLocal in 0.0..1.0)
        assertTrue(result.safetyRiskScoreLocal in 0.0..100.0)
    }
}
