# RCX - Live TV+ : Developer Guide

How the Android TV app is built and how its parts fit together. It is written for people (and assistants) who
maintain it, including when Jio's APIs or IPTV mechanics change. The server and the Go variant have their own
READMEs (`server/README.md`, `lite/README.md`).

## 0. Target devices and manifest

TV only: Fire TV, Android TV, Google TV. `AndroidManifest.xml`:
- requires `android.software.leanback`, marks `touchscreen` as not required, locks `MainActivity` to
  `sensorLandscape`;
- exposes only the `LEANBACK_LAUNCHER` category (no `LAUNCHER`, so no icon on phones);
- declares no Picture-in-Picture support;
- `allowBackup="false"`, with `backup_rules.xml` and `data_extraction_rules.xml` excluding the DataStore and
  crash reports anyway;
- `network_security_config.xml` trusts system CAs only (debug adds user CAs). It still permits cleartext at the
  base level. The real rule is in code (`data/NetPolicy.kt`, section 8).

`minSdk = 24` (Fire OS 6 and later), `targetSdk = 36`. Fire OS 5 (API 22) is unsupported. Launch from the shell
with `adb shell am start -n com.rcx.tv/.MainActivity`.

## 1. Project layout

Package and applicationId: `com.rcx.tv`. Kotlin, Jetpack Compose with `androidx.tv:tv-material`, Media3
(ExoPlayer), Navigation 3, DataStore, OkHttp, Coil 2.x. No DI framework: singletons are Kotlin `object`s or
classes built from a `Context`.

Gradle modules (`android/settings.gradle.kts`): `:app` and `:baselineprofile` (a `com.android.test` Macrobenchmark
module). Versions live in `gradle/libs.versions.toml`; `versionName` and `versionCode` are in
`app/build.gradle.kts`.

Source under `app/src/main/java/com/rcx/tv/`:

| Path | Contents |
|---|---|
| `MainActivity.kt`, `RcxApplication.kt` | Entry point; application setup (crash handler, locale, token scheduler, LAN sync, Coil image loader sized by `LoadTuning`). |
| `Navigation.kt`, `NavigationKeys.kt` | Navigation 3 back stack (`Home` root, `Player`, ...), setup/login gate, tab switching, autoplay of the last channel. |
| `ui/main` | `RcxShell` (left rail), `HomeScreen`/`HomeFeed`/`HomeModel`/`HomeParts`, `MainScreen` (Live Channels), `ChannelGrid`, `ChannelNumberPad`, `PrimaryFocus`, `ShellLogic`, `MainViewModel`. |
| `ui/components` | `CategoryColumn` (shared), `PageHeader`, `RcxCard`, `RcxComponents`, `RcxImage`. |
| `ui/guide` | `GuideScreen`. |
| `ui/search` | `SearchScreen`, `ShowSearch`. |
| `ui/settings` | `SettingsScreen`, `SettingsPanes` and the sub-UIs (categories, channel languages, devices, favourites backup, playlists, remote buttons). |
| `ui/setup`, `ui/login` | First-run chooser, access-code / server setup, Jio OTP login. |
| `ui/player` | `TvPlayerScreen` plus the files extracted from it (section 6). |
| `player/` | Non-UI player code (section 6). |
| `theme/` | `Rcx` (colour tokens, fonts, `Rcx.colors`/`Rcx.type`), `RcxType`, `RcxPanel`, `RcxSurface`, `RcxDimens`, `RcxMotion`, `Theme`. |
| `data/` | API clients, repositories, `SettingsManager`, `SecretBox`, `NetPolicy`, `AppUpdateManager`, playlists, EPG, favourites, `WatchNext`. |
| `sync/` | LAN sync and the playlist web setup page. |
| `crash/` | `CrashReports`, `Redact`. |
| `i18n/` | `AppLocale`, `UiText`. |

