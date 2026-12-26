# Changelog

All notable changes to **80bee** are documented in this file.

## [1.8.0] - 2026-12-26 (`versionCode 180`)

### UI
- Redesigned the connection screen with a live bridge radar (host phone linking to Shizuku, Wi-Fi, and USB-C), a dedicated Local · Shizuku card, side-by-side Wireless and USB OTG cards, and a compact Setup Guide / About & FAQ bar.
- Unified the rest of the app under the new Honey Gold hardware-console theme (light and dark modes, crisp bordered cards, monospace tags, updated bottom navigation, segmented Log/Undo switcher, dark terminal log pane, and refreshed tool screens). Material You dynamic color is deferred for a future update.

### Fixes
- Fixed light-mode card title contrast so headings inside FAQ and tool intro cards use full dark text instead of muted gray.
- Fixed the Android/Samsung 3-button navigation bar staying light gray in dark mode; it now matches the dark app background cleanly.

## [1.7.1] - 2026-12-25 (`versionCode 179`)

### Fixes
- Request Permission on the Local (Shizuku) card now tells you to start Shizuku if 80bee can't reach it. It used to do nothing.
- If patching fails in the Magisk Patcher, you now see the reason right above the Start button. It used to say only "Failed", and you had to look through the log.
- Used Phone Check no longer says a phone has been modified when the only sign is an installed root app. It now tells you about the app and that nothing else was found.
- Expert in the Debloater no longer lists parts of Android itself, such as System UI and Settings. Removing one of those can stop the phone from starting.
- Why Apps Close no longer puts an app at the top of the list just because the phone cleared it from the background, which some Samsung phones do to many apps at night. You still see it when you open the app.
- If 80bee closes before you choose whether to keep a new display size, the old size now comes back the next time you connect the phone. It used to stay changed until you undid it in Activity.
- In Local mode, app lists now show the same names as your home screen for most apps, instead of a guess. Less common apps used to get some odd ones.
- File sizes in Sideload and the Magisk Patcher are now counted the same way as in the rest of the app.
- Turning on "Turn every app" in Force Rotation no longer sometimes flips the screen to a direction you had locked earlier.

### Removed
- Super Dim and Background Drain Monitor are gone from Battery Optimizer, because they didn't do anything on the Android versions 80bee supports. On Android 12 or newer, you can use extra dim in Vision and Comfort instead.
- Maximum Hibernation and Zero Maintenance are gone too. They could delay notifications and syncing, and newer Android versions block them. If you have one turned on, you'll still see its switch until you turn it off.
- The Samsung switches for CPU responsiveness, RAM Plus, and Motion Engine are gone from Battery Optimizer, because they didn't do what they said. You can turn off RAM Plus in your phone's Device care settings instead.

## [1.7.0] - 2026-12-25 (`versionCode 139`)

