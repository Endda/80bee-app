package com.eightbee.app.features

import com.eightbee.app.Tool
import com.eightbee.app.connection.ConnectionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One change to make. A null [value] means "not set": the key is deleted, or the density is reset. */
data class SettingChange(val setting: PhoneSetting, val value: String?)

/**
 * Changes that belong together. [label] says what they do in plain words, for the undo list.
 * [askToKeep] is for changes that could make the screen unreadable: they go back unless the user keeps them.
 * [checkAgain] is for parts that Android may change by itself while the others are written: those are written again.
 */
data class TweakStep(
    val tool: Tool,
    val label: String,
    val changes: List<SettingChange>,
    val askToKeep: Boolean = false,
    val checkAgain: Boolean = false
)

data class UndoResult(val undone: Int, val failed: List<Pair<SavedTweak, TweakException>>)

/** Asks whether to make a change that can't be undone, because the old value can't be read or saved. */
class NoUndoQuestion(val label: String, val canRead: Boolean) {
    private val reply = CompletableDeferred<Boolean>()

    fun answer(changeAnyway: Boolean) {
        reply.complete(changeAnyway)
    }

    suspend fun await(): Boolean = reply.await()
}

/** Asks whether to keep a change that's already in place. No answer in time means no. */
class KeepQuestion {
    private val reply = CompletableDeferred<Boolean>()
    private val _secondsLeft = MutableStateFlow(SECONDS)
    val secondsLeft: StateFlow<Int> = _secondsLeft.asStateFlow()

    fun answer(keep: Boolean) {
        reply.complete(keep)
    }

    suspend fun await(): Boolean {
        while (_secondsLeft.value > 0) {
            withTimeoutOrNull(1000) { reply.await() }?.let { return it }
            _secondsLeft.value--
        }
        return false
    }

    companion object {
        const val SECONDS = 15
    }
}

/**
 * Changes phone settings so they can be put back, by the same rules as the site (80bee-web/src/js/tweak-engine.js).
 *
 * Before each change it reads the current value and saves it in [store], then writes the new value and reads it back
 * to confirm the phone took it. Saved values are kept per phone, under a hash of its serial number.
 *
 * Failures are thrown as [TweakException]. Except for [list], call it from a [CommandRunner] job, so only one change
 * runs at a time.
 */