Also in the repo: `server/` (Node companion server and web player), `lite/` (Go variant), `tools/make_icons.py`
(renders legacy launcher PNGs and the TV banner), `third_party/fonts` (Inter and Anek Devanagari licences and build
scripts), `docs/` (plans and notes).

## 2. Build, sign, release

Run from `android/`. Use `sh ./gradlew ...` if the wrapper is not executable.

```
sh ./gradlew testDebugUnitTest          # JVM unit tests
sh ./gradlew assembleDebug              # debug APK
sh ./gradlew assembleRelease            # R8 + resource shrinking, release-signed when keystore.properties exists
```

- **Signing.** `android/keystore.properties` (gitignored, as are `*.keystore` and `*.jks`) must define `storeFile`
  (relative to `android/`), `storePassword`, `keyAlias`, `keyPassword`. Without it the release build falls back to
  debug signing. Such an APK must not be published, and the in-app updater rejects an APK signed with a different
  certificate than the installed one.
- **Optional dev copy.** If the Gradle property `rcxApkDir` is set (in `~/.gradle/gradle.properties`),
  `assembleRelease` also copies the APK there as `RCX-TV-v<version>-build<N>.apk`.
- **Beta release.** Bump `versionName` (must contain a `-`, for example `2.0-beta.38`) and `versionCode`, write the
  notes in `.github/BETA_NOTES.md`, commit, then run `./release-beta.sh` (`DRY_RUN=1` prints the publish steps).
  The script refuses a dirty tree or a missing `keystore.properties`, builds, checks the APK is not debug-signed
  and has the right `versionName`, writes `<apk>.sha256`, pushes the branch and tag, creates the GitHub
  pre-release with `gh`, and deletes older beta pre-releases. The in-app updater needs the `.sha256` asset.
- **CI.** `.github/workflows/build-apk.yml` builds and releases the APK; `docker-server.yml` builds the server image.
- **Baseline profile.** `:baselineprofile` generates the profile for the journey launch -> Home -> Live Channels ->
  scroll -> open player (D-pad driven, see `BaselineProfileGenerator`). It needs a device or emulator on API 33+
  with the app already set up (signed in, channels loaded), so it cannot run on CI. To regenerate, connect the
  device (`adb devices`) and run from `android/`:
  `./gradlew :app:generateReleaseBaselineProfile`, then commit `app/src/release/generated/baselineProfiles/`.
  The profile is embedded in release builds through ProfileInstaller and helps API 24+ devices. Regenerate it
  after large UI changes.
- **Lint.** Missing or extra translations and format-string mismatches are fatal. Resource languages are
  limited to `en` and `hi`.

## 3. Tests

JVM unit tests only, under `app/src/test/java/com/rcx/tv/`. There are no Compose UI tests, no `androidTest` and no
ViewModel tests. Run all with `sh ./gradlew testDebugUnitTest`, one class with
`sh ./gradlew testDebugUnitTest --tests "com.rcx.tv.player.ZapControllerTest"`.

| Area | Test classes |
|---|---|
| `ui` (focus, shell, grids) | `RcxFocusMathTest`, `GridLogicTest`, `PlayIndexTest`, `ShowSearchTest`, `NumberEntryTest`, `main/ShellLogicTest`, `main/HomeModelTest`, `main/HomeFeedTest`, `main/PastGuideRefetchTest`, `main/ChannelNumberPadTest` |
| `ui/player`, `ui/settings` | `AspectCorrectionTest`, `PlayerLanguageTest`, `BrowsePanelLogicTest`, `ReleaseNotesTextTest`, `RemoteGroupsTest` |
| `player` | `PlaybackRecoveryTest`, `ZapControllerTest`, `QualityPolicyTest`, `LoadTuningTest`, `DialogueAudioProcessorTest`, `JioLoadErrorHandlingPolicyTest` |
| `data` | `SecretBoxTest`, `NetPolicyTest`, `UpdateIntegrityTest`, `UpdateVersionTest`, `ServerClientTest`, `ServerDiscoveryTest`, `JioApiClientTokenTest`, `EpgRepositoryTest`, `ZeeRepositoryTest`, `PlaylistTest`, `CustomPlaylistTest`, `StreamUrlCacheTest`, `ChannelLanguageTest`, `ChannelSourcesTest`, `CategoryPrefsTest`, `FavoriteOrderTest`, `FavoritesBackupTest`, `CatchupRequestTest`, `RemoteKeysTest`, `SetupModeTest`, `CoroutinesTest`, `NotInPlanTest` |
| `crash`, `sync`, `i18n` | `RedactTest`, `LogRedactionTest`, `SyncLogicTest`, `StringsTranslationTest` |

