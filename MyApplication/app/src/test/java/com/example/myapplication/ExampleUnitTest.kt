package com.example.myapplication

import org.junit.Test
import org.junit.Assert.*
import java.io.File

class ExampleUnitTest {
    @Test fun portableEngineUsesBundledWeights() {
        val assets = File("src/main/assets").let { if (it.isDirectory) it else File("app/src/main/assets") }
        val engine = ShieldEngine { name -> File(assets, name).inputStream() }
        assertEquals("LOWER RISK", engine.analyze("Can we meet tomorrow for lunch?").verdict)
        assertEquals(917, engine.features("hello").size)
    }
}