class TweakEngine(
    private val store: TweakStore,
    /** False where nobody can answer a question. Changes that can't be undone aren't made there. */
    private val canAsk: Boolean = true,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val _question = MutableStateFlow<NoUndoQuestion?>(null)

    /** The question the user has to answer before the current change goes on. */
    val question: StateFlow<NoUndoQuestion?> = _question.asStateFlow()

    private val _keepQuestion = MutableStateFlow<KeepQuestion?>(null)

    /** Set while a change is in place that goes back unless the user keeps it. */
    val keepQuestion: StateFlow<KeepQuestion?> = _keepQuestion.asStateFlow()

    /** Answers any open question with no, for when the phone is gone. */
    fun dismissQuestions() {
        _question.value?.answer(changeAnyway = false)
        _keepQuestion.value?.answer(keep = false)
    }

    /**
     * Makes all the changes of [step], or none: if one fails, the earlier ones are put back.
     * Returns false if the user chose not to make a change that can't be undone, or not to keep it.
     */
    suspend fun apply(conn: ConnectionManager, step: TweakStep): Boolean {
        if (step.changes.any { !it.setting.accepts(it.value) }) throw TweakException(TweakError.INVALID)
        val phone = connectedPhone(conn)
        val changes = step.changes.map { it.copy(value = it.setting.normalize(it.value, conn)) }
        val before = changes.map { it.setting }.associateWith { readIfPossible(conn, it) }
        if (changes.all { before[it.setting] == SettingValue(it.value) }) {
            phone.confirm(before.keys) // the user has now asked for these values again
            return true
        }
        if (before.containsValue(null) && !ask(step.label, canRead = false)) return false

        val saved = phone.load()
        val items = itemsFor(step, changes, before, saved)
        val touched = items.map { it.entry.setting }.toSet()
        val stored = phone.save(saved.filter { it.setting !in touched } + items.map { it.entry })
        if (!stored) {
            phone.save(saved) // the failed save may still be in memory
            if (!ask(step.label, canRead = true)) return false
        }

        val started = mutableListOf<Item>()

        /** Puts everything back. Returns a sentence to add to an error, or "" if it worked. */
        suspend fun cancel(): String {
            for (item in items - started.toSet()) phone.replace(item.entry.setting, item.earlier)
            return describeLeft(rollBack(conn, phone, started), stored)
        }

        try {
            for (item in items.filter { it.entry.pending }) {
                started += item
                val value = write(conn, item.entry.setting, item.entry.value, item.before)
                if (stored) phone.replace(item.entry.setting, item.entry.copy(value = value, pending = false))
            }
            if (step.checkAgain) {
                for ((setting, value) in changes) {
                    val now = readIfPossible(conn, setting)
                    if (now != null && now != SettingValue(value)) write(conn, setting, value, now)
                }
            }
        } catch (e: TweakException) {
            throw TweakException(e.error, e.message + cancel())
        }
        if (step.askToKeep) {
            val kept = try {
                askToKeep()
            } catch (e: CancellationException) {
                // The app is closing, perhaps because the screen can't be read.
                withContext(NonCancellable) { cancel() }
                throw e
            }
            if (!kept) {
                val problem = cancel()
                if (problem.isNotEmpty()) throw TweakException(TweakError.REFUSED, "80bee couldn't put this back.$problem")
                return false
            }
        }
        // Back to how it was, so nothing to undo. Only now: a failed step still needs these old values.
        if (stored) {
            phone.confirm(touched)
            phone.save(phone.load().filter { it.setting !in touched || it.old != SettingValue(it.value) })
        }
        return true
    }

    /**
     * Finishes what [apply] couldn't because 80bee closed, or lost the phone, before the user chose to keep a change:
     * puts it back. A setting that something else has changed since is left alone. Returns the labels of what went back.
     */
    suspend fun putBackUnconfirmed(conn: ConnectionManager): List<String> {
        val phone = connectedPhone(conn)
        val items = phone.load().mapNotNull { tweak ->
            val (before, earlier) = tweak.unconfirmed ?: return@mapNotNull null
            val now = readIfPossible(conn, tweak.setting)
            if (now != null && now != before && now != SettingValue(tweak.value)) {
                phone.confirm(setOf(tweak.setting))
                return@mapNotNull null
            }
            Item(before, earlier, tweak)
        }
        val labels = items.map { it.entry.label }.distinct()
        val problem = describeLeft(rollBack(conn, phone, items), stored = true)
        if (problem.isNotEmpty()) {
            throw TweakException(TweakError.REFUSED, "80bee couldn't put back ${labels.joinToString { "\"$it\"" }}.$problem")
        }
        return labels
    }

    /**
     * Puts the old values of [settings] back, newest first. A failed one stays in the list, along with what's left of
     * its step: half a step can be worse than none. Other steps carry on. Changes that need an app that has been
     * removed are forgotten: there's nothing to go back to.
     */
    suspend fun undo(conn: ConnectionManager, settings: Set<PhoneSetting>): UndoResult {
        val phone = connectedPhone(conn)
        val tweaks = phone.load().filter { it.setting in settings }.reversed()
        val failed = mutableListOf<Pair<SavedTweak, TweakException>>()
        val stopped = mutableMapOf<Long, TweakException>() // a step's time to why part of it couldn't be put back
        for (tweak in tweaks) {
            try {
                val old = tweak.old ?: throw TweakException(TweakError.NO_OLD_VALUE)
                stopped[tweak.time]?.let { throw it }
                restore(conn, tweak.setting, old, readIfPossible(conn, tweak.setting))
                phone.replace(tweak.setting, null)
            } catch (e: TweakException) {
                if (tweak.setting.appNeededFor(tweak.old?.text)?.let { isAppGone(conn, it) } == true) {
                    phone.replace(tweak.setting, null)
                    continue
                }
                failed += tweak to e
                if (e.error != TweakError.NO_OLD_VALUE) stopped[tweak.time] = e
            }
        }
        return UndoResult(tweaks.size - failed.size, failed)
    }

    /**
     * For a Restore button: puts the old values back if 80bee saved any, and otherwise makes the changes of [defaults].
     * A setting that already had its new value before 80bee's change isn't saved, so it's left alone.
     */
    suspend fun restore(conn: ConnectionManager, defaults: TweakStep): Boolean {
        val settings = defaults.changes.map { it.setting }.toSet()
        val (saved, unknown) = list(conn).filter { it.setting in settings }.partition { it.old != null }
        if (saved.isEmpty()) return apply(conn, defaults)
        undo(conn, saved.map { it.setting }.toSet()).failed.firstOrNull()?.let { (_, error) -> throw error }
        // 80bee changed these too, but couldn't read their old values.
        val unknownSettings = unknown.map { it.setting }
        return unknown.isEmpty() || apply(conn, defaults.copy(changes = defaults.changes.filter { it.setting in unknownSettings }))
    }

    /** The connected phone's changes, oldest first. */
    suspend fun list(conn: ConnectionManager): List<SavedTweak> = connectedPhone(conn).load()

    private class Item(val before: SettingValue?, val earlier: SavedTweak?, val entry: SavedTweak)

    /**
     * What to write and save for [step]. [changes] are its changes with normalized values, [before] the values the phone
     * has now, and [saved] the changes saved so far.
     */
    private fun itemsFor(
        step: TweakStep,
        changes: List<SettingChange>,
        before: Map<PhoneSetting, SettingValue?>,
        saved: List<SavedTweak>
    ): List<Item> {
        // Steps are told apart by their time, so it always goes up.
        val time = maxOf(now(), (saved.maxOfOrNull { it.time } ?: 0) + 1)
        // A part that already has its value joins this step if it was saved before, so the whole step is undone together.
        return changes.mapNotNull { change ->
            val earlier = saved.find { it.setting == change.setting }
            val old = before[change.setting]
            val isNeeded = old != SettingValue(change.value)
            if (earlier == null && !isNeeded) return@mapNotNull null
            // Keep the value from before 80bee's first change, unless something else has changed the setting since.
            val stillOurs = earlier != null && (earlier.pending || old == null || old == SettingValue(earlier.value))
            Item(
                before = old,
                earlier = earlier,
                entry = SavedTweak(
                    setting = change.setting,
                    old = if (stillOurs) earlier.old else old,
                    value = change.value,
                    pending = isNeeded,
                    tool = step.tool,
                    label = step.label,
                    time = time,
                    // If the last change was never confirmed either, go back to before that one.
                    unconfirmed = if (step.askToKeep) {
                        (if (stillOurs) earlier.unconfirmed else null) ?: old?.let { Unconfirmed(it, earlier) }
                    } else {
                        null
                    }
                )
            )
        }
    }

    /** Saved changes under one phone's [key], which is null if the phone doesn't say its serial number. */
    private inner class PhoneList(private val key: String?) {
        fun load(): List<SavedTweak> = key?.let(store::load).orEmpty()

        fun save(tweaks: List<SavedTweak>): Boolean = key != null && store.save(key, tweaks)

        /** Swaps the saved change of [setting] for [tweak], or removes it. The order stays the same. */
        fun replace(setting: PhoneSetting, tweak: SavedTweak?) {
            save(load().mapNotNull { if (it.setting == setting) tweak else it })
        }

        /** The changes of [settings] stay, so [putBackUnconfirmed] leaves them alone. */
        fun confirm(settings: Set<PhoneSetting>) {
            val saved = load()
            val confirmed = saved.map { if (it.setting in settings) it.copy(unconfirmed = null) else it }
            if (confirmed != saved) save(confirmed)
        }
    }

    private suspend fun connectedPhone(conn: ConnectionManager): PhoneList {
        val serial = conn.runForTweak("getprop ro.serialno").output
        return PhoneList(serial.ifBlank { null }?.let { sha256Hex(it.toByteArray()) })
    }

    private suspend fun isAppGone(conn: ConnectionManager, app: String): Boolean =
        try {
            conn.runForTweak("pm path $app").run { exitCode == 1 && output.isEmpty() }
        } catch (_: TweakException) {
            false // disconnected
        }

    private suspend fun ask(label: String, canRead: Boolean): Boolean {
        if (!canAsk) return false
        val question = NoUndoQuestion(label, canRead)
        _question.value = question
        try {
            return question.await()
        } finally {
            _question.value = null
        }
    }

    private suspend fun askToKeep(): Boolean {
        val question = KeepQuestion()
        _keepQuestion.value = question
        try {
            return question.await()
        } finally {
            _keepQuestion.value = null
        }
    }

    /** The current value, or null if the phone won't say. */
    private suspend fun readIfPossible(conn: ConnectionManager, setting: PhoneSetting): SettingValue? =
        try {
            SettingValue(setting.read(conn))
        } catch (e: TweakException) {
            if (e.error == TweakError.DISCONNECTED || e.error == TweakError.UNSUPPORTED) throw e
            null
        }

    /** Writes a value and reads it back. Returns the value the phone now has, which can differ from the one asked for. */
    private suspend fun write(conn: ConnectionManager, setting: PhoneSetting, value: String?, before: SettingValue?): String? {
        val result = conn.runForTweak(setting.writeCommand(value))
        var after = readIfPossible(conn, setting)
        var reads = 1
        while (setting.isSlow && after == before && !result.hasFailed && reads++ < SLOW_READS) {
            delay(SLOW_READ_MS)
            after = readIfPossible(conn, setting)
        }
        if (if (after == null) result.hasFailed else after == before) throw result.explain()
        return if (after == null) value else after.text
    }

    /** Puts an old value back, unless it's already there. */
    private suspend fun restore(conn: ConnectionManager, setting: PhoneSetting, old: SettingValue, now: SettingValue?) {
        if (now == old) return
        val value = write(conn, setting, old.text, now)
        // After a delete, the phone may fill in its own default, which is as good as "not set".
        if (value != old.text && old.text != null) throw TweakException(TweakError.REFUSED)
    }

    /** Puts back what [apply] changed. Returns the items that may still be in place. */
    private suspend fun rollBack(conn: ConnectionManager, phone: PhoneList, items: List<Item>): List<Item> =
        items.reversed().filter { item ->
            val setting = item.entry.setting
            try {
                val before = item.before ?: throw TweakException(TweakError.NO_OLD_VALUE)
                restore(conn, setting, before, SettingValue(setting.read(conn)))
                phone.replace(setting, item.earlier)
                false
            } catch (_: TweakException) {
                true // its saved entry stays, so it can still be undone later
            }
        }

    /** Returns a sentence to add to an error about what [rollBack] left in place, or "" if that's nothing. */
    private fun describeLeft(left: List<Item>, stored: Boolean): String {
        if (left.isEmpty()) return ""
        val canUndo = stored && left.any { it.entry.old != null }
        return " Part of the change may still be in place." + if (canUndo) " If so, you can undo it in the Activity tab." else ""
    }

    companion object {
        /** What tools say when [apply] or [restore] returns false. */
        const val NOT_CHANGED = "Nothing was changed."
        private const val SLOW_READS = 10
        private const val SLOW_READ_MS = 500L
    }
}