Logic that needs tests is kept pure (no Android types) so it runs on the JVM: grid and focus math, home feed
building, number-pad rules, the player's recovery, zap and quality policies. Compose code only wires it.
Network and I/O paths (`JioApiClient`, `MiniHttpServer`, `LanSync` routing, `SettingsManager`) are not unit tested.

## 4. Shell, focus model and navigation

### RcxShell (`ui/main/RcxShell.kt`, `ShellLogic.kt`)

Every top-level screen sits inside the shell: a vertical rail on the left edge. Collapsed it is a 72 dp icon
strip whose space stays reserved. Focused, it expands over the content (248 dp) on a dark left-to-right scrim, with
a blur behind it (`Modifier.blur` on API 31+, a one-shot CPU blur snapshot below that, `softBlurBitmap`).
Tabs come from `shellTabs(simple, hasFavorites)`: Search, Home, Live, Favorites (only once there is a favourite),
Guide (not in simple mode, which is used when JioTV is off), Settings. `effectiveTab` falls back to Live when the
selected tab disappears.

### Focus rules

- **`railArmed`.** The rail is not focusable unless armed, so pane changes, scrolling, recomposition and focus
  restoration can never land in it. It is armed only by an explicit transfer: Left that the content cannot take,
  or Back from the content. It disarms when it loses focus. The rail is expanded when `railHasFocus && railArmed`.
- **`PrimaryFocus`.** `PrimaryFocusHolder` holds each screen's main focus target. A screen marks one element with
  `Modifier.rcxPrimaryFocus()`. After a rail selection the shell asks the holder for focus, so focus lands on the
  page's main element (for example Home's Watch button, the selected category, the search field).
- **`rcxLeftEdgeToRail`.** Put on every horizontal row and left-most column group. A Left that would leave the group
  goes straight to the rail (`LocalRailEntry`, provided by the shell) instead of letting the 2D focus search fall
  into another row.
- **KeyUp navigation.** OK on a rail item is swallowed on key down and up; navigation happens on KeyUp, so the new
  page never sees the OK release (which would re-expand the rail). Right on a rail item does the same.
- **Back policy.** Dialogs and panes first (they register their `BackHandler` later and win), then content to rail
  (`transferToRail`), then rail to Home. On Home Back is left unhandled and the activity finishes. Inside screens:
  Live Channels and Guide go grid to categories first (`BackHandler` in `MainScreen` / `GuideScreen`).
- A screen that has just opened (each tab has its own shell instance) moves focus into its content, not the rail.

### Navigation (`Navigation.kt`)

A Navigation 3 back stack (`rememberNavBackStack(Home)`). Tab switches reset the stack to the chosen tab; the player
is pushed on top. `pop` never empties the stack. The setup gate shows `SetupScreen`, then `LoginScreen` (Jio OTP) or
`ServerSetupScreen` (access code or server URL), depending on `SetupMode`. `autoplayLastChannel` opens the player
for the saved channel once the channel list is available.

## 5. Screens

- **Home** (`HomeScreen`, `HomeFeed`, `HomeModel`, `HomeParts`). A hero (with a Watch button as primary focus)
  followed by endless rows. `buildHomePool` makes one pass of shelves in this order: Continue watching, Favourites,
  Live now: popular, Because you watched, then each category with a language row after every third category.
  `homeFeed` takes the first `count` shelves and, after the pool is used up, cycles reshuffled passes. It starts at
  10 rows, adds 6 per page, and stops at `HomeMaxRows` = 60. Rows with more cards than fit loop (`rowLoops`).
  `HomeFocus` (row, column) is kept across a trip to the player.
