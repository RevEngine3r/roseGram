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

Bot API note: bots upload documents up to 50 MB only, so the workflow first creates
the GitHub Release and sends the **release asset URL** to `sendDocument`; Telegram
re-hosts the APK in the channel. This requires the repo to stay **public** — verified
public on 2026-12-24.

Network note: from the user's PC, Telegram API calls must use
`socks5h://127.0.0.1:2080`; GitHub and the CI runners stay direct. Never add the
proxy to workflows.
