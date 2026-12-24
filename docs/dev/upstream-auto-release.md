# Upstream auto-release pipeline

`.github/workflows/upstream-release.yml` runs every 6h (cron `17 */6 * * *`, plus manual dispatch):

1. **sync** — fetches `NextAlone/Nagram@main` as `upstream`; if the tip is not yet an
   ancestor of `main` it merges it (identity `RevEngine3r`) and pushes. Conflicts abort the
   merge and fail the run (the fork's own fixes stay intact; re-run after a manual merge).
   The inherited `release.yml` was reduced to `workflow_dispatch` only on 2026-12-24,
   so pushes no longer build twice (it remains available for manual runs).
2. **build** — arm64-v8a only (`NATIVE_TARGET`), mirrors `release.yml` env (JDK 17, NDK
   27.2.12479018, ccache) but signs with the production key restored from secrets, and stamps
   `APP_BUILD_TIMESTAMP` (drives same-versionCode update comparison).
3. **GitHub Release** — tag `v<version>-<buildTs>`, asset is the arm64 APK.
4. **Channel post** — sends the APK to `@ros3Gram` by giving the Bot API the GitHub
   release asset URL (50 MB upload cap workaround), then a `#updatetest{json}`
   metadata message whose `gcm`/`message` ids point at that document.

## Required repository configuration (Settings → Secrets and variables → Actions)

All of the following were configured 2026-12-24 via `bin/scripts/set_repo_secrets.py`
(NaCl sealed-box encryption straight to the REST API, no `gh` login needed — it reuses
the Git Credential Manager token from `git credential fill`):

| Name | Kind | Content |
|---|---|---|
| `ROSEGRAM_KEYSTORE_B64` | secret | `base64 -w0 TMessagesProj/rosegram-release.keystore` |
| `KEYSTORE_PASS` / `ALIAS_PASS` | secret | values from `bin/scripts/release.env` (identical, PKCS12) |
| `ALIAS_NAME` | secret | from `bin/scripts/release.env` (`rk-b1ddc551`) |
| `LOCAL_PROPERTIES` | secret | base64 `TELEGRAM_APP_ID`/`TELEGRAM_APP_HASH` from local `local.properties` |
| `ROSEGRAM_BOT_TOKEN` | secret | @BotFather token (verified: posts to the channel as `sender_chat`) |
| `ROSEGRAM_CHANNEL_ID` | variable | `-1005681384965` (`@ros3Gram`, public) |

## In-app update mechanism (how the popup works)

`tw.nekomimi.nekogram.helpers.remote.UpdateHelper` (called from `LaunchActivity`,
~daily, and `FileRefController`): resolves the updates channel, searches messages
starting with the release tag, parses their JSON (`version`, `version_code`,
`timestamp`, `can_not_skip`, `sticker`, `message`, per-ABI `gcm` document ids, `url`)
and compares against `BuildConfig.VERSION_CODE`/`BUILD_TIMESTAMP`. On a hit it
fabricates a `TL_help_appUpdate` — the same object Telegram's servers return for the
official `help.getAppUpdate` — so the stock update popup / `UpdateAppAlertDialog`
renders, and "Update" downloads the channel's APK document and starts the installer.

Repointed 2026-12-24: `BaseRemoteHelper` now exposes overridable `getChannelId()` /
`getChannelName()` (defaults stay on `@nagram_remote_metadata` / `1471208507`, which
`EmojiHelper` and the other remote-config helpers keep using). Only `UpdateHelper`
overrides them to `@ros3gram` / `5681384965`. The channel id exceeds 2^32, which the
current TL layer supports (`Chat.id`/`channel_id` are `long`, `getInputChannel(long)`).

Tag detail: `NekoXConfig.autoUpdateReleaseChannel` defaults to **2**, and
`UpdateHelper.getTag()` maps `>= 2` to `updatetest` — so the CI posts the metadata
message as `#updatetest{json}` (same as Nagram's own pipeline). The document's
*caption* is what the popup shows as changelog (Telegram copies caption into
`message.message`).

Bot API note: the old assumption "send the release asset URL to `sendDocument`,
Telegram re-hosts it" turned out **false** — see the findings section below for
why the APK is uploaded over MTProto (Pyrogram) instead.

Network note: from the user's PC, Telegram API calls must use
`socks5h://127.0.0.1:2080`; GitHub and the CI runners stay direct. Never add the
proxy to workflows.

## Getting the 55 MB APK into the channel (findings, 2026-12-24)

`api.telegram.org` cannot deliver the release APK as a bot, verified exhaustively:

- Multipart bot uploads cap at **50 MB** (arm64 APK = 58,168,304 bytes).
- URL-based `sendDocument` (2 GB fetch budget) fails with
  `failed to get HTTP URL content` for GitHub **and for every non-media file**:
  `.py`, `.txt`, `.tar.gz`, `.apk` all rejected on multiple live hosts
  (jsDelivr serves the *same* URL fine for `.png` but not `.py`), while
  `.jpg/.png/.mp3` succeed. It is a Bot-API-side **file-type gate** (anti-malware),
  not host blocking or size — a Cloudflare streaming mirror of the release asset
  (`bin/scripts/github_mirror_worker.js`, deployed at
  `https://gh-mirror.ta98.workers.dev`) returns a perfect 200/content-length and
  Telegram *still* refuses `.apk`. The mirror therefore stays unused for CI.

**Working solution:** raw MTProto with the plain bot token via the TeamPGM
pyrogram fork (already pinned in `bin/scripts/requirements.txt`) —
`bin/scripts/post_apk_to_channel.py <apk> <chat_id> <caption>` prints the new
document message id on stdout. Bot-token logins still need API credentials
(`TELEGRAM_APP_ID`/`TELEGRAM_APP_HASH`, taken from the `LOCAL_PROPERTIES`-derived
`local.properties` in CI). The protocol limit is the ~2 GB user upload budget;
tested live: the 58 MB upload landed in the channel (diagnostic test messages
4–9 were removed afterwards). The `#updatetest{json}` text message still goes
through the Bot API `sendMessage` — text is unaffected by the gate.