- **Live Channels** (`MainScreen`, `ChannelGrid`, `GridLogic`). Shared `CategoryColumn` on the left, channel grid
  on the right. Favourites can be reordered in place (`FavoritesEditing`, move mode with Back to cancel). A
  language filter dialog and the `PlayIndex` mapping make the player zap within the list the user opened.
- **CategoryColumn** (`ui/components`). The one category list used by Live Channels and the Guide: All channels,
  Favourites, Recent, Replay (Guide only), then groups in the user's order from Settings.
- **TV Guide** (`GuideScreen`). Categories on the left; on the right an info header for the focused programme, one
  time ruler and a channel by time grid with a sticky channel column. Left/Right move along time, Left at the
  earliest programme goes to the categories, and from there to the rail. OK plays an airing programme, replays a past
  one that has catch-up, or opens a details dialog. The Guide or Play key jumps to now.
- **Search** (`SearchScreen`, `ShowSearch`). Text field with optional speech input (hidden if no recogniser is
  installed), channel and show results in rows.
- **Settings** (`SettingsScreen`, `SettingsPanes`). Rows are built as data (`SRow`) and rendered as a two-pane list.
  Sub-UIs: categories, channel languages, devices (LAN sync), favourites backup, playlists, remote buttons.
- **ChannelNumberPad** (`ChannelNumberPad.kt`). Quick channel entry from non-player screens. Up to 4 digits,
  auto-commits after 1.8 s, tunes through `LocalChannelTune`. `findChannelByNumber` looks up the shown number.
- **Remote buttons.** `data/RemoteKeys.kt` (user mapping) and `ui/player/RemoteKeyHook.kt` run before the player's
  own key handling.

## 6. Theme and player

### Theme (`theme/`)

- **Colours.** `RcxColors` (`Rcx.colors`): `bg`, `s1`, `s2` (surface ramp), `line`, `tx`/`t2`/`t3` (text), `acc`/`accTx`
  (accent), `inv`/`invTx` (the solid fill a focused button or row takes), plus `live`, `success`, `error`. The base is
  a dark neutral palette with an amber accent (`#F0A12E`). The user can pick another accent (`withAccent`: amber,
  purple, blue, green, rose, teal). The player always uses the dark palette (`RcxDarkOnly`).
- **Type.** `RcxType` (`Rcx.type`) with Inter (`rcx_text_regular/medium/semibold/bold.ttf`) and `rcx_num_bold.ttf`
  for numerals. Hindi falls back to Anek Devanagari. Font sources and licences are in `third_party/fonts`.
- **Surfaces.** `Modifier.rcxPanel(shape, color, outline)` draws a flat, solid panel from the surface ramp. There
  are no glass, gradient or rim effects. The only blur is behind the expanded rail (section 4).
- `RcxMotion` honours the reduce-motion setting (`LocalReduceMotion`).

### Player (`ui/player/TvPlayerScreen.kt` and `player/`)

`TvPlayerScreen` holds the playback state and effects. Its UI pieces live in sibling files: `PlayerVideoSurface`,
`PlayerControls`, `PlayerStrap` (info strap), `PlayerOverlays`, `PlayerPanel` (solid overlay panel),
`PlayerOptions`, `BrowsePanel` (channel browser), `PlayerStatusLayers` (error and loading layers),
`PlayerReplay` (catch-up), `PlayerUiState`, `PlayerSupport`, `RemoteKeyHook`, `AspectCorrection`, `PlayerLanguage`.

Non-UI code in `player/`:
- `RcxPlayerFactory` builds the ExoPlayer: load control sized by RAM class, track selector with
  `forceHighestSupportedBitrate`, decoder fallback on, audio focus, becoming-noisy handling, network wake mode.
  Tunneling is off by default.