### Features
- Home now lists every tool in groups (Check & fix, Apps, Look, sound & accessibility, Privacy & network, and Boot & flash), and the Advanced tab is gone. The groups and names match 80bee.com.
- You can search for a tool with everyday words, such as "block ads" or "phone is slow".
- Tools that can't work on the connected phone now stay on the list and say why, instead of disappearing.
- Debloater and Sideload each have their own card.
- The Log tab is now called **Activity**, and it has a new **Undo** list. It shows the settings 80bee changed on the connected phone, what they were before, and lets you put them back one at a time or all at once. Each phone gets its own list.
- New **Vision and Comfort** tool, the same as on 80bee.com. It has a one-tap large-text setup, font and display size, bold and high contrast text, a TalkBack shortcut, triple-tap to zoom, grayscale, color correction, extra dim (Android 12 or newer), mono sound, sound balance, a screen flash for alerts, and screen timeout. You can undo every change.
- New **Used Phone Check** tool (Beta), the same as on 80bee.com. Buying or selling a phone? It looks for leftover accounts, company control, payment locks, and signs of root. It only reads the phone, and it never shows account names or addresses.
- New **Privacy Check** tool (Beta). It looks for apps without an icon, apps from outside a store, apps that can appear on top of others, and the ones behind pop-up ads. It also shows which apps can read the screen or notifications, and whether a VPN, a proxy, or another Private DNS server is in use. You can turn off that access and a phone-wide proxy right there, and undo it in Activity. It has advice for you if someone may be watching your phone.
- New **App Permissions** tool, the same as on 80bee.com. Some apps (Tasker, for example) ask you to run a command on a computer before everything works. Now you can pick the app and flip a switch instead. It can also stop Android from closing an app you need, like an alarm or a messenger. You can undo every change.
- New **Default Apps** tool (Beta), the same as on 80bee.com. Pick your browser, home screen, texting, phone, assistant, and caller ID apps, even if your phone hides the choice. It needs Android 10 or newer, and you can undo every change.
- New **Save an App** tool. It saves a copy of any installed app as an APK (or one APKS file if the app comes in parts), so you can keep it or put it on another phone with Sideload. It works in Local mode too.
- New **Play Store Repair** tool (Beta), the same as on 80bee.com. Did downloads stop working after you removed some bloatware? It finds the apps the Play Store needs that were removed, turned off, or paused, and puts them back.
- New **Clear Caches** tool, the same as on 80bee.com. It clears every app's temporary files at once and shows how much space you got back.
- New **Status Bar Icons** tool, the same as on 80bee.com. Hide icons you don't need at the top of the screen, such as NFC, alarm, or VPN. Some phones ignore a few of them.
- New **Custom Colors** tool. Pick any color and palette style for menus, buttons, and themed icons, or go back to the colors from your wallpaper. It needs Android 12 or newer.
- New **Force Rotation** tool, the same as on 80bee.com. Lock the screen in any direction and, on Android 12 or newer, turn apps that insist on staying upright.
- New **Why Apps Close** tool (Beta), the same as on 80bee.com. Does an app keep closing on you? It reads Android's own record and tells you if the app crashed, froze, ran out of memory, or was stopped by something else. It needs Android 11 or newer.
- New **Developer Settings Check** tool, the same as on 80bee.com. It finds developer settings that were left on and make a phone act strangely, such as "Don't keep activities" or a fake location app, and turns them off. You can undo every change.
- New **Internet Block** tool. Cut one app off from the internet without a VPN. Android forgets the block when the phone restarts, so 80bee offers to block the same apps again on Home. It needs Android 13 or newer.
- New **Private DNS tile** (Beta) for Quick Settings, the panel you swipe down. Tap it to turn Private DNS off (some hotel and airport Wi-Fi needs that), and tap it again to go back to your last server. It needs Shizuku and Android 9 or newer. You can add it from the Private DNS tool.
- You can now open an APK with 80bee from your file manager or browser (Beta). 80bee shows you what's in it first, and nothing is installed until you tap **Install**.
- Changing the display size, in Vision and Comfort or in UI Adjustments, now asks if your phone still looks right. If you don't tap **Keep** within 15 seconds, the old size comes back.
- Screen readers can jump between headings on every screen. They also tell you when 80bee is working, when it's ready again, and when Sideload, the Bootloader wizard, or the Magisk Patcher moves to its next step.
- Checkboxes and switches now read out what they're for, and you can tap anywhere on the row to change them.
- The Magisk Patcher shows its progress in plain words instead of codes like READY_FOR_IMAGE.
- Every tool now shows a progress bar while it's working.

