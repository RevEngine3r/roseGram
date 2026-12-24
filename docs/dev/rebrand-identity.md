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

## 2026-12-25 全量用户可见字符串改名 Nagram → RoseGram
- 所有命名空间字符串资源(values 及各 locale 目录下的 `strings_na.xml` / `strings_nekox.xml` / `strings_neko.xml`)字符串**值**中的 "Nagram" 全部替换为 "RoseGram"(约 191 处 / 82 个文件)。注意:资源 **name 属性** `NagramMessages` 保留(Java 侧 `R.string.NagramMessages` 引用它)。
- 代码中用户可见字面量同步改名:
  - `AndroidUtilities.java:3732` 图片保存目录 "Nagram"→"RoseGram"
  - `AndroidUtilities.java:6706` 设备信息字符串 "Nagram v..."→"RoseGram v..."
  - `UnifiedPushListenerServiceProvider.java:49` Web Push 名称
  - `ProfileActivity.java:13818` logcat 导出文件名前缀
  - `NekoConfig.java:129` `customSavePath` 默认值
  - `EnvUtil.kt:45` 公共存储目录
  - `MessagesPreviewCell.java:151` 预览消息 customName
- 有意保留不改:GitHub 仓库 URL(NextAlone/Nagram)、频道用户名 `NagramTips`、代码标识符(`checkNagramLocalizationInternal`、`NagramCopyMesage`、`openNagramDebugMenu`)、`LocaleController.getString("Nagram", R.string.NekoX)` 的定位键、Java 包名 `xyz.nextalone.nagram`、注释与 FileLog 日志文本。
- 背景:模拟器欢迎页曾显示 "Nagram",根因是 LocaleController 优先使用 `build/generated/namespaceStrings` 下由 res XML 生成的 `localization_<locale>_*.bin`;res 修正并重新构建后 bin 会随之再生,不再含旧名。
- 模拟器验证发现:欢迎页标题虽已是 RoseGram 字符串,但 IntroActivity 用 `ImageSpan(R.drawable.nagram_logo)` 把标题整段替换成 **Nagram 字形矢量水印**(`nagram_logo.xml` / `nagram_logo_2.xml`,另用于 DialogsActivity 抽屉、Stories、ActionBarPreviewCell)。两个 vector 的 pathData 已重新生成为 "RoseGram" 字样(Arial Bold 轮廓,fontTools 转换,保持原 viewport 高度与白色填充)。资源名 `nagram_logo*` 保留(纯代码标识符,非用户可见)。
