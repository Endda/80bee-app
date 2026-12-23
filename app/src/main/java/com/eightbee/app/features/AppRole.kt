package com.eightbee.app.features

import androidx.annotation.StringRes
import com.eightbee.app.PackageDatabase
import com.eightbee.app.R
import com.eightbee.app.connection.ConnectionManager

// 131072 is MATCH_ALL. Without it, Android 16 leaves out every browser but the default one.
private fun find(what: String, intent: String) =
    "cmd package query-$what --brief --components --query-flags 131072 --user 0 $intent"

/**
 * What Android has one default app for. Android 10 and newer call these "roles", by the names used here.
 * The names and rules match the site's (80bee-web/src/js/features/default-apps.js). [label] names one in the undo list.
 */
enum class DefaultRole(
    val label: String,
    @param:StringRes val titleRes: Int,
    @param:StringRes val descriptionRes: Int,
    /** Each lists some of the apps that can have this role. */
    val findCommands: List<String>,
    /** Asked before an app gets this role, with the app's name. */
    @param:StringRes val questionRes: Int? = null,
    /** What the app can see or do once it has this role. */
    @param:StringRes val riskRes: Int? = null,
    /** Android has no app of its own to go back to. */
    val canBeNone: Boolean = false
) {
    HOME(
        "Home screen", R.string.default_apps_home_title, R.string.default_apps_home_desc,
        listOf(find("activities", "-a android.intent.action.MAIN -c android.intent.category.HOME"))
    ),
    BROWSER(
        "Browser", R.string.default_apps_browser_title, R.string.default_apps_browser_desc,
        listOf(find("activities", "-a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d https://example.com"))
    ),
    SMS(
        "Text messages", R.string.default_apps_sms_title, R.string.default_apps_sms_desc,
        listOf(find("receivers", "-a android.provider.Telephony.SMS_DELIVER")),
        R.string.default_apps_sms_question_format, R.string.default_apps_sms_risk
    ),
    DIALER(
        "Phone", R.string.default_apps_dialer_title, R.string.default_apps_dialer_desc,
        listOf(find("activities", "-a android.intent.action.DIAL")),
        R.string.default_apps_dialer_question_format, R.string.default_apps_dialer_risk
    ),
    ASSISTANT(
        "Digital assistant", R.string.default_apps_assistant_title, R.string.default_apps_assistant_desc,
        listOf(
            find("activities", "-a android.intent.action.ASSIST"),
            find("services", "-a android.service.voice.VoiceInteractionService")
        ),
        R.string.default_apps_assistant_question_format, R.string.default_apps_assistant_risk
    ),
    CALL_SCREENING(
        "Caller ID and spam", R.string.default_apps_caller_title, R.string.default_apps_caller_desc,
        listOf(find("services", "-a android.telecom.CallScreeningService")),
        R.string.default_apps_caller_question_format, R.string.default_apps_caller_risk, canBeNone = true
    )
}

/** The main user's default app for [role]. With null, Android goes back to its own app if it has one. */
data class AppRole(val role: DefaultRole) : PhoneSetting("$PREFIX/${role.name}") {
    override val readCommand = READ_ALL

    override fun accepts(value: String?): Boolean = value == null || PackageDatabase.isValidPackageName(value)

    override suspend fun read(conn: ConnectionManager): String? {
        val holders = readAll(conn)
        if (role !in holders) throw TweakException(TweakError.UNSUPPORTED)
        return holders[role]
    }

    override fun writeCommand(value: String?): String =
        if (value == null) "cmd role clear-role-holders --user 0 $ROLE_PREFIX${role.name}"
        else "cmd role add-role-holder --user 0 $ROLE_PREFIX${role.name} $value"

    override fun appNeededFor(old: String?): String? = old

    companion object {
        private const val PREFIX = "app_role"
        private const val ROLE_PREFIX = "android.app.role."
        private const val READ_ALL = "dumpsys role | grep -E '^ *(user_id|name|holders)='"
        private val USER = Regex("^ *user_id=", RegexOption.MULTILINE)
        private val ROLE = Regex("^ *name=android\\.app\\.role\\.(\\w+)(?:\\n *holders=(\\S+))?$", RegexOption.MULTILINE)

        /** The roles this phone has, each with its app or null. Empty before Android 10. */
        suspend fun readAll(conn: ConnectionManager): Map<DefaultRole, String?> {
            val mainUser = conn.runForTweak(READ_ALL).output.split(USER).find { it.startsWith("0\n") }.orEmpty()
            val holders = ROLE.findAll(mainUser).associate { it.groupValues[1] to it.groupValues[2].ifEmpty { null } }
            return DefaultRole.entries.filter { it.name in holders }.associateWith { holders[it.name] }
        }

        fun fromId(id: String): AppRole? = DefaultRole.entries.find { id == "$PREFIX/${it.name}" }?.let(::AppRole)
    }
}