### Fixes
- With your phone's text set to its largest size, buttons, titles, and pairing steps no longer get squeezed or cut off.
- Plugging in a phone over OTG now loads its current settings as soon as it's connected.
- Private DNS, UI Adjustments, Adaptive Battery, Audio Mods, and the Home Assistant setup now check that the phone really made the change. If it didn't, you get the reason in plain words. They used to say it worked either way.
- You can now undo everything the Home Assistant setup and the Xiaomi and OnePlus buttons in Bluetooth Repair change. They also check that each change really worked, and the setup tells you right away if Termux isn't installed.
- Turning off a Battery Optimizer switch now puts back the settings you had before you turned it on. It uses Android's defaults only if nothing was saved. If your phone blocks a switch, 80bee tells you why (newer Android versions block Maximum Hibernation, Zero Maintenance Standby, and Background Drain Monitor).
- **Restore Stock Safety Limits** in Audio Mods now puts back the settings you had before the bypass. It uses Android's defaults only if nothing was saved.
- The Home Assistant tool can now turn Google's settings updates back on. Versions up to 1.6.1 paused them and left them that way.
- The Home Assistant setup no longer pauses Google's settings updates on every phone. Only Android 12 needs that. It also works on Android 11 and older now, where it used to stop with an error.
- On a Samsung with a Secure Folder, Debloater could miss an app when it scanned the phone (a different one each time). Now it finds them all.
- On phones with a narrower screen, words no longer break in the middle in Debloater's tabs, Bootloader Tools and install errors.

## [1.6.1] - 2026-12-21 (`versionCode 119`)

### Fixes
- Accented letters, emoji and other non-English text in command output no longer sometimes show up garbled over Wireless or OTG.
- Wireless no longer hangs if the other phone stops accepting data in the middle of a transfer. The connection closes and you get an error.
- Copying a large file to slow storage no longer risks running out of memory.
- Wireless commands and file copies no longer sometimes get stuck at the very end, after all the data has arrived.
- Copying a file over Wireless now fails right away if the other phone stops the copy early, for example because its storage is full. It could get stuck for up to 10 minutes.
- The Home Assistant Installer now tells you if Android blocks it from typing into Termux, and shows the command to run yourself. It used to say the commands were sent.

## [1.6.0] - 2026-12-21 (`versionCode 112`)

### Features
- Added **Wireless** mode, which controls another phone (Android 11 or later) over Wireless debugging on the same Wi-Fi. Pair by scanning a QR code or typing a 6-digit code. The last phone can be reconnected from the connection screen.

### Privacy
- 80bee now has network permissions, used only to reach the other phone on your local network. It doesn't contact any server and doesn't collect data.
- The About tab lists the open-source code 80bee includes.

### Security
- The Pixel Magisk Patcher now checks who signed the Magisk APK you pick and only accepts official builds. Modified or unofficial APKs are rejected.
- The Home Assistant Installer no longer turns on Termux's `allow-external-apps` setting, which it didn't need. If you ran it before, you can remove that line from `~/.termux/termux.properties`.
- The Home Assistant Installer keeps its script where other apps can't change it, and only types the command once Termux is on screen.
- A misbehaving phone can no longer crash or hang 80bee over Wireless by announcing a bad packet size.
- A phone that stops answering can no longer leave 80bee stuck while pairing, connecting or running a command, and one that sends endless output can no longer use up memory.
- Wireless mode now refuses to connect to a phone that skips encryption.
- Flashing over Fastboot stops before sending anything if the phone expects a different image size.

## [1.5.1] - 2026-11-23 (`versionCode 6`)

### Features
- Added a dedicated **Log** tab for command output. The Home tab no longer shows the log above its tools, so a long run (such as Bluetooth Repair) no longer pushes the tool cards far down the screen. The log fills the screen, follows new output, and its text can be selected and copied.
- Redesigned the **About** tab with an FAQ (root, Local vs OTG mode, Shizuku setup, OTG troubleshooting, undoing debloats, Fastboot-only tools, privacy) and a Contact & Support section with links to email and the Google Play developer page.

### Fixes
- Removed the extra blank space above the top bar on tool screens (Battery Diagnostics, Battery Optimizer, Debloater, and others). The main screen and each tool screen were both adding room for the status bar.
- Fixed cached files being overwritten when two were created in the same millisecond. A failed boot image load could delete the image that was already loaded in the Pixel Magisk Patcher, and two split APKs with the same file name in one archive could overwrite each other during sideload. Cache files now always get unique names.

