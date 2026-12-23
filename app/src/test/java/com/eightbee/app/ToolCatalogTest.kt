package com.eightbee.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ToolCatalogTest {

    /** The app's real strings, read from strings.xml because unit tests have no Resources. */
    private val strings: Map<Int, String> = run {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/values/strings.xml"))
            .getElementsByTagName("string")
        val byName = (0 until nodes.length).associate {
            nodes.item(it).attributes.getNamedItem("name").nodeValue to nodes.item(it).textContent.replace("\\'", "'")
        }
        R.string::class.java.fields.mapNotNull { field -> byName[field.name]?.let { field.getInt(null) to it } }.toMap()
    }

    private fun find(query: String): List<Tool> =
        ToolCatalog.find(query, showUntested = false, text = strings::getValue).values.flatten()

    @Test
    fun everyScreenBelongsToOneTool() {
        val screens = Tool.entries.mapNotNull { it.screen }
        assertEquals((Screen.entries - Screen.Dashboard).toSet(), screens.toSet())
        assertEquals(screens.distinct(), screens)
        assertEquals(setOf(Tool.SIDELOAD, Tool.MAGISK_PATCHER), Tool.entries.filter { it.screen == null }.toSet())
    }

    @Test
    fun blankSearchListsEverythingInGroupOrder() {
        val groups = ToolCatalog.find("  ", showUntested = false, text = strings::getValue)
        assertEquals(ToolGroup.entries, groups.keys.toList())
        assertEquals(Tool.entries.toSet(), groups.values.flatten().toSet())
        assertEquals(ToolGroup.BOOT, groups.keys.last())
    }

    @Test
    fun searchMatchesEverydayWords() {
        assertTrue(Tool.PRIVATE_DNS in find("block ads"))
        assertTrue(Tool.UI_ADJUSTMENTS in find("make my phone faster"))
        assertTrue(Tool.BATTERY_DIAGNOSTIC in find("BATT"))
        assertTrue("curly apostrophe", Tool.BLUETOOTH_REPAIR in find("can\u2019t pair"))
        assertTrue("group name", Tool.AUDIO_MODS in find("accessibility"))
        assertEquals(listOf(Tool.MAGISK_PATCHER), find("root pixel"))
        assertEquals(listOf(Tool.SIDELOAD), find("install apk"))
        assertEquals(listOf(Tool.USED_PHONE_CHECK), find("buying a second-hand phone"))
        assertEquals(listOf(Tool.PRIVACY_CHECK), find("hidden spyware"))
        assertEquals(Tool.APP_PERMISSIONS, find("app closes in background").single())
        assertEquals(listOf(Tool.DEFAULT_APPS), find("links open in the wrong app"))
        assertEquals(listOf(Tool.SAVE_APP), find("extract apk"))
        assertEquals(listOf(Tool.STATUS_BAR_ICONS), find("hide the clock"))
        assertEquals(listOf(Tool.CUSTOM_COLORS), find("material you"))
        assertEquals(listOf(Tool.FORCE_ROTATION), find("lock landscape"))
        assertEquals(listOf(Tool.PLAY_REPAIR), find("download pending"))
        assertEquals(listOf(Tool.CLEAR_CACHES), find("storage full"))
        assertEquals(listOf(Tool.WHY_APPS_CLOSE), find("app keeps crashing").filter { it != Tool.PLAY_REPAIR })
        assertEquals(listOf(Tool.DEVELOPER_CHECK), find("mock location"))
        assertEquals(listOf(Tool.INTERNET_BLOCK), find("firewall"))
        assertEquals(emptyList<Tool>(), find("zzzz"))
        assertEquals("only the start of a word counts", emptyList<Tool>(), find("attery"))
    }

    @Test
    fun untestedToolsShowOnlyWhenAskedFor() {
        assertFalse(ToolCatalog.isVisible(ToolState.UNTESTED, showUntested = false))
        assertTrue(ToolCatalog.isVisible(ToolState.UNTESTED, showUntested = true))
        assertTrue(ToolCatalog.isVisible(ToolState.BETA, showUntested = false))
    }

    @Test
    fun unavailableReasons() {
        fun why(tool: Tool, phone: ConnectedPhone) = ToolCatalog.unavailableReason(tool.needs, phone)
        val pixel = ConnectedPhone(supportsFastboot = true, brand = "Google", sdk = 36)
        val galaxy = ConnectedPhone(supportsFastboot = true, brand = "samsung", sdk = 26)

        Tool.entries.forEach { assertNull(it.name, why(it, pixel)) }
        assertEquals(
            TextRes(R.string.reason_brand, listOf("Google", "Samsung")),
            why(Tool.MAGISK_PATCHER, galaxy)
        )
        assertEquals(TextRes(R.string.reason_android, listOf("9")), why(Tool.PRIVATE_DNS, galaxy))
        assertEquals(TextRes(R.string.reason_android, listOf("10")), why(Tool.DEFAULT_APPS, galaxy))
        assertEquals(TextRes(R.string.reason_android, listOf("12")), why(Tool.CUSTOM_COLORS, galaxy))
        assertEquals(TextRes(R.string.reason_android, listOf("11")), why(Tool.WHY_APPS_CLOSE, galaxy))
        assertEquals(TextRes(R.string.reason_android, listOf("13")), why(Tool.INTERNET_BLOCK, galaxy))
        assertNull("not read yet", why(Tool.PRIVATE_DNS, ConnectedPhone()))
        assertNull("not read yet", why(Tool.MAGISK_PATCHER, ConnectedPhone(supportsFastboot = true)))

        val local = pixel.copy(supportsFastboot = false)
        assertEquals(TextRes(R.string.reason_needs_usb), why(Tool.BOOTLOADER, local))
        assertNull(why(Tool.BOOT_MANAGER, local))

        val fastboot = galaxy.copy(inFastboot = true)
        assertEquals(TextRes(R.string.reason_in_fastboot), why(Tool.BOOT_MANAGER, fastboot))
        assertNotNull(why(Tool.PRIVATE_DNS, fastboot))
        assertNull(why(Tool.BOOTLOADER, fastboot))
        assertNull("brand may be another phone's", why(Tool.MAGISK_PATCHER, fastboot))
    }
}
