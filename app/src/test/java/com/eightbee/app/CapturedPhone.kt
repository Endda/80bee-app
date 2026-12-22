package com.eightbee.app

import com.eightbee.app.features.CheckFinding
import com.eightbee.app.features.CommandRunner
import com.eightbee.app.features.PhoneCheck
import com.eightbee.app.features.PhoneCheckController
import com.eightbee.app.features.PhoneCheckState
import com.eightbee.app.features.TweakEngine
import org.junit.Assert.assertEquals

private const val READ_BOOT_PROPS = "for p in ro.boot.verifiedbootstate ro.boot.flash.locked ro.boot.vbmeta.device_state " +
    "ro.boot.warranty_bit ro.build.tags ro.build.type; do echo \"\$p=\$(getprop \$p)\"; done"

/**
 * A phone that answers like the one in test/resources/checks/[name].txt.
 * Commands that start with a key of [replies] get that reply instead.
 */
internal fun capturedPhone(name: String, vararg replies: Pair<String, String>) = FakePhone().also { phone ->
    val capture = Capture("checks/$name")
    // The site reads these several at a time
    val identity = capture.reply("getprop ro.product.manufacturer; getprop ro.build.version.sdk").output.lines()
    val bootProps by lazy {
        capture.reply(READ_BOOT_PROPS).output.lines().associate { it.substringBefore('=') to it.substringAfter('=') }
    }
    phone.intercept = { command ->
        val reply = replies.firstOrNull { (start) -> command.startsWith(start) }?.second
        when {
            reply != null -> Reply(reply)
            command.startsWith("echo ") -> null // queryKeyValues, which asks for each value again
            command == "getprop ro.product.manufacturer" -> Reply(identity[0])
            command == "getprop ro.build.version.sdk" -> Reply(identity[1])
            command.startsWith("getprop ") -> Reply(bootProps.getValue(command.removePrefix("getprop ")))
            else -> capture.reply(command)
        }
    }
}

internal fun FakePhone.checkController(
    checks: List<PhoneCheck>,
    runner: CommandRunner,
    engine: TweakEngine = TweakEngine(FakeTweakStore())
) = PhoneCheckController({ connection }, runner, engine, checks, showUntested = false)

internal fun FakePhone.runChecks(checks: List<PhoneCheck>): PhoneCheckState {
    lateinit var state: PhoneCheckState
    val output = runJobs { _, runner -> state = checkController(checks, runner).also { it.start() }.state.value }
    if (state.findings.isNotEmpty()) assertEquals(state.status, output)
    return state
}

internal fun PhoneCheckState.results() = findings.map { it.second.result }

internal fun PhoneCheckState.finding(titleRes: Int): CheckFinding = findings.single { it.first.titleRes == titleRes }.second

internal fun line(res: Int, vararg args: Any) = TextRes(res, args.toList())
