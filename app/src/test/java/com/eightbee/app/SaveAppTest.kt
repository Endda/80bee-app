package com.eightbee.app

import com.eightbee.app.features.PhoneApp
import com.eightbee.app.features.SaveAppController
import com.eightbee.app.features.SaveDestination
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipInputStream

/** The rules are the site's: see 80bee-web/scripts/test-save-app.js. */
class SaveAppTest {
    private val contacts = PhoneApp("com.google.android.contacts", "Contacts")
    private val chrome = PhoneApp("com.android.chrome", "Chrome")
    private val android16 = Capture("apps/save-sdk36")
    private val android8 = Capture("apps/save-sdk26")

    private class FakeDestination : SaveDestination {
        var bytes = ByteArrayOutputStream()
        var isDeleted = false

        override fun open() = bytes

        override fun delete() {
            isDeleted = true
        }
    }

    private fun phone(capture: Capture) = FakePhone().apply {
        intercept = { command -> if (command.startsWith("getprop")) null else capture.reply(command) }
        connection.files = { it.substringAfterLast('/').toByteArray() }
    }

    private fun FakePhone.use(action: SaveAppController.() -> Unit): Pair<SaveAppController, String> {
        lateinit var controller: SaveAppController
        val output = runJobs { scope, runner ->
            controller = SaveAppController(scope, { connection }, runner, { emptyMap() }, Dispatchers.Unconfined)
            controller.action()
        }
        return controller to output
    }

    @Test
    fun anAppsFilesAreReadFromRealOutput() {
        val split = checkNotNull(phone(android16).use { open(contacts) }.first.state.value.files)
        assertEquals("the current version, not the original", "4.92.26.1020425048", split.version)
        assertEquals(listOf(22_215_562L, 270_546L, 53_570L, 139_235L), split.parts.map { it.size })
        assertEquals("com.google.android.contacts-4.92.26.1020425048.apks", split.fileName(contacts.packageName))
        val single = checkNotNull(phone(android8).use { open(chrome) }.first.state.value.files)
        assertEquals("com.android.chrome-69.0.3497.100.apk", single.fileName(chrome.packageName))
        assertEquals("a_b-1.0_beta_2_.apk", single.copy(version = "1.0 beta (2)").fileName("a/b"))
        assertEquals("a.b.apk", single.copy(version = "").fileName("a.b"))
    }

    @Test
    fun oneApkIsSavedAsItIs() {
        val file = FakeDestination()
        val (controller, output) = phone(android8).use {
            open(chrome)
            save(file)
        }
        assertEquals("Chrome.apk", file.bytes.toString())
        assertFalse(file.isDeleted)
        assertEquals("Chrome is saved.", output)
        assertEquals(output, controller.state.value.status)
        assertNull(controller.state.value.percent)
    }

    @Test
    fun partsAreSavedTogetherInAFileThatSideloadCanRead() {
        val file = FakeDestination()
        phone(android16).use {
            open(contacts)
            save(file)
        }
        val saved = ZipInputStream(ByteArrayInputStream(file.bytes.toByteArray())).use { zip ->
            generateSequence { zip.nextEntry }.map { it.name to zip.readBytes().decodeToString() }.toList()
        }
        val names = listOf("base.apk", "split_config.en.apk", "split_config.x86_64.apk", "split_config.xxhdpi.apk")
        assertEquals(names.map { it to it }, saved)
    }

    @Test
    fun aCopyThatStopsPartwayIsRemoved() {
        val phone = phone(android16)
        phone.connection.files = { path -> if ("x86_64" in path) throw IOException("The phone is gone.") else byteArrayOf(1) }
        val file = FakeDestination()
        val (controller, output) = phone.use {
            open(contacts)
            save(file)
        }
        assertTrue(file.isDeleted)
        assertEquals("Error: The phone is gone.", output)
        assertEquals("The phone is gone.", controller.state.value.status)
        assertNull(controller.state.value.percent)
    }

    @Test
    fun anAppThatWasClosedMeanwhileIsNotSaved() {
        val file = FakeDestination()
        val (_, output) = phone(android16).use {
            open(contacts)
            onConnectionChanged()
            save(file)
        }
        assertTrue(file.isDeleted)
        assertTrue(output, output.startsWith("Nothing was saved"))
        assertArrayEquals(ByteArray(0), file.bytes.toByteArray())
    }

    @Test
    fun goingBackWhileItSavesDoesNotStopIt() {
        val phone = phone(android8)
        val file = FakeDestination()
        lateinit var controller: SaveAppController
        phone.connection.files = { path -> path.toByteArray().also { controller.close() } }
        val (_, output) = phone.use {
            controller = this
            open(chrome)
            save(file)
        }
        assertEquals("Chrome is saved.", output)
        assertFalse(file.isDeleted)
        assertNull(controller.state.value.app)
    }

    @Test
    fun anAppThatCannotBeSavedSaysWhy() {
        fun problem(paths: Reply, sizes: Reply = Reply("1")): String {
            val phone = FakePhone().apply {
                intercept = { if (it.startsWith("pm path")) paths else if (it.startsWith("stat")) sizes else null }
            }
            val state = phone.use { open(chrome) }.first.state.value
            assertNull(state.files)
            return state.status
        }
        assertTrue(problem(Reply(exitCode = 1)).startsWith("The phone has no APK"))
        val path = Reply("package:/data/app/base.apk")
        assertTrue(problem(path, Reply("stat: '/data/app/base.apk': Permission denied", 1)).contains("doesn't let"))
        assertEquals("This app is 5.0 GB. The most 80bee can save is 4.3 GB.", problem(path, Reply("5000000000")))
    }
}
