# Rebrand: RoseGram identity

Date: 2026-12-24

## Changes
- Launcher app label: `NekoX` string in `TMessagesProj/src/main/res/values/strings_nekox.xml` changed from `Nagram` to `RoseGram` (manifest `android:label` at `TMessagesProj/src/main/AndroidManifest.xml:141` points at this string).
- Application id: `TMessagesProj/build.gradle:120` changed from `xyz.nextalone.nagram` to `r.messenger.ros3gram`.
- Hardcoded package-id mirrors updated to `r.messenger.ros3gram`:
  - `TMessagesProj/src/main/res/xml/auth.xml` (account-authenticator accountType)
  - `TMessagesProj/src/main/res/xml/sync_contacts.xml` (sync-adapter accountType)
  - `TMessagesProj/src/main/res/xml/auth_menu.xml` (intent targetPackage)
- `TMessagesProj/google-services.json`: client `package_name` updated to `r.messenger.ros3gram` (the google-services plugin fails the build with "No matching client found" otherwise). Note: the Firebase project itself still registers the old package, so Firebase-backed features (maps push config) may need a new Android app entry in the Firebase console to fully work.

## Deliberately unchanged
- Java/Kotlin code namespace `xyz.nextalone.nagram` (NaConfig, helpers, JNI export names) — independent of applicationId; renaming it would touch hundreds of files with no functional benefit.
- `AppName` string (`Telegram` in `strings.xml:3`): used for notification/dialog titles across the UI; rebranding it is a separate decision.
- Internal non-package literals containing "nagram" (wake-lock tags, preference keys, backup file suffixes, nagram.app URLs) — not package identifiers.
- FileProvider/taskAffinity/permission authorities in the merged manifest auto-follow applicationId (`${applicationId}` placeholders), so they need no edits.

## Follow-up implications
- On-device launch: use `adb shell monkey -p r.messenger.ros3gram ...` (old id no longer valid).
- The new applicationId means a fresh install alongside the previous Nagram build; contacts sync account type changes with it.