### UI
- Audio Mods uses the same 8dp spacing between each description and its button as every other tool screen (was 12dp).

### Internal
- Refactored the patcher, sideload, debloater, bootloader wizard, battery optimizer, OTG connection and tool screens to remove duplicated code, with new characterization tests pinning their behavior (no other user-visible changes).

## [1.5] - 2026-11-19 (`versionCode 5`)

### Compatibility & Platform
- Made `android.hardware.usb.host` optional (`android:required="false"`) so Shizuku-only devices without USB OTG Host support can install from Google Play.
- Updated `compileSdk` and `targetSdk` to API 37 (Android 17).
- Upgraded Android Gradle Plugin (`9.2.0`), Gradle (`9.9.1`), and core AndroidX/Lifecycle/Activity dependencies.

### UI & Assets
- Moved adaptive launcher icons to `mipmap-anydpi/`, added `<monochrome>` themed icon support, and removed legacy pre-API-26 PNG launcher icons.
- Extracted hardcoded UI strings into `strings.xml` and standardized theme colors.

### Architecture, Security & Stability
- Extracted feature controllers (`BatteryOptimizerController`, `BootloaderWizardController`, `DebloaterController`, `MagiskPatcherController`, `SideloadController`) and Pixel Magisk Patcher step composables out of `MainViewModel` and `PixelMagiskPatcherScreen`.
- Hardened `BackgroundOperationService` foreground lifecycle/timeout handling, `OtgConnectionManager` thread safety, and `ShizukuConnectionManager` listener lifecycle.
- Protected `ShizukuProvider` with `android.permission.INTERACT_ACROSS_USERS_FULL` and disabled automatic backups (`android:allowBackup="false"`) with explicit exclusion rules.
- Deduplicated `app/src/main/assets/80bee_ultimate_db.json`, aligned GPL-3.0 licensing with `adblib` BSD-3-Clause notices, migrated `:adblib` to Kotlin DSL, and added GitHub Actions CI + unit tests.

## [1.3] - 2026-11-18 (`versionCode 4`)

### Features
- Added the 6-step **Pixel Magisk Patcher** workflow (`init_boot`/`boot` extraction, patching, and flashing).
- Replaced `fastboot-java` with a custom `FastbootUsbClient` built directly on Android's USB Host API.
- Added full feature parity screens: **Boot Manager**, **UI Adjustments**, **Private DNS Toggle**, **Battery Optimizer & Diagnostics** (with `BackgroundOperationService` for ART compilation and live telemetry), **Debloater Manager** (with `80bee_ultimate_db.json`, `degoogle_db.json`, `samsung_db.json`, and snapshot backup/restore), **Audio Mods**, **Bluetooth Repair**, **Bootloader Utilities**, and **Home Assistant Installer**.

### Security & Reliability
- Fixed USB permission `PendingIntent.FLAG_MUTABLE` handling on API 31+ and streamed `OtgConnectionManager.pullFile` directly to disk.
- Bounded split-APK archive extraction (200 APK entries / 4 GiB unpacked max), validated custom Private DNS hostnames, validated Magisk recon targets and patched images, and bounded `adblib` header/payload allocations.
- Stripped verbose/debug/info logs in release builds via R8, added `SECURITY.md`, and added unit test gating to CI/release workflows.

## [1.2] - 2026-06-12 (`versionCode 3`)

- Implemented the guided **Bootloader Lock/Unlock Wizard** (`BootloaderWizardBottomSheet`).
- Fixed Samsung USB OTG compatibility in `OtgConnectionManager`.

## [1.1] - 2026-06-09

- Implemented the interactive **APK Sideload Installer** (`SideloadBottomSheet`) with `.apkm`, `.xapk`, and `.apks` split-APK archive support.

## [1.0.0] - 2026-06-07

- Initial release with Local Mode (Shizuku), OTG Host Mode (`adblib`), and automated release build workflow.
