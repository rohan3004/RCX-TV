# Security notes (Dev A pass)

## Secrets at rest
`data/SecretBox.kt` encrypts these DataStore values with an AES-256-GCM key in the Android Keystore (alias
`rcx_settings_v1`): Jio sso/auth/refresh tokens, mobile number, crmid, unique/device/user ids, the server
access code and the playlists JSON (it holds Xtream passwords). Stored form `v1:<iv>:<ciphertext>`.
- Old plaintext values are still readable and are re-encrypted once, in the background, after the first frame
  (`SettingsManager.migrateSecrets`).
- If the Keystore fails on write, the secret is **not stored** (never plaintext). If a stored value cannot be
  decrypted (key lost after a restore), it is dropped and the user signs in again.
- Not verified on a Fire TV: Keystore behaviour on Fire OS 6/7 after factory reset.

## Cleartext
`data/NetPolicy.kt`: `http://` is allowed only for private, loopback, link-local and `*.local` hosts. Enforced in
`ServerClient`, `CrashReports.post`, `SyncClient` and `Net.serverClient` (OkHttp interceptor). Jio/CDN streams
and user IPTV playlists are not subject to it. `network_security_config.xml` still permits cleartext at the base
level because the platform cannot express IP ranges; it only restricts trust anchors to system CAs (debug adds
user CAs). Flipping the base to `false` needs the owner decision on user playlists (plan S2).

## BootReceiver
Kept `exported="true"`. BOOT_COMPLETED is a protected system broadcast and would reach a non-exported receiver,
but `QUICKBOOT_POWERON` is sent by vendor apps on some boxes and a non-exported receiver would never see it.
Not tested on Fire OS 7/8 hardware. `onReceive` already ignores every action outside its allow-list. To flip:
set `exported="false"`, test cold boot on Fire OS 7 and 8 with "Open when the TV starts" on.

## Updater
Repo `rohan3004/RCX-TV`. https only, hosts `github.com`, `api.github.com`, `*.githubusercontent.com` (also after
redirects). The APK is installed only if its SHA-256 matches the release's `<apk>.sha256` asset (published by CI
and `release-beta.sh`) or GitHub's `digest` field, and the signing certificate matches the installed app.

## TV-only manifest (permissions audit)

The app declares `android.software.leanback` as required and only the `LEANBACK_LAUNCHER` category. Permissions kept:
INTERNET, ACCESS_NETWORK_STATE, ACCESS_WIFI_STATE, CHANGE_WIFI_MULTICAST_STATE (LAN sync), WAKE_LOCK (playback),
REQUEST_INSTALL_PACKAGES (in-app update), RECEIVE_BOOT_COMPLETED, FOREGROUND_SERVICE(+_SPECIAL_USE) and
SYSTEM_ALERT_WINDOW (all four for "open when the TV starts"; `AutoStart.allowed` checks `Settings.canDrawOverlays`
on Android 10+), WRITE_EPG_DATA (Watch Next), WRITE_EXTERNAL_STORAGE (maxSdk 28, backup export).
SYSTEM_ALERT_WINDOW is used, so it stays. Picture-in-picture stays (Android TV and Fire OS support it).
`isGame=false` and `hasFragileUserData=false` are explicit. No permission was removed.
