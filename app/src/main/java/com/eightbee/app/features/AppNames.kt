package com.eightbee.app.features

import com.eightbee.app.BloatInfo
import com.eightbee.app.connection.ConnectionManager

/** Common apps whose name in the database is missing or poor. The same list as the site's (`KNOWN_APP_NAMES` in 80bee-web/src/js/common.js). */
private val KNOWN_NAMES = mapOf(
    "com.google.android.gms" to "Google Play services",
    "com.google.android.gsf" to "Google Services Framework",
    "com.android.vending" to "Google Play Store",
    "com.google.android.googlequicksearchbox" to "Google",
    "com.google.android.apps.chromecast.app" to "Google Home",
    "com.google.android.gm" to "Gmail",
    "com.google.android.youtube" to "YouTube",
    "com.google.android.apps.youtube.music" to "YouTube Music",
    "com.google.android.apps.youtube.creator" to "YouTube Studio",
    "com.google.android.apps.photos" to "Google Photos",
    "com.google.android.apps.maps" to "Google Maps",
    "com.google.android.apps.docs" to "Google Drive",
    "com.google.android.apps.docs.editors.docs" to "Google Docs",
    "com.google.android.apps.docs.editors.sheets" to "Google Sheets",
    "com.google.android.calendar" to "Google Calendar",
    "com.google.android.contacts" to "Contacts",
    "com.google.android.dialer" to "Phone",
    "com.google.android.apps.messaging" to "Messages",
    "com.google.android.apps.googlevoice" to "Google Voice",
    "com.google.android.apps.walletnfcrel" to "Google Wallet",
    "com.google.android.apps.wellbeing" to "Digital Wellbeing",
    "com.google.android.apps.turbo" to "Device Health Services",
    "com.google.android.apps.nexuslauncher" to "Pixel Launcher",
    "com.google.android.GoogleCamera" to "Pixel Camera",
    "com.google.android.inputmethod.latin" to "Gboard",
    "com.google.android.tts" to "Speech Services by Google",
    "com.google.android.keep" to "Google Keep",
    "com.google.android.apps.tachyon" to "Google Meet",
    "com.google.android.apps.fitness" to "Google Fit",
    "com.google.android.apps.translate" to "Google Translate",
    "com.google.android.apps.authenticator2" to "Google Authenticator",
    "com.google.android.apps.subscriptions.red" to "Google One",
    "com.google.android.apps.bard" to "Gemini",
    "com.google.android.apps.magazines" to "Google News",
    "com.google.android.deskclock" to "Clock",
    "com.google.android.calculator" to "Calculator",
    "com.google.android.packageinstaller" to "Package installer",
    "com.google.android.permissioncontroller" to "Permission controller",
    "com.google.android.providers.media.module" to "Media storage",
    "com.google.android.webview" to "Android System WebView",
    "com.android.chrome" to "Chrome",
    "com.chrome.beta" to "Chrome Beta",
    "com.android.systemui" to "System UI",
    "com.android.settings" to "Settings",
    "com.android.phone" to "Phone services",
    "com.android.launcher3" to "Launcher",
    "com.android.webview" to "Android System WebView",
    "com.android.providers.media" to "Media storage",
    "com.android.providers.contacts" to "Contacts storage",
    "com.android.providers.telephony" to "Phone and messaging storage",
    "com.android.bluetooth" to "Bluetooth",
    "com.android.nfc" to "NFC service",
    "com.android.shell" to "Shell",
    "com.sec.android.app.launcher" to "One UI Home",
    "com.sec.android.app.camera" to "Camera",
    "com.sec.android.gallery3d" to "Gallery",
    "com.sec.android.app.voicenote" to "Voice Recorder",
    "com.sec.android.app.myfiles" to "My Files",
    "com.sec.android.app.sbrowser" to "Samsung Internet",
    "com.samsung.android.messaging" to "Samsung Messages",
    "com.samsung.android.dialer" to "Phone",
    "com.samsung.android.incallui" to "Call",
    "com.samsung.android.app.aodservice" to "Always On Display",
    "com.samsung.android.app.routines" to "Modes and Routines",
    "com.samsung.android.app.smartcapture" to "Smart select",
    "com.samsung.android.smartsuggestions" to "Smart suggestions",
    "com.samsung.android.bixby.agent" to "Bixby Voice",
    "com.samsung.android.fmm" to "Find My Mobile",
    "com.samsung.android.lool" to "Device care",
    "com.samsung.android.app.spage" to "Samsung Free",
    "com.samsung.android.oneconnect" to "SmartThings",
    "com.samsung.android.spay" to "Samsung Wallet",
    "com.samsung.android.app.notes" to "Samsung Notes",
    "com.samsung.android.calendar" to "Samsung Calendar",
    "com.samsung.android.email.provider" to "Samsung Email",
    "com.samsung.android.honeyboard" to "Samsung Keyboard",
    "com.samsung.android.forest" to "Digital Wellbeing",
    "com.samsung.android.themecenter" to "Theme center",
    "com.samsung.android.game.gos" to "Game Optimizing Service",
    "com.sec.android.mimage.photoretouching" to "Photo Editor",
    "com.miui.home" to "MIUI Home",
    "com.miui.securitycenter" to "Security",
    "com.miui.gallery" to "Gallery",
    "com.miui.cloudservice" to "Xiaomi Cloud",
    "com.miui.micloudsync" to "Xiaomi Cloud sync",
    "com.miui.msa.global" to "MIUI System Ads",
    "com.miui.analytics" to "MIUI Analytics",
    "com.miui.android.fashiongallery" to "Wallpaper Carousel",
    "com.xiaomi.discover" to "System apps updater",
    "com.xiaomi.account" to "Xiaomi Account",
    "com.mi.android.globallauncher" to "POCO Launcher",
    "net.oneplus.launcher" to "OnePlus Launcher",
    "com.zte.mifavor.launcher" to "Launcher",
    "org.thoughtcrime.securesms" to "Signal",
    "com.whatsapp" to "WhatsApp",
    "com.whatsapp.w4b" to "WhatsApp Business",
    "org.telegram.messenger" to "Telegram",
    "com.facebook.katana" to "Facebook",
    "com.facebook.orca" to "Messenger",
    "com.facebook.lite" to "Facebook Lite",
    "com.facebook.appmanager" to "Facebook App Manager",
    "com.facebook.services" to "Facebook Services",
    "com.facebook.system" to "Facebook App Installer",
    "com.instagram.android" to "Instagram",
    "com.instagram.barcelona" to "Threads",
    "com.zhiliaoapp.musically" to "TikTok",
    "com.ss.android.ugc.trill" to "TikTok",
    "com.snapchat.android" to "Snapchat",
    "com.twitter.android" to "X",
    "com.reddit.frontpage" to "Reddit",
    "com.pinterest" to "Pinterest",
    "com.linkedin.android" to "LinkedIn",
    "com.discord" to "Discord",
    "com.Slack" to "Slack",
    "com.microsoft.teams" to "Microsoft Teams",
    "com.microsoft.office.outlook" to "Outlook",
    "com.microsoft.appmanager" to "Link to Windows",
    "us.zoom.videomeetings" to "Zoom",
    "com.skype.raider" to "Skype",
    "com.viber.voip" to "Viber",
    "jp.naver.line.android" to "LINE",
    "com.tencent.mm" to "WeChat",
    "com.nextdoor" to "Nextdoor",
    "com.spotify.music" to "Spotify",
    "com.pandora.android" to "Pandora",
    "com.netflix.mediaclient" to "Netflix",
    "com.disney.disneyplus" to "Disney+",
    "com.hulu.plus" to "Hulu",
    "com.amazon.avod.thirdpartyclient" to "Prime Video",
    "com.amazon.mShop.android.shopping" to "Amazon Shopping",
    "com.amazon.kindle" to "Kindle",
    "com.audible.application" to "Audible",
    "tv.twitch.android.app" to "Twitch",
    "com.dd.doordash" to "DoorDash",
    "com.ubercab" to "Uber",
    "com.ubercab.eats" to "Uber Eats",
    "me.lyft.android" to "Lyft",
    "com.grubhub.android" to "Grubhub",
    "com.instacart.client" to "Instacart",
    "com.walmart.android" to "Walmart",
    "com.kroger.mobile" to "Kroger",
    "com.target.ui" to "Target",
    "com.ebay.mobile" to "eBay",
    "com.einnovation.temu" to "Temu",
    "com.zzkko" to "SHEIN",
    "com.paypal.android.p2pmobile" to "PayPal",
    "com.venmo" to "Venmo",
    "com.squareup.cash" to "Cash App",
    "com.waze" to "Waze",
    "epic.mychart.android" to "MyChart",
    "org.mozilla.firefox" to "Firefox",
    "org.mozilla.focus" to "Firefox Focus",
    "com.brave.browser" to "Brave",
    "com.microsoft.emmx" to "Microsoft Edge",
    "com.opera.browser" to "Opera",
    "com.duckduckgo.mobile.android" to "DuckDuckGo",
    "com.openai.chatgpt" to "ChatGPT",
    "com.anthropic.claude" to "Claude",
    "ginlemon.flowerfree" to "Smart Launcher",
    "com.teslacoilsw.launcher" to "Nova Launcher",
    "app.grapheneos.networklocation" to "Network location",
    "app.grapheneos.apps" to "Apps"
)

