# 受限聊天保存、无引用收藏、历史记录导出与广告/故事隐藏

开发说明：本轮为 roseGram 增加的「摆脱限制、减少干扰」功能，机制参考 `examples/Nagram-Qt`（`nagram.*` 配置）与 `examples/exteraGram-main`。实现尽量复用 fork 里已有管线（drop_author 转发、`processForwardFromMyName`、`WithOverride` 判定），而非重写。

## 新增功能

### 1. 无引用保存到收藏（不重新上传）

- 配置：`NaConfig.saveNoQuoteToSaved`（键 `SaveNoQuoteToSaved`，默认开）。
- 入口：消息长按/多选菜单、「更多」子菜单，以及图片/视频查看器（相册菜单 `gallery_menu_save_saved`）。
- 机制：普通会话走 `ChatActivity.forwardMessages(messages, fromMyName=true, ..., did=selfId)`，即 `messages.forwardMessages` 带 `drop_author` —— 服务端直接复制，保留 file id，不重新上传，且没有「转发自」头。
- 受限会话（noforwards）见功能 2 的分支。

### 2. 保存受限聊天内容到收藏

- 配置：`NaConfig.saveFromRestricted`（键 `SaveFromRestricted`，默认关，附带说明文案 `SaveFromRestrictedAbout`）。
- 判定层：`MessagesController` 的 `isChatNoForwardsWithOverride` / `isPeerNoForwardsWithOverride` / `isUserNoForwardsWithOverride` 全部追加 `&& !saveFromRestricted`，因此选择计数、`cantForwardMessagesCount`、`FileLoader.canSaveToPublicStorage`（消息级 noforwards 检查）和 `PhotoViewer` 四处保存/转发门控随之解锁。
- 发送层：`ChatActivity.nkSaveToSaved(messages, noQuote)` 检测到受限（`isPeerNoForwards()` 或选中项含 noforwards 消息）时改走 `SendMessagesHelper.processForwardFromMyName(m, selfId, 0, 0, null)` —— 以「引用已有 `TL_inputPhoto`/`TL_inputDocument`（id + access_hash + file_reference）」的方式重发消息，服务端复制媒体，不是客户端重新上传。查看器内相同逻辑。
- 配置关闭时该入口隐藏/静默（查看器给出 toast 说明）。

### 3. 导出聊天记录（含媒体）

- 入口：聊天右上「⋮」标题菜单 → 「导出聊天记录」（`nkbtn_export_history = 2037`），非话题普通聊天可见；对话框勾选是否包含媒体。
- 实现：`org.telegram.ui.Components.HistoryExporter`：
  - `messages.getHistory` 按 offset_id 翻页（每页 100，上限 100000），putUsers/putChats 后旧→新排序。
  - 媒体通过 `FileLoader.loadFile(...)` 触发下载并轮询 `getPathToMessage`（每条最多 60s），复制到输出目录 `media/`；HTML 内嵌 `<img>/<video>/<audio>/<a>`。
  - 输出 `index.html` 到 `getExternalFilesDir("export")/<标题>-<时间戳>/`，完成后对话框可用 FileProvider 打开。
- 受限聊天：配合 `saveFromRestricted`（或 `ignoreContentRestrictions`）即可导出通常禁止保存的媒体。

## 收紧/新增的隐藏开关

- 禁用stories：`NaConfig.disableStories` 原本只隐藏 UI；现 `StoriesController.loadStories()` 与 `loadFromServer()` 直接不发请求（彻底关闭拉取）。2026-12-25：Story 区（`DisableStories` / `DisableSendReadStories`）移出 `ShowHiddenFeature` 门控，在实验设置页始终可见；同时删除了门控关闭时对 `DisableSendReadStories` 的强制重置（此前 `DisableStories` 会在行被隐藏的情况下保持禁用状态，无法恢复）。
- 2026-12-25：彻底移除 `NekoExperimentalSettingsActivity` 中的 `ShowHiddenFeature` 门控——全部隐藏功能行（localPremium、ghost mode、forceCopy、flagSecure、sponsored、ignoreBlocked、regex filters、chatAction、choosingSticker、stories 等）常驻实验设置页，且不再有强制重置。设置页版本号长按 10 次 / 资料页长按 5 次的彩蛋仍会翻转 `ShowHiddenFeature` 值，但已无实际作用。
- 代理赞助频道：沿用 `NekoConfig.hideProxySponsorChannel`（默认关，入口在常规与实验设置页）。
- 搜索广告：新增 `NaConfig.hideSearchAds`（键 `HideSearchAds`，默认关），在 `DialogsSearchAdapter` 与 `hideSponsoredMessage` 并联，命中即跳过 `contacts.getSponsoredPeers` 请求。会话内广告仍由 `NekoConfig.hideSponsoredMessage` 控制。
- 忽略内容限制：`NekoConfig.ignoreContentRestrictions`（默认已是 true）补回了设置页开关行（此前 UI 被注释隐藏）。

## 设置位置

「设置 | Nagram/Neko | 实验性」页面（NekoExperimentalSettingsActivity，N_Config 组）：

- `SaveFromRestricted` — 允许保存受限聊天内容
- `SaveNoQuoteToSaved` — 无引用保存到收藏
- `ignoreContentRestrictions` — 忽略内容限制
- `HideSearchAds` — 隐藏搜索广告

## 字符串资源

`values/strings_neko.xml` 与 `values-zh-rCN/strings_neko.xml`：`SaveNoQuoteToSaved`、`SaveFromRestricted`、`SaveFromRestrictedAbout`、`HideSearchAds`、`ignoreContentRestrictions`、`ExportChatHistory`、`ExportChatHistoryMessage`、`ExportIncludeMedia`、`ExportChatHistoryStarted`、`ExportChatHistoryFailed`。

## 语音音质选择器（仿 Nagram-Qt）

- 配置：`NaConfig.voiceQuality`（键 `VoiceQuality`，int 索引，默认 0）。选项：默认(30 kbps) / 16 / 24 / 48 / 64 / 96 / 128 kbps，与 Qt 的 `nagram.voiceRecordBitrate` 一致。
- 设置 UI：实验页 `ConfigCellSelectBox`（语音增强行下方）。
- 机制：`audio.c` 增加 `voice_bitrate_override` 与 `Java_org_telegram_messenger_MediaController_setVoiceBitrate`；`MediaController.applyVoiceQuality()` 在 `startRecording` / `startRecordingV2` 前读取配置并调用 native，两条录音路径（legacy 与 V2 recorder）的 opus 编码器创建点（`OPUS_SET_BITRATE`）都改用 `effective_bitrate()`。默认保持 30 kbps 不变。

## 菜单显示名

- 「无引用保存到收藏」菜单项显示名改为 `Save NQ`（字符串 `SaveNQ`；设置页仍用完整名 `SaveNoQuoteToSaved`）。
- 普通「Add to Saved Messages」在多选/长按菜单中显示名改为 `Save`（字符串 `SaveToSavedShort`），不改全局 `AddToSavedMessages` 文案。

## 注意 / 未验证项

- 服务端行为依赖当前 API：`drop_author` 对受限频道会被拒绝（403 CHANNEL_PRIVATE / NOFORWARDS 类错误），此时重发路径才生效；`processForwardFromMyName` 对极旧消息可能因 file_reference 过期失败，属预期。
- 导出为前台线程轮询下载，超长聊天耗时以媒体下载为主。