- `QualityPolicy` decides video constraints. Default ("auto", labelled "Highest"): no caps. Manual high, medium and
  low keep bounds. A stall steps the cap down one rung (1080, 720, 480, 360) and sustained playing steps it up.
- `PlaybackRecovery` classifies errors and returns bounded actions (`ResyncLive`, `RePrepare`, `RefreshToken`,
  `ReResolveUrl`, `ResetDrm`, `DecoderFallback`, `GiveUp`) with jittered backoff, plus a stall watchdog.
- `ZapController` pre-resolves the stream URL of the neighbouring channels into `StreamUrlCache`.
- `LoadTuning` picks buffer, image cache and RAM-class settings.
- `JioLoadErrorHandlingPolicy` makes 403/404/410 retryable for a few attempts and stops on an expired token.
- `AudioEnhancer` (loudness) and `DialogueAudioProcessor` (voice boost).

All of these are wired in `TvPlayerScreen`. Details and open measurements: `docs/PERF_NOTES.md`.

## 7. Jio login, stream extraction, EPG, settings

### Login (`JioApiClient.kt`, `LoginScreen.kt`)
1. The user enters the Jio mobile number. `JioApiClient.sendOTP()` POSTs to
   `https://jiotvapi.media.jio.com/userservice/apis/v1/loginotp/send` with the base64 `+91` number.
2. `verifyOTP()` POSTs number, OTP and device info to `.../loginotp/verify`. The reply holds `ssoToken`, `authToken`,
   `refreshToken` and session attributes (`subscriberId`/crmid, `unique`, `uid`).
3. `SettingsManager` stores them in DataStore, encrypted by `SecretBox` (section 8).

Session refresh (separate from the per-stream `__hdnea__` token): when `geturl` returns 401/403/419,
`refreshToken()` POSTs to `https://auth.media.jio.com/tokenservice/apis/v1/refreshtoken` with the stored
`refreshToken` in the body and the current `authToken` as the `accesstoken` header. Both are required. Logins made
before `refreshToken` was captured must sign in again. If Jio changes login endpoints or headers, update
`JioApiClient.kt`. Auth and `geturl` use `HttpURLConnection` on purpose, because header casing matters.

### Stream extraction (`JioApiClient.getStreamUrl()`)
1. Request `https://jiotvapi.media.jio.com/playback/v1/geturl?channel_id=...` with the user's `ssotoken`,
   `uniqueId`, `crmid` and `deviceId`.
2. Parse the JSON (a bitrates array or a direct URL) into the final stream URL.
3. For DRM streams (`isMpd = true`) the response carries license URLs and headers, bundled in `StreamData`.
   `TvPlayerScreen` hands them to Media3. Clear-key `jwk:` licences use a local DRM callback.
4. `StreamUrlCache` keeps up to 6 pre-resolved URLs (single use).

If extraction breaks, compare headers, payloads and endpoints with a current Kodi `plugin.video.jiotv`
(`resources/lib/api.py`, `utils.py`) and update `getStreamUrl()`.

### Token refresh while playing
Live URLs carry a short-lived Akamai `__hdnea__` token (about 120 s) in the URL and in a `Cookie` header. The player
keeps playback alive with: a token holder (`AtomicReference`), a `ResolvingDataSource` that rewrites the query
parameter and cookie on every request, a refresh loop that calls `getStreamUrl()` about 15 s before expiry and
publishes the new token (`extractHdneaToken`), and `JioLoadErrorHandlingPolicy` as a retry safety net. If channels
start cutting out after a Jio change, log the raw `geturl` response and confirm the token is still named
`__hdnea__`.

### Other data sources
- **EPG** (`EpgRepository`): XMLTV gzip from the URL in Settings, parsed in chunks; native Jio guide for channels
  missing from XMLTV.
