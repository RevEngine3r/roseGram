# Release signing & local arm64 packaging

Updated 2026-12-24.

## Signature verification removed

The upstream native APK-signature check (`TMessagesProj/jni/jni.c` calling `verifySign`,
plus the whole `TMessagesProj/jni/integrity/` module) has been deleted. `libtmessages.49.so`
now loads under any signing key; no hardcoded SHA-1 constants remain in the tree.

## Release keystore

- Key file: `TMessagesProj/rosegram-release.keystore` (PKCS12, alias `rk-b1ddc551`,
  RSA 2048, self-signed, valid 30 years). **Gitignored — never commit it.**
- The tracked `TMessagesProj/release.keystore` is the upstream placeholder and is kept
  pristine so it never shows up in commits.
- Credentials (keystore file name, alias, store/key password — identical because PKCS12
  forbids differing ones) live in two gitignored places:
  - `bin/scripts/release.env` — sourced by the release script; exported as
    `KEYSTORE_FILE` / `ALIAS_NAME` / `KEYSTORE_PASS` / `ALIAS_PASS`.
  - `local.properties` — same keys, so plain `./gradlew` and Android Studio builds sign
    with the release key too.
- `TMessagesProj/build.gradle` resolves the keystore path from `KEYSTORE_FILE`
  (local.properties first, then environment), defaulting to `release.keystore`.
  Debug and release build types both use `signingConfigs.release`.
- Certificate SHA-256: `CA:9A:53:8B:CF:F4:A2:52:33:17:92:44:4F:2E:56:A8:85:1E:7F:9A:E5:E3:F8:E1:DA:DA:3F:B9:FF:68:A7:13`
- Certificate SHA-1: `CF:6B:8B:E4:87:6D:11:12:9B:1F:13:9E:55:24:CE:D3:C1:CA:0A:54`

## Building an arm64 (armv8) production release

```shell
bin/scripts/release-arm64.sh
```

The script:
1. Sources `bin/scripts/release.env`.
2. Sets `JAVA_HOME` (openjdk-20), `ANDROID_HOME`, and `NATIVE_TARGET=arm64-v8a`
   (single-ABI native build, same knob GitLab CI uses).
3. Stamps `APP_BUILD_TIMESTAMP` in `gradle.properties` with the real clock, restoring
   the `2000000000000` placeholder on exit.
4. Runs `./gradlew TMessagesProj:assembleRelease --build-cache --no-configuration-cache`.
5. Reverts objectbox model line-ending churn.
6. Verifies the APK signature with `apksigner verify --print-certs`.

Output: `TMessagesProj/build/outputs/apk/release/Nagram-v<name>(<code>)-arm64-v8a.apk`.

Note: switching the signing key makes new APKs **incompatible updates** over the old
signature — a fresh install is required on devices that have the previous build.
