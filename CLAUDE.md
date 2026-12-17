# 80bee

## Release
- **Version bump:** never edit `versionCode`; `app/build.gradle.kts` sets it to the git commit count. Bump `versionName` (patch for fixes, minor for features), rename `CHANGELOG.md`'s `[Unreleased]` to `[x.y.z] - YYYY-MM-DD (`versionCode N`)` with N = `git rev-list --count HEAD` + 1, and commit that as `chore(release): vX.Y.Z (vc N)`.
- **Build:** `./gradlew :app:bundleRelease` → `app/build/outputs/bundle/release/app-release.aab` (signed from `keystore.properties`).
- **Deploy:** upload the AAB in Play Console by hand. There's no command.
