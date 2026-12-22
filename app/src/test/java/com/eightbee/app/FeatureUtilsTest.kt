package com.eightbee.app

import com.eightbee.app.features.parseKeyValueOutput
import com.eightbee.app.features.parsePmListPackages
import com.eightbee.app.features.runShellExact
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class FeatureUtilsTest {

    @Test
    fun parsePmListPackages_parsesTrimmedPackageIds() {
        val raw = """
            package:com.example.one
              package:com.example.two
            package:
            unrelated line
        """.trimIndent()
        assertEquals(listOf("com.example.one", "com.example.two"), parsePmListPackages(raw))
    }

    @Test
    fun parseKeyValueOutput_extractsMarkerPairsAndIgnoresNoise() {
        val raw = """
            WARNING: linker warning
            __K_dns_mode__=hostname
            __K_matrix__=0.5,0,0,0
            __K_empty__=
        """.trimIndent()

        val parsed = parseKeyValueOutput(raw)
        assertEquals("hostname", parsed["dns_mode"])
        assertEquals("0.5,0,0,0", parsed["matrix"])
        assertEquals("", parsed["empty"])
        assertEquals(3, parsed.size)
    }

    @Test
    fun runShellExact_keepsSpacesAndFailsOnOutputCutShort() {
        fun run(raw: String) = runBlocking {
            FakeConnectionManager(shellResponder = { raw }).runShellExact("x").run { output to exitCode }
        }
        assertEquals("  a \r\n b  " to 0, run("80bee-start\n  a \r\n b  \n80bee-exit:0"))
        assertEquals("" to 127, run("80bee-start\n80bee-exit:127"))
        assertEquals("a\nb" to 1, run("80bee-start\r\na\r\nb\r\n80bee-exit:1"))
        for (cut in listOf("", "80bee-start\na", "80bee-start\na\n80bee-exit:", "a\n80bee-exit:0")) {
            assertTrue(cut, runCatching { run(cut) }.exceptionOrNull() is IOException)
        }
    }
}
