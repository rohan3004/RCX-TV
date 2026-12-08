# RCX-TV Architecture Plan (branch `rcx-redesign`)

## Status (current code, `main`)

The sections below are the original plan and are kept as history. Where they disagree with this status, this
status and the code win. Current behaviour is described in `android/developer_guide.md`.

### Implemented
- **Rebrand.** Package and `applicationId` are `com.rcx.tv`. `RcxApplication`, `Rcx*` theme and component symbols,
  `SetupMode` (no `"jtv"` literals in UI), `RcxPlayerFactory`, new app name, update repo `rohan3004/RCX-TV`,
  `rcxApkDir` Gradle property. Server discovery uses `/rcx-server` and `_rcx-server._tcp`, and still answers the old
  `/jtv-server` and `_jtv-server._tcp`. The server package is `rcx-server` and reads `RCX_SERVER_TOKEN` (old
  `JTV_SERVER_TOKEN` still accepted).
- **Security (app).** Keystore-backed `SecretBox` for tokens, access code and playlists (S1). `NetPolicy` limits
  cleartext to LAN hosts (S2). Updater checks SHA-256 and the signing certificate (S3). No hardcoded third-party server
  in the app (S4). `allowBackup="false"` (S11). Debug builds use the debug key (S12). Redaction tests (S13).
  Details: `docs/SECURITY_NOTES.md`.
- **Performance (app).** `ZapController`, `PlaybackRecovery`, `QualityPolicy` and `LoadTuning` exist, are unit tested
  and are wired into `TvPlayerScreen`. `RcxPlayerFactory` sets audio focus, noisy-audio handling and wake mode.
  Baseline profile module exists. Details: `docs/PERF_NOTES.md`.
- **Design system and screens.** Inter fonts with Anek Devanagari for Hindi, `RcxColors`, `RcxType`, `rcxPanel`,
  `RcxMotion`. New shell with a left rail, Home with endless rows, Live Channels, TV Guide, Search, Settings panes,
  `ChannelNumberPad`, and a split-out player UI (`ui/player/*`).
- **Tests.** 47 JVM test classes under `app/src/test`.

### Changed compared with the plan
- `applicationId` was changed to `com.rcx.tv` (the plan kept `com.fenyx.jtv` until M5). Installs of the old app are
  not upgraded in place.
- **Phone and tablet were removed.** The app is TV only: leanback required, `LEANBACK_LAUNCHER` only, landscape, no
  `FormFactor`, no Phone/Tablet/Mini players, no Picture-in-Picture. Open question 7 is closed.
- **Glass was removed.** Panels are flat and solid (`rcxPanel`, `PlayerPanel`). The tiered "glass" tokens in 4.3 and
  4.8 are not used. The only blur left is behind the expanded rail (`Modifier.blur` on API 31+, a CPU-blurred
  snapshot below that).
- **Palette.** The original dark neutral palette with the amber accent was kept (accent `#F0A12E`), not the tvOS
  palette in 4.3. Users can choose purple, blue, green, rose or teal. The player is always dark.
- **Navigation.** The planned top tab bar became a left rail (`RcxShell`) with an explicit focus model (`railArmed`,
  `rcxPrimaryFocus`, `rcxLeftEdgeToRail`, KeyUp navigation). The rail order is Search, Home, Live, Favourites, Guide,
  Settings.
- **Guide redesigned.** Shared `CategoryColumn`, an info header, one time ruler and a channel by time grid with a
  sticky channel column. Live Channels shares the same category column and page header.
- **Home** is an endless feed of rows (capped at 60, with looping carousels), not the fixed shelves in the 4.7 screen layouts.
- **Player split.** `TvPlayerScreen` went from about 2,250 to about 1,800 lines, with its UI moved into `ui/player/*`.
  The planned `PlaybackEngine.kt` and `DrmSource.kt` were not created: DRM setup stays in `TvPlayerScreen`.
- **Quality.** Default is "Highest" with no caps (`QualityPolicy`).

### Still open
- **Release keystore.** No `keystore.properties` in this checkout. A published APK needs the release key, and
  `release-beta.sh` refuses to run without it.
- **Device verification.** Nothing here has been measured on Fire TV hardware: zap latency, frame rate, memory on a
  Stick Lite, wake-lock and audio-focus behaviour, Keystore after a factory reset, `BootReceiver` on Fire OS 7/8.
  The baseline profile must be regenerated on a device (API 33+) after the UI changes.
- **Icon licence.** The launcher icon, banner and logo use the SVG Repo "tv" icon. Its licence is not confirmed
  (see `NOTICE`).
- **QA pass.** The scenarios in section 5 have not been run end to end on the final build (setup, DRM channel, zap,
  catch-up, Hindi, sync, update, boot start). There are no UI tests.
- **Cleartext at the base level.** `network_security_config.xml` still permits cleartext. The LAN-only rule is
  enforced in code. Flipping it needs a decision about user http playlists.
- **`BootReceiver`** stays exported, pending hardware tests (S9). `SYSTEM_ALERT_WINDOW` stays (S10).
- **Server items.** S5 to S8 (open credentials endpoint, access code in URL paths, plaintext tokens in SQLite,
  sample `MASTER_KEY`) were not re-audited for this status. Check `server/` before relying on the plan's text.
- **Owner decisions** from section 6 that are not visible in the code: legal/ToS exposure, donation links, hosted
  server, web dashboard restyle, playlist http policy.
- Larger files remain: `TvPlayerScreen.kt`, `JioApiClient`, `ZeeRepository`, `SettingsManager`.

---

Author: Principal Architect. Status: proposal for owner review. No source code was changed to produce this document.
Inputs: `PROJECT_CONTEXT.md` plus direct inspection of `AndroidManifest.xml`, `build.gradle.kts`, `proguard-rules.pro`, `JioTvApplication.kt`, `ServerClient.kt`, `ServerDiscovery.kt`, `LanSync.kt`, `AppUpdateManager.kt`, `JioExoPlayerFactory.kt`, `theme/Jtv.kt`, `server/src/*`, CI workflows, README. `origin` is `https://github.com/rohan3004/RCX-TV.git`.

Terminology: **Dev A** = rebrand/security/performance (non-UI). **Dev B** = UI/UX redesign. **M0..M5** = merge points (section 0.3).

---

## 0. Work streams, file ownership, merge points

### 0.1 Ownership (a file has exactly one owner after M0)

