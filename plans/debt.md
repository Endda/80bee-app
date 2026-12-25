# Debt
Verify: `./gradlew testDebugUnitTest lintDebug --quiet --parallel --configuration-cache`; for `80bee-web` items, in that repo: `npm run build && for f in scripts/test-*.js; do node $f || break; done`

## Open
- [ ] 1. libadb/.../AdbConnection.java:~544 - every IOException after STLS maps to "pairing required", including timeouts and Wi-Fi drops -> once Phase 2 shows the error, narrow it to TLS alerts, EOF and connection reset (check what adbd actually sends on device). · size S · from wireless-adb 2026-12-14
- [ ] 2. app/.../features/WirelessController.kt:62 - `pairWithQr` uses `service.hosts.first()`. On an API 30-33 host the legacy resolver gives one address, maybe IPv6 link-local with `%wlan0`, so pairing or the connect-port match may fail and the user lands in the port dialog -> check on an API 30-33 host. If it fails, strip the scope id or look up an IPv4 address. · size S · from wireless-adb 2026-12-14
- [ ] 21. 80bee-web/src/js - icon spans built in JS (about 60, e.g. ha-installer.js:325, pixel-magisk-tool.js:97) are still read aloud -> add `aria-hidden="true"` · size M · from feature-expansion 2026-12-25
- [ ] 45. 80bee-web/src/js/features/save-app.js:15 - reads `pm path` output much like apk-verifier.js:282 -> `PackageTools.apkPaths(app)` if a third caller appears (phases 35 and 36) · size S · from feature-expansion 2026-12-25
- [ ] 47. app features/AppNames.kt `appName` - guessed names are poor for less common apps -> in Local mode ask Android for the real names (needs a launcher `<queries>` entry in the manifest) · size M · from feature-expansion 2026-12-25
- [ ] 48. scripts/device-tests.sh - took 5 minutes on 2026-12-23, not two; `visionControlsChangeAndGoBack` alone took a minute on Android 8 -> see which tests are slow and correct the time in its header and the plan · size S · from feature-expansion 2026-12-25
- [ ] 52. 80bee-web/scripts/bench-browser.js `settle` - counts a page as done after a short quiet spell, so on a busy computer a step can come too early ("Not usable") -> also wait for the control to be enabled; until then, run the whole suite on one emulator at a time · size M · from feature-expansion 2026-12-25
- [ ] 54. 80bee-web webadb `Fastboot.receive` - reads 64 bytes, while newer phones may answer with up to 256 -> read more, once it can be tried on a phone · size S · from feature-expansion 2026-12-25
- [ ] 55. 80bee-web/scripts/test-chat-backup.js - the file lists are made up, not captured from an emulator (the bench runs the real commands) (test-photo-backup.js and test-game-saves.js too) -> capture one · size S · from feature-expansion 2026-12-25
- [ ] 65. app features/ScreenRotation (Force Rotation, now STABLE) - once in 12 tries on the Samsung, Android turned the screen to upside-down portrait right after the tap; undo was exact -> find the cause (`device-checks.md`, "App on a Samsung") · size M · from feature-expansion 2026-12-25
- [ ] 66. app features/OptimizerTweak.kt `SAMSUNG_*` - nobody has shown that the three Samsung switches do anything: CPU is already off on the S26, RAM Plus changes the list of sizes and not the size in use, and Motion Engine is unexplained (`docs/research-later.md`) -> test each on the S26 (RAM Plus needs a restart), keep only what works · size M · from debt #37 2026-12-25
- [ ] 74. 80bee-web/scripts/bench-smoke.js:260 - "rotation: a portrait app does not" fails every time on the Android 16 emulator (got 90, not 0; 3 of 3 runs, also before debt #46), so either Android keeps the landscape lock there or the step reads the wrong window -> find out which, then correct the step or the comment at the top of force-rotation.js · size S · from debt #46 2026-12-25
- [ ] 77. 80bee-web/src/js/tweak-engine.js `applyNow` with `keep` - closing the tab or losing the phone during the countdown leaves the new display size or resolution in place, only with an undo entry -> save the value before and the earlier entry with it, and put it back at the next connection, like `putBackUnconfirmed` in the app's TweakEngine.kt · size M · from debt #35 2026-12-25
- [ ] 78. app features/TweakEngine.kt `apply` - about 90 lines -> move the block that builds the `Item`s into its own function · size S · from debt #35 2026-12-25

## Done
- [x] 35. A change nobody confirmed (`SavedTweak.unconfirmed`) goes back at the next connection, through `TweakEngine.putBackUnconfirmed`, unless something else has changed the setting since - 2026-12-25
- [x] 28. Battery Optimizer has cards for 60 Hz and window blurs; the code for the 11 other features without buttons is gone (kept in `docs/research-later.md`). 60 Hz on a Samsung is in `device-checks.md`, Manual checks (80bee-web 3b3a07d) - 2026-12-25
- [x] 76. The patching step's progress labels are string resources, picked by the `PatchStage` enum, with an optional file size or file name - 2026-12-25
- [x] 34. The firmware progress labels are string resources, picked by the `FirmwareStage` enum; `extractBootImageFromZip`, which nothing called, is gone - 2026-12-25
- [x] 32. Every tool reads the brand and Android version through `CommonUtils.readPhone` (the Debloater's device line through `readProps`); no cache, since it's one quick command and a cached phone could be the wrong one after a swap (80bee-web e926b73) - 2026-12-25
- [x] 75. The nine apps whose database description starts with a remark or another app are in `KNOWN_APP_NAMES`; the descriptions stay as they are, and a test looks for remarks in the names of the whole database (80bee-web af88498) - 2026-12-25
- [x] 18. Privacy Check shows the app's name before the package name, only if it's known: `CommonUtils.loadAppDescriber` skips database labels and descriptions about another app (80bee-web 07ae72d) - 2026-12-25
- [x] 51. Internet Block reads its list again after an undo, through the new `TweakEngine.onUndo` (80bee-web 07ae72d) - 2026-12-25
- [x] 27. The Debloater's Expert level lists the Expert apps but not the Danger ones (parts of Android itself; the app listed them before), and the site's Advanced level lists Replaceable too (80bee-web f966f09) - 2026-12-25
- [x] 62. Why Apps Close: reason 10 with subreason 24 is "It was cleared from the background", without a note in the list (80bee-web f966f09) - 2026-12-25
- [x] 61. Used Phone Check: a root app with no other sign gets its own message; "modified" is kept for the other signs (80bee-web 353fc25) - 2026-12-25
- [x] 15. `silentTarget_isDroppedWhenPingTimesOut` waits for the socket to close, which happens just after the state changes - 2026-12-25
- [x] 63. Request Permission shows a message to start Shizuku when 80bee can't reach it (`requestPermission` returns whether it could ask) - 2026-12-25
- [x] 46. Default Apps uses `SettingPage`, which gained `samePage()` for pages that ask before a change; its read error now has the shared wording (80bee-web aac24d6) - 2026-12-25
- [x] 72. App Manager's safety badges get their tint and border from `color-mix` (80bee-web 9021001) - 2026-12-25