// The database writes some as "[Source]: Google Home (https://play.google.com/store/apps/details?id=...)".
private val NAME_IN_DESCRIPTION = Regex("^\\[[^]\\n]+]:\\s*([^\\n(]{2,40}?)\\s*\\(https://play\\.google\\.com")

/** Labels in the database that are only a word of the package name. */
private val GENERIC_LABELS = ("android app apps google service services client mobile main manager module agent global shopping")
    .split(' ').toSet()

/** Parts of a package name that say nothing about the app: domains, countries, brands and general words. */
private val EMPTY_WORDS = (
    "com net org edu gov mil biz info io me co tv " +
        "cn us uk in jp kr tw ru de fr es it br ca au nl se no fi dk ch at pl hk sg " +
        "android google sec samsung xiaomi huawei oppo vivo oneplus lg motorola sony asus nothing realme meizu zte nubia " +
        "redmagic lenovo htc tcl nokia sharp kyocera alcatel honor " +
        "app apps internal service services provider providers client clientapp engine tool tools helper utility utilities " +
        "platform framework support addon addons extension extensions plugin plugins package packages"
    ).split(' ').toSet()
private val WORD_BREAK = Regex("[_-]+|(?<=[a-z])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])")

/** A readable name for an app: the one Android shows, if [conn] can ask for it, or else a [guessedAppName]. */
internal fun appName(conn: ConnectionManager, packageName: String, info: BloatInfo?): String =
    // Android gives the package name for an app without a label.
    conn.appLabel(packageName)?.trim()?.takeIf { it.isNotEmpty() && it != packageName } ?: guessedAppName(packageName, info)

/**
 * A name for an app whose package name is all we have: a known name, the one in the database's [info], or else one
 * made from the package name. Matches the site's (`getAppLabel` in 80bee-web/src/js/common.js).
 */
internal fun guessedAppName(packageName: String, info: BloatInfo?): String {
    KNOWN_NAMES[packageName]?.let { return it }
    info?.let { NAME_IN_DESCRIPTION.find(it.description) }?.let { return it.groupValues[1] }
    info?.label?.trim()?.takeIf { it.isNotEmpty() && it != packageName && it.lowercase() !in GENERIC_LABELS }?.let { return it }

    val parts = packageName.split('.')
    val telling = parts.filter { it.lowercase() !in EMPTY_WORDS }
    // Short ones are usually a company's prefix, as in com.dd.doordash.
    val words = telling.filter { it.length > 2 }.ifEmpty { telling }.ifEmpty { parts.drop(1) }.ifEmpty { parts }
    return words.flatMap { it.split(WORD_BREAK) }.filter { it.isNotEmpty() }
        .joinToString(" ") { it.lowercase().replaceFirstChar(Char::uppercase) }
}
