package com.eightbee.app

import com.eightbee.app.features.ClearCachesController
import com.eightbee.app.features.ClearCachesState
import com.eightbee.app.features.StorageSpace
import com.eightbee.app.features.formatBytes
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The rules are the site's: see 80bee-web/scripts/test-clear-caches.js. */
class ClearCachesTest {
    private val capture = Capture("apps/repair-sdk36")
    private var freeKb = 8_650_976L

    /** Clearing frees [freedKb] and prints [reply]. */
    private fun phone(freedKb: Long, reply: Reply? = null) = FakePhone().apply {
        intercept = { command ->
            when {
                command.startsWith("df ") -> capture.reply(command).run { copy(output.replace("8650976", freeKb.toString())) }
                command.startsWith("pm trim-caches ") -> (reply ?: capture.reply(command)).also { freeKb += freedKb }
                else -> null
            }
        }
    }

    private fun FakePhone.use(action: ClearCachesController.() -> Unit): Pair<ClearCachesState, String> {
        lateinit var controller: ClearCachesController
        val output = runJobs { scope, runner ->
            controller = ClearCachesController(scope, { connection }, runner, Dispatchers.Unconfined)
            controller.action()
        }
        return controller.state.value to output
    }

    @Test
    fun theSpaceIsShownAndTheCachesAreCleared() {
        assertEquals(StorageSpace(16_337_876L * 1024, 8_650_976L * 1024), phone(0).use { refresh() }.first.space)
        val phone = phone(freedKb = 200_000)
        val (state, output) = phone.use { clear() }
        assertEquals("Done: 205 MB freed.", state.status)
        assertEquals(state.status, output)
        assertEquals(8_850_976L * 1024, state.space?.free)
        assertEquals(1, phone.commands.count { it == "pm trim-caches 4096G" })
    }

    @Test
    fun nothingToClearIsNotAFailure() {
        assertEquals("Done. There was almost nothing to clear.", phone(freedKb = -300).use { clear() }.first.status)
        val refusals = listOf(Reply("", 1), Reply("Error: no"), Reply("java.lang.SecurityException: no"), Reply("Exception occurred"))
        for (refused in refusals) {
            assertEquals("The phone didn't clear the caches.", phone(freedKb = 0, refused).use { clear() }.first.status)
        }
    }

    @Test
    fun aPhoneThatDoesNotSayItsSpaceIsNotCleared() {
        val phone = FakePhone().apply { intercept = { if (it.startsWith("df ")) Reply("df: /data: Permission denied", 1) else null } }
        assertNull(phone.use { refresh() }.first.space)
        assertEquals("The phone's free space couldn't be read.", phone.use { clear() }.first.status)
        assertEquals(0, phone.commands.count { it.startsWith("pm ") })
    }

    @Test
    fun anUnpluggedPhonesResultIsDropped() {
        val phone = phone(freedKb = 200_000)
        lateinit var controller: ClearCachesController
        val answer = phone.intercept
        phone.intercept = { command -> answer(command).also { if (command.startsWith("pm ")) controller.onConnectionChanged() } }
        phone.use {
            controller = this
            clear()
        }
        assertEquals(ClearCachesState(), controller.state.value)
    }

    @Test
    fun sizesAreInThousands() {
        assertEquals(listOf("0 KB", "54 KB", "22 MB", "4.3 GB"), listOf(0L, 53_570, 22_215_562, 4_294_967_296).map(::formatBytes))
    }
}
