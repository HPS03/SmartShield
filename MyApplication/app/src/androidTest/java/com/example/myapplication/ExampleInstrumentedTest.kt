package com.example.myapplication

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assert.*

@RunWith(AndroidJUnit4::class)
class ExampleInstrumentedTest {
    @Test fun bundledModelLoadsAndFlagsRisk() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val engine = ShieldModels.get(app)
        assertEquals(917, engine.features("Meet tomorrow").size)
        val result = engine.analyze("Your account blocked. Verify account now http://example.xyz")
        assertEquals("HIGH RISK", result.verdict)
        assertEquals(6, result.hamSpikes)
        assertEquals(7, result.spamSpikes)
    }
}