| Area | Owner | Paths (under `android/app/src/main/` unless stated) |
|---|---|---|
| Build, CI, release | A | `android/app/build.gradle.kts`, `android/build.gradle.kts`, `settings.gradle.kts`, `gradle/libs.versions.toml`, `gradle.properties`, `proguard-rules.pro`, `android/baselineprofile/**`, `android/release-beta.sh`, `.github/**` |
| Manifest, XML configs | A | `AndroidManifest.xml`, `res/xml/*` (backup, data extraction, new `network_security_config.xml`, `file_paths.xml`, `locales_config.xml`) |
| Application, boot, activity shell | A | `RcxApplication.kt` (was `JioTvApplication.kt`), `AutoStart.kt`, `MainActivity.kt` (window flags, refresh rate, edge-to-edge only; `setContent` body is a one-line call into B's `RcxApp()`) |
| Data, sync, crash, i18n, non-UI player | A | `data/**`, `sync/**`, `crash/**`, `i18n/**`, `player/**` (engine files: factory, load control, audio, error policy, new `PlaybackEngine.kt`, `ZapController.kt`, `DrmSource.kt`) |
| Security strings | A | new `res/values/strings_security.xml` and `res/values-hi/strings_security.xml` (A never edits the other string files after M0) |
| Server and web | A | `server/**` including `server/web/**`, `lite/**`, `docker-*`, `stack.yml`, `Caddyfile` |
| Repo docs | A | `README.md`, `NOTICE`, `PROJECT_CONTEXT.md`, `android/developer_guide.md`, `third_party/**`, `screenshot/**` (file renames), `docs/` except this file's UI section |
| Theme and design system | B | `theme/**` (becomes `RcxTheme`, `RcxColors`, `RcxType`, `RcxDimens`, `RcxMotion`), `res/font/**`, `res/values/themes.xml`, `res/drawable*`, `res/mipmap*` (visual assets) |
| All screens and focus | B | `ui/**` (`main`, `guide`, `search`, `settings`, `setup`, `login`, `components`, `player` visuals), `Navigation.kt`, `NavigationKeys.kt`, `ui/main/MainViewModel.kt` |
| UI strings | B | `res/values/strings.xml`, `strings_account.xml`, `strings_home.xml`, `strings_player.xml`, `strings_search.xml`, `strings_settings.xml` and the `values-hi` twins |
| Tests | follow code | `app/src/test/**` mirrors the owner of the class under test. `StringsTranslationTest` belongs to B. |

Shared contract files (changes need a one-line note in the PR to the other dev, nothing more): `data/SettingsManager.kt` flows consumed by B; `ui/main/MainViewModel.kt` consumes A's repositories. Rule: **B never edits `data/`, `sync/`, `crash/`, `player/` engine files; A never edits `ui/`, `theme/`, UI strings.** If B needs a new persisted setting or repository method, B opens a request ("add `Flow<Boolean> reduceMotion`"), A adds it in a small PR within one working day, B rebases. B may build against a stub interface in `ui/` meanwhile.

### 0.2 The three cross-cutting hazards, resolved up front

1. **Package rename touches every file** (about 100 main and 29 test files). It cannot run in parallel with UI work. It is done once, mechanically, by A as M0, and B does not start editing code until M0 lands.
2. **`Jtv*` symbols are used across UI** (`JtvClickable`, `JtvButton` in 24 files, `Jtv.colors` about 95 uses). The symbol rename (`Jtv*` -> `Rcx*`) is part of M0 as a pure find-and-replace so that B starts from a clean base.
3. **`"jtv"` setup-mode literal appears in 5 UI files** (`TvPlayerScreen.kt:746,751,772,1577`, `SettingsScreen.kt:363,369`, `MainViewModel.kt:223`, `Navigation.kt:339,349`, `ServerSetupScreen.kt:119,127`). M0 introduces `data/SetupMode.kt` (`SetupMode.CODE`, `SERVER`, `PHONE`, `isServerBacked(mode)`) and swaps the literals. Afterwards UI code never contains a mode string.

### 0.3 Merge points and order

| Merge | Content | Who | Gate |
|---|---|---|---|
| **M0** (day 1-2, blocks everyone) | Mechanical rebrand: source package, `Jtv*`->`Rcx*` symbols, theme/class/res names, `SetupMode`, string text "JTV"->"RCX-TV", ProGuard package, baseline-profile regeneration deferred. `applicationId` stays `com.fenyx.jtv` (see 1.2). | A | `:app:testDebugUnitTest`, `:app:assembleDebug`, install-over-old test, app launches and plays one channel |
| M1 (week 1) | A: security S1-S4 (Keystore storage, NSC/cleartext policy, backup, update integrity) and server compat aliases. B: tokens, fonts, `RcxTheme`, focus primitives (`RcxCard`, `RcxFocus`), tab bar shell, no screen redesigned yet. | A then B (disjoint) | both test suites green |
| M2 (week 2-3) | B: Home, Live TV, Search, Settings, Setup screens on new primitives. A: performance P1-P4 (startup, Coil, load control, `PlaybackEngine`). | parallel | M1 gate plus macrobenchmark numbers recorded |
| M3 (week 3-4) | B: split `TvPlayerScreen` and new player overlay. A: `ZapController`, `DrmSource` consumed by B's split. **Single owner of `TvPlayerScreen.kt` is B**, A only ships the new files before B starts the split. | A first (2 days), then B | DRM channel plays, zap benchmark |
| M4 (week 4) | A: server rename release, web UI text, Docker/CI rename, README. B: web UI restyle is out of scope (see 6). | A | server `npm test`, docker build |
| M5 | Release candidate: baseline profile regenerated on final code, `applicationId` decision executed (1.2), QA pass of section 5. | A + QA | Definition of Done |

---

## 1. Rebrand map

### 1.1 Names that change

| Current | New | Where | Notes |
|---|---|---|---|
| Kotlin package `com.fenyx.jtv` | `com.rcx.tv` | `android/app/src/{main,test}/java/com/fenyx/jtv/**` (move to `java/com/rcx/tv/**`), `namespace` in `build.gradle.kts:18`, imports, `proguard-rules.pro` (every `com.fenyx.jtv.**` line, plus the header comment) | Namespace is independent of `applicationId`; safe. Do with IDE "Move package" or `git mv` + `sed`, then compile. |
| `applicationId = "com.fenyx.jtv"` | **`com.rcx.tv` at M5, owner decision** | `build.gradle.kts:20` | Breaks upgrade-in-place. See 1.2. |
| `JioTvApplication` | `RcxApplication` | class, `android:name` in manifest, `ImageLoaderFactory` | |
| `Theme.JioTVGoTV`, `JioTVGoTVTheme` | `Theme.Rcx`, `RcxTheme` | `res/values/themes.xml`, manifest `android:theme`, `theme/Theme.kt` | |
| `theme/Jtv.kt`, `JtvColors`, `JtvDark`, `JtvLight`, `JtvFonts`, `Jtv.colors/.form/.isTv`, `JtvSurface`, `JtvDarkOnly`, `LocalJtvColors` | `Rcx.kt`, `RcxColors`, `RcxDark`, `RcxLight`, `RcxFonts`, `Rcx.*`, `RcxSurface`, `RcxDarkOnly`, `LocalRcxColors` | `theme/**`, all call sites | Pure rename at M0. B restructures contents later. |
| `ui/components/JtvComponents.kt`, `JtvClickable`, `JtvButton`, `SPL`-style test names | `RcxComponents.kt`, `RcxClickable`, `RcxButton` | `ui/components`, 24 call sites | |
| `app_name` = "JTV" | "RCX-TV" | `res/values/strings.xml:4`, `values-hi` if present | Launcher label length: "RCX-TV" fits the banner. |
| `settings_method_jtv`, string text "JTV" | `settings_method_code`, "RCX-TV" | `strings_settings.xml` (en/hi), `strings_account.xml`, `strings_player.xml` | M0 only. B owns them afterwards. |
| Setup mode value `"jtv"` | `"code"` (`SetupMode.CODE`) | `SettingsManager` key `setup_mode` | Read-migrate: stored `"jtv"` is read as `CODE` and rewritten once. Never write `"jtv"` again. |
| `JTV_SERVER_URLS`, "jtv mode" comments | `ACCESS_CODE_SERVER_URLS` (list becomes empty or user-configured, see S6) | `data/ServerClient.kt:39-58` | |
| `jioExoPlayerFactory` file `JioExoPlayerFactory.kt` | `RcxPlayerFactory.kt` | `player/` | It builds the app's player, not a Jio object. |
| NSD type `_jtv-server._tcp` | `_rcx-server._tcp` | `data/ServerDiscovery.kt:35`, `server/src/discovery.ts` | Dual-advertise/dual-browse for one release (1.3). |
| NSD type `_jtv._tcp` (LAN sync) | `_rcx._tcp` | `sync/LanSync.kt:53,71` | Same dual approach. |
| Multicast lock tag `jtv-server-scan` | `rcx-server-scan` | `ServerDiscovery.kt:109` | Internal. |
| Discovery path `GET /jtv-server` and JSON field `"app":"jtv-server"` | path `/rcx-server`, `"app":"rcx-server"` | `server/src/server.ts:74`, `server/src/discovery.ts:12-43`, `ServerDiscovery.kt:45,89`, tests `ServerDiscoveryTest.kt` | Keep serving old path and accept old `app` value (1.3). |
| Env `JTV_SERVER_TOKEN` | `RCX_SERVER_TOKEN` | `server/src/config.ts:56`, `store/settings.ts:9`, `.env.example:15`, README | Accept both; old one logs a deprecation line. |
| npm name `jtv-server` | `rcx-server` | `server/package.json:2`, lockfiles, `server/web/package.json` | |
| TLS cert CN `jtv-server` | `rcx-server` | `server/src/https.ts:20` | Cert regenerates; browsers need re-trust once. Mention in release notes. |
| Docker image `ghcr.io/f-e-n-y-x/jiotv-server` | `ghcr.io/rohan3004/rcx-server` | `server/stack.yml`, `server/docker-compose.yml:10`, `server/README.md`, README:180, `.github/workflows/docker-server.yml` | Publish the old tag as well for one release (a copy) so `docker pull` on existing stacks keeps working. |
| Container/service `jtv-server`, volumes `jtv-data` | `rcx-server`, `rcx-data` | compose, stack, Caddyfile (`reverse_proxy jtv-server:29180`), README | Renaming the volume orphans existing data. **Keep the `jtv-data` volume name in docs for existing users** and use `rcx-data` for new installs; add one migration note. |
| GitHub URLs `F-e-n-y-x/JioTV-AndroidTV-` | `rohan3004/RCX-TV` | `data/AppUpdateManager.kt:20-21`, README (about 15 places), `server/README.md:73`, `NOTICE`, `.github/FUNDING.yml`, badges | Also change the `User-Agent` `JTV-AndroidTV/<ver>` at `AppUpdateManager.kt:86` to `RCX-TV/<ver>`. Branch refs `v2-lab` in README:186,204 become `main`. |
| APK name `JTV-v*.apk`, artifact `jtv-release-apk` | `RCX-TV-v*.apk`, `rcx-release-apk` | `.github/workflows/build-apk.yml:60-76`, README:95-96, `AppUpdateManager` asset matcher | Update checker must match **both** `JTV-*` and `RCX-TV-*` asset names so old installs find new releases. |
| Gradle property `jtvLabApkDir` | `rcxApkDir` | `build.gradle.kts:167-169` | Per-machine file `~/.gradle/gradle.properties` needs one manual edit. |
| SharedPreferences file `jtv_app_locale` | `rcx_app_locale` | `i18n/AppLocale.kt:28` | Read old file once, copy value, delete old. |
| Fonts `jtv_anek_*.ttf` | see 4.2 (`rcx_text_*.ttf`) | `res/font`, `theme/Jtv.kt:75-79`, `third_party/fonts/**` | |
| Backup JSON `"app":"JTV"` | write `"RCX-TV"`; accept both on import | `data/FavoritesBackup.kt:33` (and the importer) | File names `jtv-favorites*.json` -> `rcx-favorites*.json`; importer ignores the name. |
| `screenshot/jtv-mark.svg`, `jtv-support-upi.svg` | `rcx-mark.svg`; **remove the UPI image/ID** unless Rohan supplies his own | README:3,399-404, `.github/FUNDING.yml` | The README currently advertises the previous owner's UPI ID `ayushsoni2911@okaxis` and GitHub sponsors page. This must not ship in a rebranded fork. Owner decision, default is remove. |
| README, NOTICE, web UI text, `server/web/index.html` title, `server/web/src/{App,Player,api}.tsx` strings, `lite/` (Go) strings and `lite/openwrt` install URLs | RCX-TV | A | `NOTICE` must **keep** the original copyright line (Apache-2.0 attribution) and add RCX-TV's. Check `LICENSE` terms before removing any attribution. |

### 1.2 Package and `applicationId`: recommendation and procedure

Two different things:
- **Kotlin package/namespace** (`com.fenyx.jtv` -> `com.rcx.tv`): invisible to users, safe, do it at M0.
- **`applicationId`**: a new id is a *different app* to Android. No in-place upgrade, no DataStore carry-over, the old app stays installed, and Android will not let the new app read the old app's private data.

Recommendation: **ship M0-M4 with `applicationId = "com.fenyx.jtv"`** so existing beta testers upgrade in place and keep login/favourites/playlists. Decide at M5:

- Option 1 (recommended if the user base is only the owner and a few testers): switch to `com.rcx.tv` for the first public "RCX-TV" release. Procedure: (a) last `com.fenyx.jtv` build adds "Export everything" (favourites, playlists, categories, remote mapping, server URL, **not** Jio tokens) via the existing `FavoritesBackup` JSON, plus a banner "RCX-TV has moved, install the new app" pointing to the release; (b) new app imports the file on first run and requires a fresh login; (c) the updater in the old app offers the new APK (asset name `RCX-TV-*`) as an ordinary update; the user then uninstalls the old one. Tell Fire TV users to sideload through Downloader.
- Option 2: keep `com.fenyx.jtv` permanently as a legacy id. Zero migration risk, but the id shows in Fire OS app settings and adb logs. Acceptable, and the lowest risk choice.

Safest mechanical procedure for the namespace rename (M0):
1. Clean tree on `rcx-redesign`; `./gradlew :app:testDebugUnitTest` green first, to have a baseline.
2. `git mv` the directories `main/java/com/fenyx/jtv` and `test/java/com/fenyx/jtv` to `com/rcx/tv` in one commit with no content changes (keeps history).
3. In a second commit, replace `com.fenyx.jtv` -> `com.rcx.tv` in `*.kt`, `*.kts`, `*.pro`, `*.xml`. Replace `Jtv`->`Rcx` identifiers per the table. Do **not** touch the string `applicationId`.
4. Keep `applicationId = "com.fenyx.jtv"` explicitly in `defaultConfig`. `${applicationId}.fileprovider` in the manifest follows it. Any code that builds a name from `context.packageName` is fine; any code with a literal `"com.fenyx.jtv"` (grep `"com\.fenyx`) must switch to `context.packageName` or `BuildConfig`-free equivalent.
5. Delete `android/app/src/release/generated/baselineProfiles/*.txt` (they reference `Lcom/fenyx/jtv/...` and silently stop helping after the rename). Regenerate at M5 (3.1). Commit the regenerated files.
6. `proguard-rules.pro`: update all `-keep` lines, including the four `@Serializable` Navigation3 keys (`Main`, `Settings`, `Login`, `Player`). A wrong package here already crashed a release once (comment at top of the file). Verify with a **release** build launch, not only debug.
7. Navigation3 saves serialized keys; after the rename a saved state from the old package fails to deserialize. Wrap restore in a try/catch that falls back to Main (A adds nothing, B owns `Navigation.kt`; B does this at M1).

### 1.3 Compatibility matrix (what could break old app <-> new server and the reverse)

| Surface | Old app + new server | New app + old server | Mitigation |
|---|---|---|---|
| `GET /jtv-server` | works | app must probe `/rcx-server` then `/jtv-server` | Server serves both for at least 2 releases. App probes new first, falls back (`ServerDiscovery.probe`). Accept JSON `app` of `rcx-server` or `jtv-server`. |
| mDNS `_jtv-server._tcp` | old app finds new server only if server still advertises it | new app browses both types | Server advertises both. App browses both, dedupes by host:port. |
| LAN sync `_jtv._tcp` | old and new devices must see each other | same | Advertise both, browse both for one release. Sync REST routes and TXT keys (`id,name,kind,ver`) do not change. |
| `/api/credentials`, `/api/refresh`, `/api/reports`, `/api/tv/favorites`, `/playlist.m3u`, `/epg.xml` | unchanged | unchanged | **No path renames** for API paths that do not contain "jtv". Third-party players (TiviMate, Kodi) depend on `/playlist.m3u` and `/epg.xml`. |
| `JTV_SERVER_TOKEN` env | n/a | n/a | Accept both env names. |
| DataStore `settings` file and its keys (`default_language`, `playlists`, `epg_url` ...) | | | **No key contains "jtv". Do not rename keys or the DataStore name.** Only value `setup_mode="jtv"` migrates (table above). |
| Update checker | old app looks at `F-e-n-y-x/JioTV-AndroidTV-` | | The old repo is not Rohan's, so old installs can never be reached by an update. They need a manual install. Say so in the README. |

### 1.4 Must NOT change (external Jio / Zee protocol, third-party identity)

Do not rename, "clean up", or add a scan exclusion for these; they are the allow-list used by the DoD grep (section 5.3).
- Hostnames: `jiotvapi.media.jio.com` (OTP send/verify, `server/src/jio/auth.ts:16,49`), `jiotvapi.cdn.jio.com`, `tv.media.jio.com`, `jiotv.data.cdn.jio.com`, `jiotv.catchup.cdn.jio.com`, `jiotvmblive.cdn.jio.com` and every other `*.jio.com`/`*.cdn.jio.com` host in `JioApiClient.kt`, `ChannelSources.kt`, `Catchup.kt`, `server/src/jio/*`, `lite/jio.go`. Zee hosts and cookie names in `ZeeRepository.kt` and `server/src/jio/extraChannels.ts`.
- Request headers and values: `ssoToken`, `Accesstoken`, `crmid`, `uniqueId`, `deviceId`, `usergroup`, `os`, `devicetype`, `versionCode`, `appkey`, `lbcookie`, `x-api-key`, the exact header **casing** (the reason `JioApiClient` uses `HttpURLConnection`), and `__hdnea__` token parameter handling in `StreamUrlCache`/`server/src/jio/hdnea.ts`.
- User-agent strings the Jio API requires: the forced `okhttp/4.12.0` in `Net.kt` and the server's spoofed `okhttp` UA (`server/src/jio/http.ts`). The app's own `AppUpdateManager` UA is ours and does change.
- JSON field names in Jio/Zee responses and requests (`result`, `data`, `channel_id`, `channel_name`, `logoUrl`, `isCatchupAvailable`, `ssoToken`, ...), and `@Serializable` names used for those payloads.
- Class names that describe Jio itself: `JioApiClient`, `JioClock`, `JioLoadErrorHandlingPolicy`, `ZeeRepository`, `ZeeChannel`, `ChannelSources`. These are accurate (they talk to Jio) and renaming only adds risk. Allow-list them. (`JioExoPlayerFactory` is renamed because it is our player.)
- Widevine/ClearKey constants, `jwk:` license-URL scheme, M3U attributes (`tvg-id`, `tvg-logo`, `group-title`, `catchup*`, `#KODIPROP`).
- Third-party package names, licenses, `LICENSE` text, `NOTICE` original attribution, the Anek font licence texts in `third_party/fonts/`.
- Library/Gradle coordinates (`androidx.tv:tv-material`, etc.).

---

## 2. Security plan (severity order)

Legend: **NOW** = safe, no behaviour change a user would notice, Dev A does it. **DECIDE** = needs Rohan.

| # | Severity | Finding (evidence) | Fix | Status |
|---|---|---|---|---|
| S1 | Critical | Jio `ssoToken`, `authToken`, refresh token, mobile number, `crmid`, server access code are stored in plain DataStore (`data/SettingsManager.kt`). Backup rules already exclude `datastore/`, so the exposure is root/adb and bad firmware. | Encrypt secret values with an AES-256-GCM key in Android Keystore. Add `data/SecretBox.kt` (`interface SecretCipher { encrypt(plain): String; decrypt(blob): String }`, impl `KeystoreSecretCipher`, alias `rcx_settings_v1`, random 12-byte IV, output `v1:<base64 iv>:<base64 ct>`). `SettingsManager` encrypts on write and decrypts on read **only for the secret keys** (list them in one `SECRET_KEYS` set) so all other flows stay unchanged. Migration: first read of a secret key that lacks the `v1:` prefix is treated as legacy plaintext, re-written encrypted, and counted. Failure mode: if Keystore throws (some Fire OS 6/7 builds lose keys after factory-reset/restore), catch, clear the secret keys and send the user to sign-in. **Never** fall back to storing plaintext. Add `SecretCipher` fake for unit tests (`SecretBoxTest`: round trip, tamper detection, legacy migration, keystore failure -> signed-out). Note `SettingsManager` already has a corruption handler that resets to defaults; reuse that path. | NOW |
| S2 | High | `usesCleartextTraffic="true"` globally (`AndroidManifest.xml`); the access code is sent as `Authorization: Bearer` over `http://` to LAN and to hardcoded `192.168.10.10` (`ServerClient.kt:39-42`). | Android's network security config **cannot express CIDR ranges**, only domain names, so "private ranges only" must be enforced in code. Plan: (1) add `res/xml/network_security_config.xml` with `base-config cleartextTrafficPermitted="false"` and `<domain-config cleartextTrafficPermitted="true">` for `localhost`, `127.0.0.1`, `10.0.2.2` and `*.local`; (2) the LAN server IPs the user enters or discovery finds are not hostnames, so those hosts need cleartext: add `data/NetPolicy.kt` with `isPrivateHost(host)` (RFC1918 `10/8`, `172.16/12`, `192.168/16`, link-local `169.254/16`, `fc00::/7`, `.local`, `localhost`) and an OkHttp interceptor plus a `HttpURLConnection` helper that **rejects `http://` to any host that is not private** with a clear `UserFacingException`; (3) because (1) would block LAN IPs, set `android:networkSecurityConfig` with `cleartextTrafficPermitted="true"` as base **only until step 2 covers every call site** (`ServerClient`, `ServerDiscovery`, `SyncClient`, `PlaylistWebSetup`, `CrashReports`, `JioApiClient`, `ZeeRepository`, `AppUpdateManager`, `EpgRepository`, Coil, ExoPlayer via `Net.client`). Order: ship the code policy first (NOW), flip the manifest flag after (NOW, after a LAN regression pass). Exception that needs a decision: user IPTV playlists (`Playlist.kt`, Xtream) often use public `http://` hosts; allow per playlist with an explicit toggle "Allow unencrypted stream" (default off for newly added ones, existing playlists migrate to on to avoid breaking them). | NOW (code policy), DECIDE (playlist default) |
| S3 | High | Self-update installs a downloaded APK with no integrity check (`AppUpdateManager.kt`; no digest/signature code found). | After download and before `ACTION_VIEW`/installer: (a) require `https` asset URL on `github.com`/`objects.githubusercontent.com`; (b) verify SHA-256 against `RCX-TV-v*.apk.sha256` published as a release asset by CI (add to `build-apk.yml`); (c) `PackageManager.getPackageArchiveInfo(path, GET_SIGNING_CERTIFICATES)` and require the signing certificate digest to equal the installed app's (`signingInfo.apkContentsSigners`), refuse otherwise; (d) show version and size in the prompt. Android also refuses an update signed with a different key, so (c) mainly prevents a misleading prompt. Unit test the pure parts (digest compare, asset-name match). | NOW |
| S4 | High | Hardcoded third-party server and LAN IP in `ServerClient.kt:39-42` (`192.168.10.10`, `https://jtv.ayushsoni.eu.org`): a third party's host receives the user's access code. Also in `candidateUrls("jtv", ...)`. | Remove the list. "Access code" mode uses discovered servers (`ServerDiscovery.lastFound`) and a user-entered URL only. If Rohan runs a public server, put its URL behind a Gradle property `rcxDefaultServerUrl` (empty by default), not in source. Existing users with mode `jtv` and no discovered server see the existing "couldn't reach server" path plus a "Enter server address" action (B adds UI, A supplies the `Flow`). | NOW (removal), DECIDE (is there an RCX-hosted server?) |
| S5 | High | Server `GET /api/credentials` returns Jio tokens to anyone when TV auth is disabled (`server/src/api/routes.ts:202`, `requireServerToken`). | Server: refuse to start with `/api/credentials` enabled and no access code unless `ALLOW_OPEN_CREDENTIALS=1`; setup wizard creates a first access code by default; `/api/credentials` returns 401 when no code is configured. Add tests in `server/test/hardening.test.ts`. App already always sends a code in "server"/"code" modes; verify before shipping. This changes behaviour for people running open servers, so announce it. | DECIDE (breaking for open setups) then NOW |
| S6 | High | Access code in URL paths: `/dash/:code/:key/*` and the license POST (`server/src/api/playlist.ts:279`) leak into Caddy/Docker/proxy logs and the Referer. | Server: issue **short-lived stream tokens** (HMAC of `code+channel+expiry`, 6 h) for `/dash`, `/live`, `/seg`, `/playlist.m3u` entries instead of the raw code. Keep accepting raw code paths for one release (third-party players cache M3U), log-redact `/dash/*/` segment via `util/redact.ts`. Add a Caddy `log` filter note to `server/README.md`. | DECIDE (M3U consumers are affected) |
| S7 | Medium | Jio tokens stored plaintext in SQLite on the server; `MASTER_KEY` only gates the dashboard (`server/src/store/db.ts`, `config.ts:60`). | Encrypt token columns with AES-256-GCM using a key derived (HKDF) from `MASTER_KEY` if set, else from a random key file `DATA_DIR/.key` (mode 0600). Read path accepts plaintext and re-encrypts. Document that losing the key forces re-login. | NOW (key file variant), DECIDE (require `MASTER_KEY`) |
| S8 | Medium | `server/.env.example:20` contains `# MASTER_KEY=291100`, a real-looking default people copy. Also port mismatch (`.env.example` says 8080, Dockerfile/compose use 29180). | Replace with `MASTER_KEY=` plus a comment "generate with `openssl rand -hex 24`". Server refuses `MASTER_KEY` shorter than 12 chars or equal to the old sample. Align port docs. | NOW |
| S9 | Medium | `BootReceiver` is `exported="true"` (`AndroidManifest.xml`). | `BOOT_COMPLETED` and `QUICKBOOT_POWERON` are system broadcasts; the receiver must be exported on API < 34 to receive them? No: protected broadcasts from the system are delivered to non-exported receivers that declare the action. On modern Android keep `exported="false"` and test on a Fire TV (some vendor `QUICKBOOT_POWERON` senders are non-system apps and would stop working). Add a guard in `onReceive`: ignore intents whose `action` is not in the allow-list. Test on Fire OS 7 and 8 hardware before flipping to false. | NOW (action guard), DECIDE after device test (flip flag) |
| S10 | Medium | `SYSTEM_ALERT_WINDOW` (`AndroidManifest.xml`) is only used for "Open when TV starts" on Android 10+ (comment in manifest, `AutoStart.kt`, `WakeWatchService`). Fire OS has no "Display over other apps" UI on many versions, so the permission is often unusable. | Keep the feature, but make the permission request lazy (ask only when the user enables the setting) and hide the setting on devices where `Settings.canDrawOverlays` cannot be granted (`resolveActivity(ACTION_MANAGE_OVERLAY_PERMISSION)==null`). If Rohan does not care about auto-start, removing the permission, `BootReceiver` and `WakeWatchService` is the biggest attack-surface cut (`FOREGROUND_SERVICE_SPECIAL_USE` also needs Play-style justification). | DECIDE |
| S11 | Medium | `allowBackup="true"`. Rules exclude `datastore/` but not `files/crash/`, `files/channels*` cache, `shared_prefs/`. | Set `allowBackup="false"` (Fire TV has no useful Auto Backup anyway) and keep both XML files with `<exclude>` for `datastore/`, `files/crash/`, `shared_prefs/` as defence in depth. | NOW |
| S12 | Medium | Debug builds sign with the **release** key when `keystore.properties` exists (`build.gradle.kts` debug block). A debuggable APK signed with the release key can be used to replace production installs. | Remove `signingConfig = release` from `debug`. Use the default debug key. Document in `developer_guide.md`. CI is unaffected (uses release job). | NOW |
| S13 | Low | Logging. `Redact.kt` exists; check that `Log.*` call sites that print URLs or headers go through it (`ServerClient`, `JioApiClient`, `CrashReports`), including Xtream playlist URLs (recent fix 99433d4). | Add a lint-style unit test `LogRedactionTest` that feeds fixtures (hdnea URL, Bearer, `ssoToken`, mobile number, Xtream `username=&password=`) through `Redact.scrub`. Strip `Log.d/v` in release via R8 (`-assumenosideeffects class android.util.Log { d(...); v(...); }`). Server: confirm `util/redact.ts` covers `/dash/<code>/`. | NOW |
| S14 | Low | `LanSync`/`MiniHttpServer` (raw `ServerSocket`) and `PlaylistWebSetup` (`:8765`) are plain HTTP on the LAN. Pairing key is a bearer token. | Acceptable for a home LAN given private-peer filter, 4-digit code with 5 attempts, 2 min TTL. Improve: bind only to the Wi-Fi interface address, run the sync server only while the Devices screen or sync is enabled, add unit tests for `MiniHttpServer` limits (8 KB headers, 64 KB body, 8 conns). | NOW (tests, bind), DECIDE (encrypt with the shared key) |
| S15 | Low | `largeHeap="true"`, `REQUEST_INSTALL_PACKAGES` kept for update. | See P8. Keep install permission only while update feature exists. | n/a |
| S16 | Info | Terms-of-service/legal exposure of unofficial Jio/Zee APIs. | Owner awareness, see section 6. | DECIDE |

Server dependency hygiene (NOW): `npm audit --omit=dev` in CI, pin Node 22 image digest, run container with read-only root FS where possible (`docker-compose.yml`: `read_only: true`, `tmpfs: /tmp`, volume only for `/app/data`).

---

## 3. Performance plan for Fire TV

Target devices: Fire TV Stick Lite (1 GB RAM, Cortex-A53, Mali-G31, Fire OS 7/API 28, 60 Hz only) and Stick 4K (1.5 GB, Fire OS 7). Treat Stick Lite as the reference device. Compose cost is dominated by recomposition and overdraw there; Jio streams are 720p/1080p H.264 so decode is cheap.

### 3.1 Startup
- **Baseline and startup profiles**: `android/baselineprofile` module and `profileinstaller` already exist. After M0 the committed profiles under `app/src/release/generated/baselineProfiles/` are stale (old class names). Regenerate on a rooted/emulated API 30 device with `./gradlew :app:generateReleaseBaselineProfile`, **after** B's screens settle (M5), and add a CI step that fails if `baseline-prof.txt` contains `Lcom/fenyx/jtv`. Journeys to record: cold start -> Home, open a channel, zap 5 times, open Guide, open Search, open Settings. Include `startup-prof.txt` for dex layout.
- **`RcxApplication.onCreate` (today)**: `CrashReports.install`, delayed crash upload, `AppLocale.applyToApp`, `TokenRefreshScheduler.schedule`, `LanSync.init`, `Net.warmUp()`. Keep `CrashReports.install` (must be first) and `AppLocale`. Move `TokenRefreshScheduler.schedule` and `LanSync.init` after first frame (post from `MainActivity` using `Choreographer.postFrameCallback` or `window.decorView.post` then `Dispatchers.Default`). `Net.warmUp()` stays on its thread but starts after `LanSync`-free path; keep it because it speeds the first zap.
- **DataStore**: `SettingsManager(context)` is constructed in several places (e.g. `JioTvApplication.kt` crash-upload block creates another instance). Two instances of the same DataStore file crash (`IllegalStateException: multiple DataStores active`) or, with `preferencesDataStore` delegate, are safe only as a singleton. Make `SettingsManager` a process singleton (`SettingsManager.get(context)`), and prefetch the first snapshot in `Application.onCreate` on `Dispatchers.IO` (`data.first()`), so `MainActivity` does not block on the disk.
- Splash: `windowBackground` is already `#0D1117` (no white flash). After the redesign set it to `RcxColors.bg` in `themes.xml` and use `androidx.core:core-splashscreen` with the RCX mark; keep the exit animation off.
- Dex/R8: `isMinifyEnabled` and `isShrinkResources` already on. Add `-repackageclasses ''`, `-allowaccessmodification`, remove unused `localeFilters` (keep `en`,`hi`). Check `./gradlew :app:analyzeReleaseBundle`/APK Analyzer: target **APK < 25 MB**; drop `lite/`-only assets; subset fonts (4.2).
- Avoid initialising the Widevine/MediaDrm stack, Coil, and ExoPlayer before first frame. `ImageLoaderFactory` is already lazy.
- Lazy `UiText`/`AppLocale` work stays off the main thread.

### 3.2 Compose (Dev B primarily, A reviews numbers)
- Compose compiler reports on in CI (`-P plugin:androidx.compose.compiler.plugins.kotlin:reportsDestination=...`). Strong skipping is the default on the current compiler; still make UI models `@Immutable` (`Channel`, `EpgProgram`, shelf row models) or expose `kotlinx.collections.immutable` lists. `Channel` is a data class holding `List`s; wrap in `@Immutable` or use `ImmutableList` on the ViewModel boundary.
- Every `LazyRow/LazyColumn/LazyVerticalGrid` item gets `key = { it.id }` and `contentType = { "channelCard" }`. Review `ui/main/ChannelGrid.kt`, `HomeParts.kt`, `MainScreen.kt`, `ui/guide/GuideScreen.kt`, `ui/search/SearchScreen.kt`, `BrowsePanel.kt`.
- Defer state reads: pass lambdas (`{ progress }`) into modifiers; read animated values only inside `graphicsLayer {}` and `drawBehind {}`. Focus scale/alpha must never trigger recomposition of the card content.
- `collectAsStateWithLifecycle()` instead of `collectAsState()`; derive `derivedStateOf` for "is focused row" decisions; no `remember { mutableStateListOf }` filled per frame in the player.
- **Player screen**: `TvPlayerScreen.kt` (2248 lines) holds player state in local `remember` and has DRM setup in `LaunchedEffect/DisposableEffect`. Plan in section 4.7 and tasks B-8/A-9: split into `PlayerHost` (owns `ExoPlayer`, no UI), `PlayerSurface` (an `AndroidView` of `PlayerView` that never recomposes), `PlayerOverlay` (controls, strap, info), `ChannelBrowserPanel`, `PlayerKeyHandler`. The 1 Hz/clock/progress ticks live in leaf composables (`ProgressBar`, `ClockText`) that read `State` from a `Flow`, so a progress tick recomposes ~1 node. Overlay visibility is a single `Boolean` read in `AnimatedVisibility`/`graphicsLayer alpha`.
- Remove `androidx.compose.material3` use (only `CircularProgressIndicator`): replace with a tiny custom `RcxSpinner` (rotating arc in `drawBehind` with `rememberInfiniteTransition`). Drops a dependency and avoids mixing two themes. Check `app/build.gradle.kts` dependencies for `material3` and remove if no longer imported (`./gradlew :app:dependencies | grep material3`).
- Keep `tv-material` only where it provides focus-aware surfaces (`Surface`, `Card`, `ImmersiveList` is **not** used); the new design system wraps them in `RcxCard` so screens never import `androidx.tv.material3` directly (enforced by a unit/lint check, 5.4).
- Navigation: `Navigation.kt` is a state-driven `when`; fine for few screens, but ensure screen composables receive stable inputs and that leaving a screen does not keep its `LazyListState` alive (`rememberSaveable` for scroll positions only).

### 3.3 Images (Coil 2.7, intentionally 2.x)
- Always specify `.size(w,h)` equal to the on-screen px (already done in `ui/components/JtvComponents.kt:199` and `MainScreen.kt:769`). Make one function `rcxImageRequest(url, widthDp, heightDp)` in `ui/components` and ban raw `AsyncImage(model = url)` (grep check).
- Cards: 16:9 thumbnails at **480x270** px max for 1080p UI; logos at 160 px. Use `Bitmap.Config.RGB_565` where opaque (already enabled globally via `allowRgb565`; hero art keeps ARGB_8888 for gradients).
- Cache sizing by RAM class: `ActivityManager.isLowRamDevice` or `memoryClass <= 128` -> memory cache **16 MB**, disk 48 MB; otherwise 40 MB / 64 MB (today fixed 40 MB in `RcxApplication.newImageLoader`). Keep `crossfade(false)` for grid cards; hero uses a 150 ms alpha fade.
- Prefetch the next row's first 6 images with `imageLoader.enqueue` while idle.
- Remove duplicated `crossfade(120)` in `MainScreen.kt:769` for consistency (B).

### 3.4 ExoPlayer and fast channel zap (Dev A engine, B consumes)
Current: one `DefaultLoadControl` with `bufferForPlaybackMs=600`, back buffer 8 s, min buffer `max(15 s, max/2)`, max buffer 15-180 s (`JioExoPlayerFactory.kt:120-143`); a `StreamUrlCache` (6 entries, `take` once) and `Net.warmUp()`; zap timing log exists.
Plan:
1. **Reuse one `ExoPlayer` instance** across channels: `player.setMediaItem(item, /*resetPosition*/ true); prepare()` instead of release/create. A new `player/PlaybackEngine.kt` owns lifecycle (create lazily, release on `ON_STOP`/PiP exit, rebuild if `onPlayerError` with `ERROR_CODE_DECODER_INIT_FAILED`). Keep one `MediaDrm` session when the next channel uses the same license host/`drmScheme` (set `DefaultDrmSessionManager` with `setMultiSession(false)` and `setPlayClearSamplesWithoutKeys(true)` for DASH->HLS switches).
2. **Pre-resolve neighbours**: when the user focuses a channel or presses CH+/CH-, resolve the stream URL for the next and previous channel in the background (`StreamUrlCache` already holds 6; add a `prefetch(channelId)` that respects token expiry and the `hdnea` window) and warm the TLS connection (`Net.warmUp(host)`) to the CDN host.
3. **Don't pre-buffer media for neighbours on low-RAM** (second player = 2 decoders; Stick Lite has one hardware H.264 decoder session budget in practice). Instead pre-buffer the *manifest and first segment* into the OkHttp cache for the likely next channel only (`HEAD`/ranged GET), cheap and safe.
4. Load control: default max buffer 30 s on `isLowRamDevice` (user setting stays, `playback_buffer_sec`), `setTargetBufferBytes(24 MB)` low RAM / 48 MB otherwise, keep `prioritizeTimeOverSizeThresholds(true)`. Keep `bufferForPlaybackMs` 600 but test 400 on wired devices; accept change only if rebuffer count per hour does not increase (3.8).
5. Track selection: start at a fixed initial bitrate (`DefaultBandwidthMeter` `setInitialBitrateEstimate` from the last session per network type) to avoid ramp-up from lowest quality; the quality-lock behaviour (min==max) stays because it avoids DRM renegotiation.
6. Zap black-frame: keep last frame until first new frame (`PlayerView.setShutterBackgroundColor(TRANSPARENT)` plus `setKeepContentOnPlayerReset(true)`) and cross-fade the channel banner only.
7. Decoder: honour `hardware_decoder` setting; for API < 30 prefer `MediaCodec` async mode (`DefaultRenderersFactory.forceEnableMediaCodecAsynchronousQueueing()`), enable `experimentalSetEnableMediaCodecVideoRendererPrewarming(true)` where the Media3 version supports it. Verify tunneling stays opt-in (known Fire OS audio-sync bugs).
8. Audio: `DialogueAudioProcessor` allocates per buffer? Check it reuses buffers (`AudioProcessor.replaceOutputBuffer`), and is bypassed (not inserted) when `voice_boost==0`. Profile with Perfetto during playback; target < 2 % of one core.

### 3.5 Build/R8
- Keep `proguard-android-optimize.txt`, add `-assumenosideeffects` for `Log.d/v` (S13), keep rules limited to the four Navigation3 keys, `@Serializable` companions and `Channel`. Remove blanket `-keep class com.rcx.tv.data.Channel { *; }` if serialization is by hand (org.json) - verify by removing and running tests plus a release smoke run.
- `android.enableR8.fullMode=true` (default in AGP 8+); `android.nonTransitiveRClass=true` already.
- `org.gradle.parallel=true`, `org.gradle.configuration-cache=true` attempt (currently false) for dev speed; not a runtime item.
- Verify AGP 9.5.3 / Kotlin 2.4.0 / compileSdk 37.1 actually resolve in CI before building anything else (PROJECT_CONTEXT flags these as unusual). If `./gradlew :app:assembleDebug` fails to resolve at M0 baseline, stop and tell the owner.

### 3.6 Frame pacing, 60 vs 120 Hz
Reality check: no Fire TV stick or Cube outputs 120 Hz UI; they output 24/30/50/60 Hz (Fire TV 4K Max Gen 2 and Cube list 120 Hz in spec but Fire OS exposes it inconsistently). Plan for a **solid 60 fps**, and be 120 Hz-ready:
- In `MainActivity` (Dev A): on API 30+, `window.attributes.preferredDisplayModeId` is API 23; use `display.supportedModes`, pick the highest refresh among modes matching current resolution **only when** `Display.getSupportedModes().any { it.refreshRate >= 90 }`, behind a setting `smooth_ui` default on.
- Video: on API 30+ `ExoPlayer.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)` (Media3 default) and `Surface.setFrameRate(rate, FRAME_RATE_COMPATIBILITY_FIXED_SOURCE, CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS)` by Media3's `VideoFrameReleaseHelper`; for live Indian channels (25/50 fps) avoid a visible mode switch (black flash): never use `ALWAYS`. Fire OS "Match original frame rate" system setting wins; do not fight it.
- Compose: avoid `animateContentSize`, shadow layers, `Modifier.blur` below API 31. Animate only `graphicsLayer` (translation, scale, alpha). Set `android:hardwareAccelerated="true"` (already). Keep screen overdraw < 2x (debug GPU overdraw overlay).
- Use `JankStats` (androidx.metrics) in debug and macrobenchmark builds to log janky frame percentage.

### 3.7 Memory limits for low-RAM sticks
- Remove `android:largeHeap="true"` after measuring; on 1 GB devices it increases GC pause length and the system may kill the app sooner. Replace with caps: Coil 16 MB, OkHttp cache 10 MB, EPG parsed lazily (see below), ExoPlayer `targetBufferBytes`.
- EPG: `EpgRepository` downloads and parses XMLTV. Parse streaming (`XmlPullParser`) and keep only the next 24 h and channels the user can see; store parsed programs as compact arrays, not objects per programme, if the heap dump shows > 15 MB. Never hold the raw XML in memory.
- `ZeeRepository` and channel list: keep one parsed list, no duplicate `JSONObject` trees.
- `onTrimMemory(TRIM_MEMORY_RUNNING_LOW/CRITICAL)` in `RcxApplication`: clear Coil memory cache, `StreamUrlCache`, EPG detail cache. Test with `adb shell am send-trim-memory com.fenyx.jtv RUNNING_CRITICAL`.
- Hero video previews are **not** used (a second decoder); hero is a still image.

### 3.8 Measurable targets and how to measure
Reference device: Fire TV Stick Lite (also Stick 4K). Measure on release (R8, baseline profile installed), Wi-Fi 5 GHz, after reboot. Take median of 10 runs.

| Metric | Target | Tool / command |
|---|---|---|
| Cold start to first Home frame | <= 1.8 s Lite, <= 1.2 s 4K (baseline today: record at M0) | `adb shell am start -W -n <pkg>/.MainActivity`, `TotalTime`; Macrobenchmark `StartupTimingMetric` in `android/baselineprofile` |
| Time to channel list visible (cached) | <= 500 ms after first frame | Macrobenchmark custom `TraceSectionMetric("home_ready")`, `Trace.beginSection` in A/B code |
| Zap (key press -> first video frame), warm, same network | median <= 700 ms, p90 <= 1.2 s | existing zap timing log (drmKeys/ready/firstFrame in `TvPlayerScreen` AnalyticsListener, move to `ZapController`); expose via debug overlay |
| Zap with DRM (DASH Widevine) | median <= 1.5 s | same |
| Frame time while scrolling Home/Guide | p95 <= 16.6 ms, janky frames <= 3 % | `JankStats`, `adb shell dumpsys gfxinfo <pkg> framestats`, Macrobenchmark `FrameTimingMetric` |
| Focus-move latency (D-pad to scaled card) | <= 2 frames (33 ms) | Perfetto trace, `Choreographer` frame markers |
| Memory PSS while playing | <= 260 MB Lite, no OOM kill in 4 h soak | `adb shell dumpsys meminfo <pkg>`, 4 h soak with channel zap every 30 s via `adb shell input keyevent` loop |
| Rebuffer events | <= 1 per hour on a stable link | ExoPlayer `AnalyticsListener.onPlaybackStateChanged` counter, written to the debug log |
| APK size | <= 25 MB | APK Analyzer in CI (`ls -l`) |
| Idle CPU after 60 s | < 3 % | `adb shell top -n 1 -p $(pidof <pkg>)` |

Add `android/baselineprofile` macrobenchmarks `StartupBenchmark`, `ScrollBenchmark`, `ZapBenchmark` and record numbers in `docs/PERF_BASELINE.md` (Dev A) at M0 (before) and M5 (after).

---

## 4. Apple-TV-style design system (Dev B)

### 4.1 Principles
Content first, minimal chrome, one focus affordance (lift + scale + soft highlight), generous spacing, large type, dark by default (TV), quiet motion. Everything must work with D-pad only and survive 1080p at 60 fps on the Stick Lite. Phone/tablet form factors (`FormFactor`) keep working; they inherit tokens but not the Home layout (phone keeps bottom tabs and the existing player variants `PhonePlayer`, `TabletPlayer`, `MiniPlayer`, `Pip`; restyle them with the same tokens, no new layouts).

### 4.2 Typography
- Replace Anek Latin with **Inter** (SIL OFL 1.1, closest open match to SF Pro). Keep **Anek Devanagari** glyphs for Hindi because Inter has no Devanagari and the app ships `hi`. `third_party/fonts/build_devanagari.py` already merges Latin+Devanagari per weight; change its input Latin face to Inter static weights and output `rcx_text_regular|medium|semibold|bold.ttf`; keep `rcx_num_bold.ttf` (Inter Display, tabular figures) for clocks and channel numbers instead of Anek wide. Subset Latin to Basic Latin + Latin-1 + punctuation with `pyftsubset` to keep each file < 150 KB. Add `third_party/fonts/OFL-Inter.txt` and update `NOTICE`.
- Do not use variable fonts: Compose variable-font support needs API 26+ and minSdk is 24.
- Scale (sp, TV 1080p; phone x0.8):

| Token | Size / line | Weight | Use |
|---|---|---|---|
| `display` | 56 / 64 | Bold | Hero title |
| `title1` | 40 / 48 | Bold | Screen title |
| `title2` | 30 / 38 | SemiBold | Shelf header |
| `title3` | 24 / 32 | SemiBold | Card title (focused), dialog title |
| `headline` | 22 / 28 | SemiBold | Settings row title |
| `body` | 20 / 28 | Regular | Descriptions |
| `callout` | 18 / 24 | Medium | Metadata chips |
| `caption` | 15 / 20 | Medium | EPG time, hints, tab labels |
| `numeric` | 28 / 32 | Bold, tabular | Channel numbers, clock |
Letter spacing: -0.3 sp on `display/title1`, +0.2 sp on `caption`. Text min size 15 sp for 10-foot reading, never below.

### 4.3 Colour tokens (`RcxColors`, dark default; light kept for phone)
| Token | Dark | Light | Use |
|---|---|---|---|
| `bg` | `#000000`-ish `#0B0B0D` | `#F5F5F7` | Window and screen background (set as `windowBackground`) |
| `bgElevated` | `#1C1C1E` | `#FFFFFF` | Cards at rest, panels |
| `bgElevated2` | `#2C2C2E` | `#E8E8ED` | Pressed, selected row |
| `glass` | `#1C1C1E` @ 72 % alpha | `#FFFFFF` @ 78 % | Translucent panels (see 4.8) |
| `textPrimary` | `#F5F5F7` | `#1D1D1F` | |
| `textSecondary` | `#A1A1A6` | `#6E6E73` | |
| `textTertiary` | `#6E6E73` | `#8E8E93` | |
| `accent` | default `#0A84FF` (system blue); user accents keep existing `ACCENTS` list in `theme/Jtv.kt` | | Tab underline, progress, toggles. Orange `#F0A12E` (today's brand) becomes one of the user accents |
| `live` | `#FF453A` | `#D70015` | LIVE badge, record dots |
| `success` | `#32D74B` | `#248A3D` | |
| `focusHighlight` | white @ 14 % | black @ 6 % | Specular overlay (4.5) |
| `scrimTop/Bottom` | black 0.6 -> 0 | | Hero/player gradient |
Contrast: body text on `bgElevated` >= 7:1, secondary >= 4.5:1. Keep `RcxColors` as an immutable class provided via `staticCompositionLocalOf` as today.

### 4.4 Spacing, shapes, elevation
- 8 dp grid: `s1=4, s2=8, s3=12, s4=16, s5=24, s6=32, s7=48, s8=64`. Screen safe margins: **48 dp horizontal, 27 dp vertical** (5 % overscan rule) on TV.
- Radii: card `16`, hero/large panel `24`, chip/pill `999`, button `12`, thumbnail inside card `12`, dialog `24`.
- Elevation is faked: no `shadow()` modifier (CPU/GPU expensive on Mali-G31). Use a pre-rendered radial gradient drawable `drawable/rcx_card_shadow.xml` (9-patch-like nine-slice via `Image` with `ContentScale.FillBounds`) shown only on the focused card at alpha 0 -> 0.45.
- Card sizes (1080p): landscape card 320x180 (16:9), poster 200x300, channel tile 224x126 with logo 96 px, hero 1824x560 (full width minus margins). Row gap 24 dp, shelf vertical gap 40 dp.

### 4.5 Focus effect (single implementation in `ui/components/RcxFocus.kt`)
- Scale to **1.08** (cards), **1.04** (large panels, hero), 1.12 (tab bar item text). Center pivot; use `graphicsLayer { scaleX = s; scaleY = s }` reading an `Animatable`/`animateFloatAsState` inside the lambda.
- Lift: translationY **-6 dp** plus the shadow gradient fade-in (alpha), no `Modifier.shadow`.
- Specular highlight: a diagonal linear gradient (top-left white 18 % -> transparent at 60 %) drawn with `drawWithContent` over the focused card; parallax: the image inside the card translates by up to ±4 dp opposite the focus direction (`onPreviewKeyEvent` gives DPAD direction; animate `translationX/Y` of the image layer, 120 ms).
- No borders on cards. Where a border is required for accessibility (text fields, buttons on busy backgrounds) use a 2 dp inner ring in `textPrimary` at 80 % alpha, only on focus.
- Unfocused neighbours dim to 0.72 alpha only inside the same shelf and only for Home hero rows (skip on Guide to avoid per-cell alpha cost).
- `RcxCard(onClick, focusRequester, content)` is the only focusable card primitive. Wraps `androidx.tv.material3.Surface`/`Card` with `ClickableSurfaceDefaults.scale(focusedScale = 1.08f)` replaced by our own layer so that scale/alpha stays on the render thread.
- Focus restoration: `FocusRequester` per shelf kept in `rememberSaveable`d index; returning from Player restores the last focused card (`MainScreen` today re-requests focus; keep). Use `focusGroup()` per shelf, `focusProperties { enter = ... }` to enter at the last focused child. D-pad key repeat: cap scroll animation (`animateScrollToItem` replaced by `scrollToItem` while key repeat is held) to avoid queued animations.

### 4.6 Motion spec (transform and alpha only)
| Interaction | Duration | Easing |
|---|---|---|
| Focus in/out (scale, lift) | 140 ms in, 110 ms out | `CubicBezierEasing(0.2, 0.0, 0.0, 1.0)` (decelerate) |
| Image parallax | 120 ms | linear-out-slow-in |
| Shelf horizontal scroll | spring `stiffness=Spring.StiffnessMediumLow, dampingRatio=0.9` | |
| Screen change | alpha 0->1 + translationY 16 dp -> 0, 220 ms | emphasized decelerate |
| Tab change | underline translationX 180 ms; content cross-fade 160 ms | |
| Hero change (focused card -> hero art) | cross-fade 250 ms, 400 ms debounce | |
| Player overlay show | alpha 140 ms + translationY 12 dp -> 0; hide 120 ms after 4 s idle | |
| Dialog | scale 0.96 -> 1 + alpha, 180 ms | |
`RcxMotion` object holds these constants and a `reduceMotion` flag (system `Settings.Global.ANIMATOR_DURATION_SCALE == 0` or the new `reduce_motion` setting) that sets all durations to 0 and disables parallax. No animation of size, padding, layout or blur radius.

### 4.7 Screen layouts

**Global shell** (`ui/main/RcxShell.kt`): top tab bar, centred, height 72 dp, tabs `Home | Live TV | Guide | Search | Settings` (text `caption` 15 sp -> uppercase off, `headline` when focused), small RCX-TV mark at left, clock and profile/sync status at right. The bar is transparent over content with a top gradient scrim; it hides (translationY -72, 180 ms) while the user scrolls a shelf deeper than row 1 and returns on D-pad Up. Tabs take focus only from row 1 on Up. Back from content to tabs then to exit-confirm.

**Home**
- Hero (top 52 % of screen, 1824x560): backdrop image of the focused/featured channel's current programme (EPG image if present, else channel art), left-aligned block: LIVE badge, channel logo 56 px, title `display`, programme time + progress bar, two buttons (`Watch` primary filled accent, `More info` secondary glass). Bottom scrim gradient into `bg`.
- Shelves below (`LazyColumn` of `LazyRow`, `key`/`contentType` set): **Continue Watching** (last 10 channels, from `WatchNext`-style data), **Favourites**, **Live Now** (by category: News, Movies, Entertainment, Sports, Kids, Music, Regional, custom playlists), **Recently Added Playlists**. Row header `title2`. Cards 320x180 with logo, programme title (`title3` when focused, `callout` unfocused) and a 3 dp progress bar at the card bottom.
- Focus: first launch focuses the hero's primary button; hero updates 400 ms after focus settles on a card (debounced `snapshotFlow` in the ViewModel).
- `MainViewModel` exposes `HomeUiState(hero, shelves: ImmutableList<Shelf>)`; B writes it from existing `StateFlow`s (favourites, categories, EPG). Existing `ui/main/GridLogic.kt`/`PlayIndex.kt` keep their tested pure logic.

**Live TV** (replaces `MainScreen` channel grid): category chips row (pills) on top, grid of channel tiles 4-6 columns by width, tile = logo on `bgElevated` with channel number (`numeric`) and now-playing line. Number-entry channel switching, favourites editing (`FavoritesEditing.kt`) and long-press actions stay. Long-press/Menu opens a bottom sheet (glass).

**Guide** (`ui/guide/GuideScreen.kt`, 1030 lines): keep the data logic; restyle as a time grid: left fixed channel column 220 dp (logo + number), 30-minute slots, row height 72 dp, current programme cell filled `bgElevated2` with accent progress edge, focused cell uses 1.04 scale (**not** 1.08 on a dense grid) plus detail panel at the top (title, time, description, `Watch`/`Catch-up`). Virtualise both axes; do not compose off-screen cells.

**Search** (`ui/search/SearchScreen.kt`): left 40 % on-screen keyboard (4x9 grid, 56 dp keys, voice key if `RECOGNIZE_SPEECH` resolves), right 60 % results shelf grid with live counts; empty state shows "Trending channels" shelf. Debounce 250 ms; filter logic in `ShowSearch.kt` stays.

**Settings** (`ui/settings/*`): two-pane. Left glass sidebar (360 dp) with sections (Account & Server, Playback, Channels & Categories, Languages, Playlists, Devices & Sync, Remote Buttons, Appearance, About). Right pane shows rows (72 dp, `headline` + secondary `body`, trailing value or toggle). One focus style: row highlight `bgElevated2` + 1.02 scale. Sub-UIs (`CategoriesUi`, `ChannelLanguagesUi`, `DevicesUi`, `FavoritesBackupUi`, `PlaylistsUi`, `RemoteButtonsUi`, `DeviceChooser`) become panes, not new full screens, so Back always returns one level. Add Appearance: accent, theme mode, reduce motion.

**Setup / Login** (`ui/setup/SetupScreen.kt`, `ServerSetupScreen.kt`, `ui/login/LoginScreen.kt`): full-bleed dark with a soft radial gradient of the accent at 8 % alpha; centred 720 dp glass card. Setup chooser = three large option cards (Sign in with Jio number / Use my server or access code / Playlist only). OTP entry uses one large numeric field with 6 slots. Errors appear inline under the field in `live` colour, never as toast-only.

**Player overlay** (`ui/player/*`): full-bleed video; on OK/Up show bottom "strap" (glass bar, 148 dp): channel logo and number, programme title/time/progress, quick actions (Audio/Subtitles, Quality, Aspect, Favourite, Catch-up, Refresh). Up again opens the in-player browser panel (right-hand 520 dp glass panel with the channel list, `BrowsePanel.kt`). Zap banner (CH+/CH-): small top-left card 320x72 that fades after 2 s. Error state: centred glass card with retry. Remote key mapping (`RemoteKeyHook.kt`, `data/RemoteKeys.kt`) and number entry are unchanged. PiP and `MiniPlayer` keep logic, restyle only.

### 4.8 Blur strategy
- Fire OS < 12 (API < 31) has no `RenderEffect`; `Modifier.blur` is unavailable or a CPU fallback, so **don't use real blur on TV by default**.
- Tier 1 (all devices, default): "glass" = `glass` colour (72 % alpha) + 1 dp top inner highlight line (white 8 %) + vertical gradient scrim behind it. Looks translucent because the video/art shows through. Zero extra render passes.
- Tier 2 (hero/Setup/Settings backgrounds): **pre-blurred assets**. Generate the blurred backdrop once per image: Coil `Transformation` (downscale to 1/8 -> stack-blur -> cache by key) on `Dispatchers.Default`, memory cached; used only for one full-screen backdrop per screen, never per card.
- Tier 3 (API >= 31 and not `isLowRamDevice` and `renderEffectEnabled` flag): `RenderEffect.createBlurEffect(24f, 24f, CLAMP)` on **one** panel at a time (player browse panel, settings sidebar). Feature-flag in `RcxTheme` (`LocalGlassStyle = Flat | PreBlurred | RenderEffect`), chosen once at start from device capability, overridable by a hidden developer toggle.

### 4.9 Implementation notes
- Tokens live in `theme/RcxTokens.kt`; composition locals `LocalRcxColors`, `LocalRcxType`, `LocalRcxMotion`, `LocalGlassStyle`. Screens read tokens only through `Rcx.colors`, `Rcx.type`, `Rcx.space`. No hex colours or `.sp` literals in `ui/**` (lint check, 5.4).
- Replace the Android `Theme.Rcx` window background with `bg`; status/navigation bars not applicable on TV; for phone use edge-to-edge.
- Hindi: verify Devanagari line height (Anek Devanagari needs +10 % line height); `RcxType` provides `lineHeight` per script via `LocalAppLocale`.
- Accessibility: all focusable items have `contentDescription`/semantics; contrast per 4.3; TalkBack on Fire TV works with the focus order, check once.

---

## 5. Phased task list, acceptance criteria, Definition of Done

Effort: S <= 0.5 d, M 1-2 d, L 3-5 d. Dependencies in brackets.

### Phase 0: baseline (A, then both)
| ID | Task | Owner | Accept when |
|---|---|---|---|
| T0.1 | Record baseline: `git status` clean, `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug` and `cd server && npm ci && npm test` results saved in `docs/BASELINE.md`; startup/zap numbers per 3.8 on a Fire TV (or note "not measured") | A (S) | File committed, failures (if any) listed, nothing fixed silently |
| T0.2 | Check AGP/Kotlin/compileSdk versions resolve (3.5) | A (S) | Debug build succeeds on a clean machine or an issue is raised to the owner |

### Phase 1: M0 mechanical rebrand (A, blocks B)
| ID | Task | Accept when |
|---|---|---|
| A-1 | Package move and rename to `com.rcx.tv`, keep `applicationId` (1.2) [T0.1] | Tests and `assembleDebug` pass; `grep -rn "com.fenyx" android/app/src` empty except the `applicationId` line |
| A-2 | `Jtv*`->`Rcx*` symbols, `JioTvApplication`->`RcxApplication`, theme names, `JioExoPlayerFactory`->`RcxPlayerFactory`, string text "JTV"->"RCX-TV" in all `strings*.xml`/`themes.xml` [A-1] | Release build launches (R8 keeps navigation keys), Hindi translation test passes |
| A-3 | `data/SetupMode.kt` with read-migration `"jtv"`->`"code"`, replace literals in the 5 UI files [A-2] | Unit test `SetupModeTest` (legacy value mapped, rewritten once); sign-in via code still works on a device that had `"jtv"` stored |
| A-4 | Delete stale baseline profiles; `proguard-rules.pro` update [A-1] | Release APK installs and starts; no `Lcom/fenyx/jtv` left under `src/release/generated` |

**M0 merged. B starts code work here.**

### Phase 2: foundation (parallel)
| ID | Task | Owner | Accept when |
|---|---|---|---|
| A-5 | `SecretBox` + `SettingsManager` encryption + legacy migration (S1) [A-3] | A (L) | `SecretBoxTest` green; on a device with old plaintext login the user stays logged in after upgrade and `run-as <pkg> cat files/datastore/settings.preferences_pb | strings | grep -i token` shows no plaintext token |
| A-6 | `NetPolicy` + interceptor, manifest `networkSecurityConfig`, remove hardcoded URLs, `allowBackup=false`, debug signing fix, BootReceiver action guard (S2, S4, S9, S11, S12) [A-3] | A (M) | `NetPolicyTest` (private/public hosts, IPv6, `.local`); LAN server connect, discovery, sync, playlist (`https`) all still work; `http://` to a public host is rejected with a readable message; manifest has no global cleartext |
| A-7 | Updater integrity + new repo URLs + asset name matching + CI `.sha256` (S3, 1.1) [A-3] | A (M) | Unit tests for digest and asset matcher; manual: tampered APK refused, correct APK installs |
| A-8 | Compat aliases: discovery `/rcx-server` + `/jtv-server`, mDNS dual advertise/browse, `RCX_SERVER_TOKEN`, `AppLocale` pref migration (1.3) | A (M) | `ServerDiscoveryTest` updated with both names; server test for both paths; old app (previous APK) still finds a new server |
| B-1 | Fonts (Inter + Anek Devanagari merge), `RcxTokens` (colour, type, space, radii, motion), `RcxTheme`, `themes.xml`, launcher/banner assets [M0] | B (M) | Hindi and English render, APK size delta < 1 MB, tokens documented in `theme/` KDoc |
| B-2 | `RcxFocus`, `RcxCard`, `RcxButton`, `RcxChip`, `RcxSpinner` (drop `material3` use), `rcxImageRequest` [B-1] | B (M) | Preview screen shows focus on card; recomposition count of a focused card = 0 (Layout Inspector); `material3` import count 0 |
| B-3 | Top tab bar shell + `Navigation.kt` state restore guard (1.2 step 7) [B-2] | B (M) | All five tabs reachable by D-pad, Back behaviour documented and tested; old saved nav state does not crash |
| A-9 | `PlaybackEngine`, `ZapController`, `DrmSource`, load-control tuning, trim-memory hooks (3.4, 3.7) [A-5] | A (L) | Unit tests for DRM source building (Widevine, ClearKey `jwk:`, none) and prefetch logic; zap numbers recorded; **no edits to `ui/player/TvPlayerScreen.kt`** |
| A-10 | Startup deferral + `SettingsManager` singleton + Coil RAM tiers + R8 tweaks (3.1-3.3, 3.5) | A (M) | Cold start improves or equals baseline on the reference device; `adb` memory trim test passes |

**M1 merge** after A-5..A-8 and B-1..B-3.

### Phase 3: screens (B), engine integration, server (A)
| ID | Task | Owner | Accept when |
|---|---|---|---|
| B-4 | Home: hero + shelves, `HomeUiState` in `MainViewModel` [B-3, A-10] | B (L) | Section 4.7 layout; `LazyRow` items have keys/contentType; focus restoration after returning from the player; janky frames <= 3 % |
| B-5 | Live TV grid + categories + favourites editing + number entry restyle [B-4] | B (L) | Existing `GridLogicTest`, `PlayIndexTest` pass; long-press actions work |
| B-6 | Guide restyle [B-2] | B (L) | Time grid scrolls at 60 fps; Watch and Catch-up buttons work |
| B-7 | Search, Settings (two-pane + sub-UIs), Setup/Login restyle [B-2] | B (L) | Every Settings row reachable by remote; Setup flows complete for phone OTP, server, code |
| B-8 | Split `TvPlayerScreen.kt` into `PlayerHost`, `PlayerSurface`, `PlayerOverlay`, `ChannelBrowserPanel`, `PlayerKeyHandler`, using A-9 APIs; new overlay visuals [A-9, B-4] | B (L) | No file in `ui/player` > 600 lines; zap and DRM timings not worse than A-9 baseline; PiP, MiniPlayer, phone/tablet player still work |
| A-11 | Server: security S5-S8, rename (`rcx-server`), `.env.example`, Docker/compose/stack/Caddy, `server/web` text, CI workflows, README rename, `lite/` text [A-8] | A (L) | `cd server && npm ci && npm test` and `npm run typecheck` pass; web `npm run build` passes; `docker build` ok; old-path compatibility tests added |
| A-12 | `RcxApplication` hygiene: `CancellationException` rethrow in `ServerClient`, `LogRedactionTest`, `MiniHttpServer` limits test (S13, S14) | A (M) | New tests green |

**M2/M3 merges** when B-4..B-8 and A-9..A-12 are done.

### Phase 4: release candidate (A + QA)
| ID | Task | Owner | Accept when |
|---|---|---|---|
| A-13 | Regenerate baseline profile; macrobenchmarks; `docs/PERF_BASELINE.md` before/after [B-8] | A (M) | Targets in 3.8 met or deviations documented |
| A-14 | Decide and execute `applicationId` (1.2) and PR/release notes | A + owner (M) | Release asset names and updater logic match |
| QA-1 | Run the manual scenarios below on at least Fire TV Stick Lite and one Android TV/emulator | QA | Checklist signed |

### 5.1 Definition of Done (automatable)
1. `cd android && ./gradlew :app:testDebugUnitTest` passes.
2. `cd android && ./gradlew :app:assembleDebug :app:assembleRelease` pass (release with debug-key fallback is fine in CI without `keystore.properties`).
3. `cd android && ./gradlew :app:lintDebug` passes (existing fatal MissingTranslation/ExtraTranslation/StringFormat rules, plus the new checks in 5.4).
4. `cd server && npm ci && npm test && npm run typecheck && npm run build` pass; `cd server/web && npm ci && npm run typecheck && npm run build` pass.
5. Brand scan: `scripts/check-brand.sh` (A adds it, 5.3) exits 0.
6. `docs/PERF_BASELINE.md` shows the 3.8 targets met on the reference device or accepted deviations signed by the owner.
7. No new `Log` of secrets; `LogRedactionTest` green; `SecretBoxTest` green.

### 5.2 Manual functional scenarios (QA)
Run on a fresh install and on an **upgrade from the current beta APK** (data kept):
1. Upgrade in place: still signed in, favourites, playlists, categories, remote mapping, language, accent are intact.
2. Phone-OTP login with a Jio number (logout, login, relaunch).
3. Server mode: enter URL + access code; code mode: discovery finds a server on the LAN (new and old server versions); wrong code gives a clear error.
4. Channel list loads (Jio + Zee + custom M3U + Xtream playlist), categories, language grouping, hide-not-in-plan.
5. Play: clear HLS channel, DRM DASH channel (Widevine), Zee channel, catch-up programme, ClearKey `jwk:` playlist entry. Zap 20 times with CH+/CH-, number entry, and back to previous channel.
6. Player: audio/subtitle tracks, quality, aspect ratio, voice boost, refresh stream, PiP (phone), MiniPlayer, remote key mapping, resume last channel at start.
7. Guide: scroll across time, select a programme, catch-up, EPG source change (XMLTV URL).
8. Search: typing, voice (if available), results play.
9. Favourites: add/remove/reorder, backup export, import (old `"app":"JTV"` file and new one), LAN sync between two devices (also old<->new app).
10. Settings: every row; theme dark/light/system; language en/hi (check Hindi text clipping); Devices pairing; playlist web setup at `:8765`.
11. Self-update: detects a newer release, verifies checksum, installs; tampered file refused.
12. Crash reports: force a crash, relaunch, report is written and uploaded to the server (`/api/reports`), contents contain no tokens.
13. Auto-start on boot and after wake (if S10 keeps it) and the overlay permission flow.
14. Network cases: server unreachable, Wi-Fi drop during playback (recovery), token expiry (auto refresh), airplane mode.
15. Memory soak: 4 h playback with zapping on Stick Lite without being killed.
16. Server: web dashboard login, setup wizard, `/playlist.m3u` and `/epg.xml` in TiviMate or VLC, HTTPS 8443 DRM in browser, old `/jtv-server` path still answers.

### 5.3 Brand scan rules (`scripts/check-brand.sh`, added by A in A-2)
`git ls-files` excluding `lite/` binaries, lockfiles and `docs/ARCHITECTURE_PLAN.md`, `docs/BASELINE.md`, `CHANGELOG`/release notes; case-insensitive search for `jtv`, `jiotv`, `jio tv`, `fenyx`, `f-e-n-y-x`, `ayushsoni`. Allow-list (regexes, one per line in `scripts/brand-allow.txt`):
- `jiotv[a-z.-]*\.jio\.com`, `jiotvapi`, `jiotvmblive`, `\.cdn\.jio\.com` (Jio hostnames, 1.4)
- `Jio(ApiClient|Clock|LoadErrorHandlingPolicy)`, `ZeeRepository` (class names for Jio/Zee protocol)
- `okhttp/4\.12\.0` (not matched by the scan, listed for completeness)
- legacy compatibility, each with a one-line comment in code: `"jtv"` in `SetupMode` migration, `/jtv-server`, `_jtv-server._tcp`, `_jtv._tcp`, `JTV_SERVER_TOKEN`, `jtv_app_locale` (old prefs), `JTV-v` (old asset names), `"app":"JTV"` (old backup files)
- `applicationId = "com.fenyx.jtv"` until A-14, and `NOTICE`/`LICENSE` original-attribution lines
- `third_party/fonts/**` licence files for Anek.
Anything else fails the scan.

### 5.4 Extra lint/test guards (cheap, prevent regressions)
- A unit test (`ArchitectureRulesTest`, JVM, regex over `src/main`) fails if `ui/**` contains `Color(0x`, `.sp` literals outside `theme/`, `androidx.compose.material3`, raw `AsyncImage(model`, or `Modifier.blur(`/`shadow(` on TV paths.
- Same test fails if `data/**` contains `http://` literals other than documented private/loopback examples, or `Log.` with `token`.
- `StringsTranslationTest` stays green (en/hi parity).

---

## 6. Risks and open questions for the owner

### Decisions needed
1. **`applicationId`**: change to `com.rcx.tv` (fresh install, import file, old app orphaned) or keep `com.fenyx.jtv` forever (1.2)? Default plan: keep until M5.
2. **Legal/ToS**: the app and server use reverse-engineered Jio and Zee APIs with a spoofed `okhttp` UA and scraped cookies. Publishing a rebranded build of this is a legal exposure for Rohan personally (takedown, DMCA, account bans for users). Also verify the upstream licence (`LICENSE`, `NOTICE`, Apache-2.0 per notice) permits the rebrand and what attribution is required.
3. **Donations/FUNDING/UPI**: current README, `.github/FUNDING.yml` and `screenshot/jtv-support-upi.svg` point at the original author's payment ID. Replace with Rohan's own or remove (default: remove).
4. **Hosted server**: does RCX-TV operate a public server (replacing `https://jtv.ayushsoni.eu.org`)? If not, "access code" mode only works with a user-run or LAN server (S4).
5. **Breaking server behaviour**: refuse open `/api/credentials` (S5), short-lived stream tokens replacing codes in URLs (S6), required `MASTER_KEY` length (S8). OK to break existing open setups with a release note?
6. **Boot/auto-start**: keep `BootReceiver`, `WakeWatchService`, `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE_SPECIAL_USE`, or drop the feature (S9, S10)?
7. **Phone and tablet UI**: tvOS-style redesign targets TV. Do phones/tablets just inherit tokens (plan) or are they dropped from scope?
8. **Web dashboard restyle**: `server/web` gets text rebrand only in this plan. Restyle to match the tvOS look is extra (Tailwind, about 3-5 d). Include?
9. **Languages**: en + hi only. Anek Devanagari is retained for Hindi; other Indian-language UIs are out of scope.
10. **Unencrypted user playlists** (`http://` stream hosts): default allow for existing playlists, off for new (S2). Agree?
11. **Fire OS target floor**: `minSdk 24` stays (Fire OS 6+ at API 25/28). Fire OS 5 (API 22, Fire TV 1st gen/Stick 1st gen) is not supported today and stays unsupported.

### Risks
| Risk | Impact | Mitigation |
|---|---|---|
| Rename touches ~130 files; R8 strips renamed `@Serializable` keys (happened before) | Release crash at launch | M0 gate includes a release-build launch; keep ProGuard `-keep` rules in the same commit as the package move |
| Keystore failures on some Fire OS builds (keys invalidated, slow first use ~100-300 ms on Lite) | User silently logged out; startup delay | Lazy key creation off main thread, fail to "sign in again" not to plaintext, first-read prefetch (3.1) |
| `Net` policy blocks a legitimate http source (IPTV hosts, `ZeeRepository`, EPG URLs) | "Channels disappeared" regressions | Per-source opt-in (S2), a QA scenario per source type, a clear error message naming the blocked host |
| Real blur or large shadows on Mali-G31 | Frame drops, thermal throttling on sticks | Tiered glass (4.8), no `shadow()`, perf gates in 3.8 |
| 120 Hz expectation | No current Fire TV UI runs 120 Hz | Communicate: goal is stable 60 fps, 120 Hz opportunistic (3.6) |
| Splitting `TvPlayerScreen.kt` (2248 lines, untested, DRM in effects) | Playback regressions (DRM, zap, PiP) | A-9 extracts logic first with unit tests; B-8 only moves UI; no behaviour changes in the same PR; QA scenarios 5-6 mandatory |
| Parallel work conflicts on `SettingsManager`, strings, `MainViewModel` | Merge pain | Ownership table, request-and-rebase rule (0.1), A's new strings in separate files |
| Old and new app/server versions mixed on one LAN | Discovery/sync failure | Dual advertise/browse for one release (1.3) with tests |
| Upstream breaks Jio/Zee APIs (unofficial) | Channels stop working independent of this work | Keep protocol code untouched during the rebrand (1.4); contract tests in `server/test` stay green |
| Unusual toolchain versions (AGP 9.5.3, Kotlin 2.4.0, compileSdk 37.1, Compose BOM 2026.12.00) | CI/build fails on a clean machine | T0.2 verification before anything else |
| Hindi rendering with a different Latin base (Inter) | Baseline/line-height mismatch | QA scenario 10; per-script line-height in `RcxType` |
| No UI/ViewModel tests exist | Redesign regressions go unseen | Add JVM tests for new `HomeUiState` building and focus-restoration logic; manual scenarios remain the gate |
| Self-update after `applicationId` change | Old installs cannot auto-update | Old app release with a "moved" banner (1.2 Option 1) |

### What is safe to start immediately (no owner input)
T0.1, T0.2, A-1..A-4, A-5, A-6 (code policy; keep manifest flag until LAN passes), A-7, A-8, A-10, B-1, B-2 (after M0). Wait for the owner: S5, S6, S9 flag flip, S10, applicationId, FUNDING/UPI content, hosted server URL.