- **Server mode** (`ServerClient`, `ServerDiscovery`, `SetupMode`): sign-in credentials come from the companion
  server with an access code. `ServerDiscovery` probes `:29180/rcx-server` (and the old `/jtv-server`) on the /24
  subnet plus NSD `_rcx-server._tcp` (and the old `_jtv-server._tcp`).
- **Playlists** (`Playlist`, `CustomPlaylist`): M3U and Xtream, each with its own channel-number block.
  **Zee** channels come from `ZeeRepository`. `ChannelSources` merges sources.
- **Settings** (`SettingsManager`): one Preferences DataStore; a corruption handler resets to defaults.

## 8. Security-relevant code

- **`data/SecretBox.kt`.** AES-256-GCM with an Android Keystore key (alias `rcx_settings_v1`); stored as
  `v1:<iv>:<ciphertext>`. Encrypts Jio tokens, mobile number, ids, the server access code and the playlists JSON.
  Old plaintext values are re-encrypted once after the first frame (`SettingsManager.migrateSecrets`). If a write
  fails nothing is stored; if a value cannot be decrypted it is dropped and the user signs in again.
- **`data/NetPolicy.kt`.** `http://` is allowed only for private, loopback, link-local and `*.local` hosts. Applied in
  `ServerClient`, `CrashReports`, `SyncClient` and the `Net.serverClient` interceptor. Jio/CDN streams and user
  playlists are not covered.
- **Updater** (`data/AppUpdateManager.kt`, tested by `UpdateIntegrityTest`). Repo `rohan3004/RCX-TV`, https only, GitHub
  hosts only. The APK is installed only if its SHA-256 matches the `<apk>.sha256` release asset (or GitHub's
  `digest` field) and the signing certificate matches the installed app.
- **`crash/Redact.kt`.** Strips tokens, auth headers, JSON credential fields, JWTs, bearer tokens and mobile numbers
  from logs and crash reports. Mirrors the server's redactor.
- More in `docs/SECURITY_NOTES.md`.

## 9. Sync and web setup (`sync/`)

- `LanSync`: foreground-only device-to-device favourites sync. A `MiniHttpServer` on an ephemeral port, advertised
  over NSD. Pairing with a 4-digit code, then a shared key used as a bearer token. Favourites merge
  last-write-wins by `updatedAt`.
- `MiniHttpServer`: raw `ServerSocket` with header/body limits, short timeouts, at most 8 connections, private peers only.
- `PlaylistWebSetup`: a LAN page on port 8765 for adding playlists from a phone or PC. It needs the TV's 4-digit
  code and stops after 5 bad codes or 10 minutes.
- `SyncLogic`: pure rules (`FavoritesSync`, `PairingSession`, `SyncCrypto`), covered by `SyncLogicTest`.

## 10. Localisation (`i18n/`, `res/values*`)

English and Hindi. Strings are split across `strings.xml`, `strings_account`, `strings_guide`, `strings_home`,
`strings_homev2`, `strings_numpad`, `strings_player`, `strings_search`, `strings_security` and `strings_settings`,
each with a twin in `values-hi`. `StringsTranslationTest` and lint enforce parity. `UiText` (Raw, Res, Plural) lets
code without a `Context` carry translatable text. `AppLocale` uses `LocaleManager` on Android 13+ and a stored
override below that. Adding a language needs a full set of string files, `locales_config.xml`, and the resource
filter in `build.gradle.kts`.

## 11. Conventions

- Keep decision logic in pure Kotlin with tests; keep Compose code thin.
- Never put user-visible text in code: use string resources (both languages) or `UiText`.
- New focus code must follow the shell rules in section 4: mark one `rcxPrimaryFocus`, put `rcxLeftEdgeToRail`
  on left-most groups, and register `BackHandler`s so dialogs win over the shell.
- Suspend code must rethrow `CancellationException` (`data/Coroutines.kt` has `suspendRunCatching`).
- Secrets go through `SettingsManager` (so `SecretBox`), never into logs; pass log text through `Redact`.
