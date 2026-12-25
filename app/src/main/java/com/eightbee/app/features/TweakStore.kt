package com.eightbee.app.features

import android.content.Context
import com.eightbee.app.Tool
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** What a setting held, where null [text] means it wasn't set. A null [SettingValue] means nobody knows. */
data class SettingValue(val text: String?)

/**
 * A change 80bee made, with the value to go back to.
 * Changes with the same [time] were made in one step and belong together: undo them in one call.
 */
data class SavedTweak(
    val setting: PhoneSetting,
    /** Null if it couldn't be read, so this change can't be undone. */
    val old: SettingValue?,
    val value: String?,
    /** The change was interrupted, so it may or may not be in place. */
    val pending: Boolean,
    val tool: Tool?,
    val label: String,
    val time: Long,
    /** Set until the user keeps a change that goes back otherwise. */
    val unconfirmed: Unconfirmed? = null
)

/** What to go back to if the user never keeps a change: the value [before] it, and the undo entry there was, if any. */
data class Unconfirmed(val before: SettingValue, val earlier: SavedTweak?)

/** Each phone's changes that can be undone, oldest first. */
interface TweakStore {
    fun load(phoneKey: String): List<SavedTweak>

    /** Returns false if they couldn't be saved. [load] may still return them until the app restarts. */
    fun save(phoneKey: String, tweaks: List<SavedTweak>): Boolean
}

class PrefsTweakStore(context: Context, name: String = "tweak_undo") : TweakStore {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    override fun load(phoneKey: String): List<SavedTweak> {
        val saved = readable { JSONArray(prefs.getString(phoneKey, null) ?: "[]") } ?: return emptyList()
        // One by one, so a damaged entry doesn't take the other old values with it.
        return (0 until saved.length()).mapNotNull { readable { decode(saved.getJSONObject(it)) } }
    }

    private fun <T> readable(read: () -> T): T? = try {
        read()
    } catch (_: JSONException) {
        null
    }

    // commit() rather than apply(): the old value has to be on disk before the phone is changed.
    override fun save(phoneKey: String, tweaks: List<SavedTweak>): Boolean {
        val editor = prefs.edit()
        if (tweaks.isEmpty()) editor.remove(phoneKey) else editor.putString(phoneKey, JSONArray(tweaks.map(::encode)).toString())
        return editor.commit()
    }

    private fun encode(tweak: SavedTweak): JSONObject = JSONObject().apply {
        put(ID, tweak.setting.id)
        tweak.old?.let { put(OLD, it.text ?: JSONObject.NULL) }
        put(VALUE, tweak.value ?: JSONObject.NULL)
        put(PENDING, tweak.pending)
        put(TOOL, tweak.tool?.name)
        put(LABEL, tweak.label)
        put(TIME, tweak.time)
        tweak.unconfirmed?.let {
            put(UNCONFIRMED, true)
            put(BEFORE, it.before.text ?: JSONObject.NULL)
            put(EARLIER, it.earlier?.let(::encode))
        }
    }

    /** Returns null for a setting or value that isn't safe to put in a shell command. */
    private fun decode(json: JSONObject): SavedTweak? {
        val setting = PhoneSetting.fromId(json.getString(ID)) ?: return null
        val old = if (json.has(OLD)) SettingValue(json.textOrNull(OLD)) else null
        val value = json.textOrNull(VALUE)
        if (old != null && !setting.accepts(old.text)) return null
        val unconfirmed = if (json.optBoolean(UNCONFIRMED)) {
            Unconfirmed(SettingValue(json.textOrNull(BEFORE)), json.optJSONObject(EARLIER)?.let(::decode))
        } else {
            null
        }
        if (unconfirmed != null && !setting.accepts(unconfirmed.before.text)) return null
        return SavedTweak(
            setting = setting,
            old = old,
            value = value,
            pending = json.getBoolean(PENDING),
            tool = Tool.entries.find { it.name == json.optString(TOOL) },
            label = json.getString(LABEL),
            time = json.getLong(TIME),
            unconfirmed = unconfirmed
        )
    }

    private fun JSONObject.textOrNull(name: String): String? = if (isNull(name)) null else getString(name)

    private companion object {
        const val ID = "id"
        const val OLD = "old"
        const val VALUE = "value"
        const val PENDING = "pending"
        const val TOOL = "tool"
        const val LABEL = "label"
        const val TIME = "time"
        const val UNCONFIRMED = "unconfirmed"
        const val BEFORE = "before"
        const val EARLIER = "earlier"
    }
}
