package com.eightbee.app.features

import androidx.annotation.StringRes
import com.eightbee.app.BuildConfig
import com.eightbee.app.ConnectedPhone
import com.eightbee.app.R
import com.eightbee.app.TextRes
import com.eightbee.app.ToolCatalog
import com.eightbee.app.ToolState
import com.eightbee.app.connection.ConnectionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException

/** How a check went, worst first, which is also the order of the counts in the status line. */
enum class CheckResult(@param:StringRes val labelRes: Int, val count: (Int) -> String) {
    BAD(R.string.check_result_bad, { "$it ${if (it == 1) "problem" else "problems"}" }),
    WARN(R.string.check_result_warn, { "$it to look into" }),

    /** The check failed or can't tell. It never counts as [GOOD]. */
    UNKNOWN(R.string.check_result_unknown, { "$it couldn't be checked" }),
    GOOD(R.string.check_result_good, { "$it with nothing found" })
}

/** Asked before a [CheckAction] that changes something. */
data class CheckQuestion(val title: TextRes, val message: TextRes, @param:StringRes val confirmRes: Int = R.string.check_turn_off)

/** A button on a check's card. [run] returns how it went, then the check runs again. */
class CheckAction(
    val label: TextRes,
    val question: CheckQuestion? = null,
    val run: suspend (ConnectionManager, TweakEngine) -> String
)

data class CheckFinding(
    val result: CheckResult,
    val summary: TextRes,
    val details: List<TextRes> = emptyList(),
    val actions: List<CheckAction> = emptyList()
) {
    constructor(
        result: CheckResult,
        @StringRes summaryRes: Int,
        details: List<TextRes> = emptyList(),
        actions: List<CheckAction> = emptyList()
    ) : this(result, TextRes(summaryRes), details, actions)
}

/** The phone's answer to a check made no sense. [reasonRes] is shown on the check's card. */
class UnusableAnswerException(@param:StringRes val reasonRes: Int) : IOException()

internal suspend fun ConnectionManager.read(command: String) = runShellExact(command).output.trim()

internal fun named(@StringRes format: Int, name: Any) = TextRes(format, listOf(name))

/** The names of the listed [apps] that are installed. Also asks for `android`, which every phone has, to tell "none" from "no answer". */
internal suspend fun installedNames(conn: ConnectionManager, apps: Map<String, String>): List<String> {
    val packages = (listOf("android") + apps.keys).joinToString("|")
    val found = parsePmListPackages(conn.read("pm list packages --user 0 | grep -E '^package:($packages)$'"))
    if ("android" !in found) throw UnusableAnswerException(R.string.check_no_app_list)
    return found.mapNotNull(apps::get).distinct()
}

/** One check. [run] only reads, and can throw [UnusableAnswerException] when it can't tell. */
class PhoneCheck(
    @param:StringRes val titleRes: Int,
    /** It's left out on older versions. */
    val minSdk: Int = 0,
    val state: ToolState = ToolState.BETA,
    val run: suspend (ConnectionManager, ConnectedPhone) -> CheckFinding
)

/** Compared by identity, so results of an older run can't replace newer ones. */
class PhoneCheckState(
    /** What it's doing, or how the last run went. */
    val status: String = "",
    val findings: List<Pair<PhoneCheck, CheckFinding>> = emptyList()
)

/** Runs a page's [checks] on the connected phone, one after another, and the buttons on their results. */
class PhoneCheckController(
    private val connectionProvider: () -> ConnectionManager?,
    private val runner: CommandRunner,
    private val engine: TweakEngine,
    private val checks: List<PhoneCheck>,
    private val showUntested: Boolean = BuildConfig.DEBUG
) {
    private val _state = MutableStateFlow(PhoneCheckState())
    val state: StateFlow<PhoneCheckState> = _state.asStateFlow()

    /** Drops the results, which may be another phone's. */
    fun onConnectionChanged() {
        _state.value = PhoneCheckState()
    }

    fun start() {
        if (connectionProvider()?.isShellReady != true) return
        val started = PhoneCheckState(CHECKING)
        _state.value = started
        runner.run(CHECKING) { conn ->
            try {
                val findings = runChecks(conn)
                val status = "Done: ${summarize(findings.map { it.second.result })}."
                if (!_state.compareAndSet(started, PhoneCheckState(status, findings))) throw IOException(DISCONNECTED)
                status
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.compareAndSet(started, PhoneCheckState(e.message.orEmpty()))
                throw e
            }
        }
    }

    /** Runs an [action] of [check]'s result, then the check again. The other results stay. */
    fun perform(check: PhoneCheck, action: CheckAction) {
        if (connectionProvider()?.isShellReady != true) return
        val shown = _state.value
        runner.run(WORKING) { conn ->
            // The results, and so the action, may be another phone's by now.
            if (_state.value !== shown) throw IOException(DISCONNECTED)
            try {
                val outcome = action.run(conn, engine)
                val finding = runCheck(check, conn, readPhone(conn))
                val findings = shown.findings.map { if (it.first === check) check to finding else it }
                _state.compareAndSet(shown, PhoneCheckState(outcome, findings))
                outcome
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.compareAndSet(shown, PhoneCheckState(e.message.orEmpty(), shown.findings))
                throw e
            }
        }
    }

    private suspend fun readPhone(conn: ConnectionManager): ConnectedPhone {
        val values = conn.queryKeyValues(PHONE_QUERIES)
        val phone = ConnectedPhone(brand = values["brand"].orEmpty(), sdk = values["sdk"]?.toIntOrNull() ?: 0)
        if (phone.sdk == 0) throw IOException("Couldn't read the phone's Android version. Try again.")
        return phone
    }

    private suspend fun runChecks(conn: ConnectionManager): List<Pair<PhoneCheck, CheckFinding>> {
        val phone = readPhone(conn)
        return checks
            .filter { phone.sdk >= it.minSdk && ToolCatalog.isVisible(it.state, showUntested) }
            .map { it to runCheck(it, conn, phone) }
    }

    private suspend fun runCheck(check: PhoneCheck, conn: ConnectionManager, phone: ConnectedPhone): CheckFinding =
        try {
            check.run(conn, phone)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!conn.isShellReady) throw IOException(DISCONNECTED)
            val reason = if (e is UnusableAnswerException) TextRes(e.reasonRes) else e.message.orEmpty()
            CheckFinding(CheckResult.UNKNOWN, TextRes(R.string.check_no_answer_format, listOf(reason)))
        }

    private fun summarize(results: List<CheckResult>): String =
        results.groupingBy { it }.eachCount().toSortedMap().map { (result, n) -> result.count(n) }.joinToString()

    private companion object {
        const val CHECKING = "Checking..."
        const val WORKING = "Working..."
        const val DISCONNECTED = "The phone was disconnected before the check finished."
        val PHONE_QUERIES = mapOf("brand" to "getprop ro.product.manufacturer", "sdk" to "getprop ro.build.version.sdk")
    }
}
