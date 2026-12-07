# RCX-TV Project Context

Merged from three parallel explorations (server, Android UI/player, Android data/sync).

---
# Part 1: Server and web dashboard
# RCX-TV server/ and third_party/ exploration (read-only)

## Purpose
`server/` (package `jtv-server` 1.5.7) is a self-hosted companion for the JTV Android TV app. It brokers Jio credentials (log in once, refresh centrally), proxies streams (HLS and Widevine DASH), serves an M3U/EPG for IPTV players, and hosts a React web player. `third_party/` holds only Anek font licences plus a build script (`build_devanagari.py`). The repo also has `lite/` (a Go variant), which was out of scope.

## Architecture
Fastify 5 on Node 22, TypeScript (CommonJS), SQLite via better-sqlite3, about 4.7k lines in `src` and `test`.
- `api/`: `routes.ts` (setup, admin, OTP, credentials, reports), `play.ts` (channels, EPG config, favourites), `playlist.ts` (M3U, `/live`, `/seg`, `/dash`, EPG), `auth.ts`, `playlistFilter.ts`.
- `jio/`: `auth`, `tokens`, `channels`, `stream`, `hdnea`, `epg`, `xmltvEpg`, `nativeXmltv`, `extraChannels` (823 lines, Zee/Sony and outside sources), `http`.
- `proxy/streamProxy.ts` (460 lines): manifest, segment, key and license forwarding.
- `store/`: `db`, `settings`, `reports`, `dataDir`. `util/`: `redact`, `clientIp`, `baseUrl`, `code`.
- `refresh.ts` (token scheduler), `https.ts` (self-signed cert on 8443), `discovery.ts` (LAN discovery), `config.ts` (env and `.env` loader).
- `web/`: Vite 6, React 18, Tailwind 3, hls.js (non-DRM) and Shaka (DRM). Pages: `App`, `Guide`, `Player`, `lang`. Built into `web/dist` and served by `@fastify/static`.

## Endpoints
- Public: `GET /api/status`, `GET /api/setup/state`, `POST /api/setup`, `GET /jtv-server` (discovery JSON), `POST /api/admin/login` and `/logout`.
- Admin (session cookie): `/api/admin/*` (status, codes, https, refresh, logout-jio, set-password, disable-auth, epg, reports), `/api/channels`, `/api/favorites`, `/api/login/otp/send` and `/verify`.
- TV (Bearer access code): `GET /api/credentials`, `POST /api/refresh`, `POST /api/reports`, `GET /api/tv/favorites`.
- Player and IPTV (`requireCode`): `/playlist.m3u`, `/live/:id`, `/seg`, `/epg.xml`, `/epg.xml.gz`. `/dash/:code/:key/*` and the license POST (`playlist.ts:279`) carry the code in the path.

## Auth and security
- Admin sessions are an in-memory `Set`. The cookie is httpOnly, sameSite=lax, 7 days, and secure when behind https. Sessions reset on restart.
- Admin password is scrypt-hashed. Comparisons use `timingSafeEqual`.
- TV codes are named codes in SQLite, plus an optional `JTV_SERVER_TOKEN`. If auth is disabled, TV endpoints are open.
- Rate limits on login, OTP send, refresh, playlist (30/min) and reports (20/h, 256 KB body limit).
- `TRUST_PROXY` defaults to loopback, link-local and private ranges so public clients can't spoof `X-Forwarded-*`.
- The proxy follows redirects only to allowed hosts. Credentials and license headers go only to Jio hosts. A recent fix stopped look-alike githubusercontent hosts matching the allowlist.
- `util/redact.ts` strips secrets from logs. Docker runs as the unprivileged `node` user.

## DRM, proxy and EPG
- Non-DRM HLS: the proxy rewrites manifests, injects a fresh `__hdnea__` token per playback, and fetches AES keys with the key host's headers.
- DRM DASH: the proxy forwards the Widevine challenge to Jio's license URL with `licenseHeaders` (ssoToken, Accesstoken, crmid). Segments use `streamHeaders`. Browser Widevine needs HTTPS (self-signed on 8443 or Caddy). M3U exposes ClearKey/Widevine for Kodi, TiviMate and OTT Navigator.
- Token refresh: `refresh.ts` checks every 30 minutes and refreshes when less than 2 hours remain on the 12-hour token. It is single-flight with a 90 s cap. After Jio rejects a refresh it pauses until the next OTP sign-in.
- EPG: Jio EPG plus XMLTV (`xmltvEpg`, `nativeXmltv`) with admin-configurable source, refresh endpoint and gzip output. Catch-up is available in the M3U and web guide.

## Config
Env vars: `PORT` (29180), `HTTPS_PORT` (8443), `HOST`, `DATA_DIR`, `JTV_SERVER_TOKEN`, `ADMIN_PASSWORD`, `MASTER_KEY` (always gates the dashboard), `TRUST_PROXY`, `DISCOVERY_PORT`, `SERVER_NAME`, `PUBLIC_PORT`. No `.env` is needed, because setup happens in the browser and is stored in `DATA_DIR/config.json` plus SQLite.
- Dockerfile: three stages (web, build, runtime), with a healthcheck on `/api/status`.
- `docker-compose.yml`: optional Caddy HTTPS profile.
- `stack.yml`: Portainer stack using `ghcr.io/f-e-n-y-x/jiotv-server:latest`.

## Android client
`android/.../data/ServerClient.kt` calls `GET /api/credentials` with `Authorization: Bearer <code>`, falls back from `/api/refresh` for older servers, and finds servers via `ServerDiscovery.kt` (port 29180, `/jtv-server`). It also posts crash reports to `/api/reports`.

## Tests
`server/test` has 7 files and about 37 cases, run with `tsx --test`: channels, EPG/DRM, extra channels, hardening, playlist/DRM, proxy and reports. There is no `web/` test suite, and no test step in the CI workflows I read (`build-apk.yml`, `docker-server.yml`). Scripts: `dev`, `build`, `start`, `typecheck`, `test`. Web scripts: `dev`, `build`, `typecheck`.

## Risks
1. When auth is disabled, `/api/credentials` hands the Jio tokens to anyone on the network.
2. The password hash is salted scrypt, but Jio tokens are stored plaintext in SQLite.
3. Sessions are lost on restart, and the access code appears in `/dash/:code/...` URLs, which can leak into logs.
4. `TRUST_PROXY=true` or a misconfigured proxy allows spoofing of IP and scheme.
5. Reliance on unofficial Jio APIs and a spoofed `okhttp` user agent may break at any time and raises terms-of-service concerns.
6. `extraChannels.ts` is large and has only 2 tests. The `.env.example` shows `MASTER_KEY=291100` as a commented sample, which people may copy.
7. The Dockerfile's `EXPOSE 29180` and compose/stack mappings differ from the 8080 `PORT` default in `.env.example`.

## Git history (latest first)
```
1064440 Merge branch 'v2-lab'
0e81074 chore(release): 2.0-beta.37
9c463ae fix(app): start with last channel works again (#38)
89c7f8c fix(zee): outside-source tokens match channels by stream file
ffaacd9 fix(server): token feed can only renew a channel's own DASH file
99433d4 fix(player,playlists): Xtream passwords no longer logged ...
b86e284 fix(server): proxy allowlist no longer matches look-alike githubusercontent hosts
3b16586 fix(app): Settings can't crash on an unknown restored theme ...
5b1a847 fix(player): Zee channels play Jio's HLS, not its DASH (#30,#35,#36)
118a433 fix(playlists): Xtream logins load through player_api.php (#37)
47f6e9a fix(app): start with last channel waits for saved channel (#38)
a2ba6b1 chore(app): OkHttp 4.12.1, Baseline Profile 1.5.0, Compose BOM 2026.12.00
ccb7d33 perf(player): zap timing log; outside-source tokens renew in background
4780281 Merge branch 'v2-lab'
ba877e9 docs: Support JTV section
```

## CI
- `build-apk.yml`: signs and releases the APK, and prunes old beta releases.
- `docker-server.yml`: QEMU and Buildx build, pushed to GHCR.

---
# Part 2: Android UI and player
# RCX-TV Android app: UI, player, theme, i18n exploration

Scope: `android/app/src` (package `com.fenyx.jtv`). Read-only review.

## UI framework
- Jetpack Compose with `androidx.tv:tv-material` (`androidx.tv.material3` Text/Icon/Surface/MaterialTheme). A few `androidx.compose.material3` pieces (CircularProgressIndicator). No Leanback. `androidx.tvprovider` is used for Watch Next (`data/WatchNext.kt`).
- One app for three form factors: `FormFactor { Tv, Phone, Tablet }` (`theme/Jtv.kt`). Player variants: `TvPlayerScreen`, `PhonePlayer`, `TabletPlayer`, plus `MiniPlayer` and `Pip`.
- Images: Coil 2.7. No DI framework (no Hilt).

## Screens and navigation
- No Navigation-Compose graph. `Navigation.kt` (596 lines) switches screens with state in a `when`.
- Setup gate: `__loading__` -> `SetupScreen` (chooser) -> `LoginScreen` (phone OTP) / `ServerSetupScreen` ("server" and "jtv" modes).
- After setup: `MainScreen` (home grid, `ui/main`), `GuideScreen` (EPG, 1030 lines), `SearchScreen`, `SettingsScreen` (1088 lines) with sub-UIs (Categories, ChannelLanguages, Devices, FavoritesBackup, Playlists, RemoteButtons), and the player overlaid via `TvPlayerScreen`.

## ViewModels and state
- Only one ViewModel: `MainViewModel : AndroidViewModel` (672 lines). It exposes `MutableStateFlow` / `StateFlow` (EPG, favorites, favorite order, category prefs).
- Persistent settings come from `SettingsManager` (615 lines). Player UI state is local Compose state (`PlayerUiState.kt`, `remember`) rather than a ViewModel.
- Pure logic is pulled into testable files (`GridLogic`, `PlayIndex`, `ShowSearch`, `AspectCorrection`, `PlayerLanguage`).

## Player stack
- Media3 1.11.1: exoplayer, HLS, DASH, datasource-okhttp, ui, session.
- `player/JioExoPlayerFactory.kt`: custom `DefaultRenderersFactory` (hardware-only toggle, extension renderer on/off), `DefaultTrackSelector` with an adaptive factory, tuned `DefaultLoadControl`, dynamic scheduling explicitly off.
- Streams: HLS with AES-128 key (key requests carry Jio auth headers) and MPD/DASH with Widevine. Clear-key via `jwk:` license URLs using `LocalMediaDrmCallback` (`TvPlayerScreen.kt` ~L679-702). Widevine license requests use Media3's default HTTP stack.
- Quality tiers are locked by pinning min == max bitrate/size to avoid DRM session renegotiation on resolution change.
- `JioLoadErrorHandlingPolicy` handles retries. `StreamUrlCache` and `TokenRefreshScheduler` support the stream URL and token lifecycle.
- Audio: `DialogueAudioProcessor` (323 lines, custom dialogue boost) and `AudioEnhancer`.
- Timing instrumentation: AnalyticsListener logs drmKeys/ready/firstFrame times.

## Focus and D-pad
- 21 files under `ui` use `onKeyEvent`, `onPreviewKeyEvent` or `FocusRequester`. `RemoteKeyHook.kt` (player) and `data/RemoteKeys.kt` give user-configurable remote button mapping (`RemoteButtonsUi`). `NavigationKeys.kt` holds shared key logic. Number-entry channel switching exists (`NumberEntryTest`).

## Theming
- `theme/`: `Color`, `Dimens`, `Type`, `Jtv.kt` (`JtvColors`, dark/light, `LocalJtvColors`, `LocalFormFactor`), `JtvSurface`, `DeviceKind`, `Theme.kt` (`JioTVGoTVTheme`, maps to TV `darkColorScheme`/`lightColorScheme`).
- Theme mode: "system" / "dark" / "light". TV defaults to dark. User accent color is supported.
- Fonts: Anek (regular, semibold, bold, wide bold) in `res/font`.

## Localization
- English and Hindi (`values`, `values-hi`), split into 6 files (strings, account, home, player, search, settings). Counts match except `strings.xml` (28 vs 25) and `strings_home.xml` (140 vs 138); a few strings may be untranslated (could be `translatable=false`). `StringsTranslationTest` guards this.
- `UiText` sealed interface (Raw/Res/Plural) lets non-Context code carry translatable text. `AppLocale` and `locales_config.xml` handle per-app language.

## Tests (app/src/test, JVM unit tests only)
- 29 test files, mostly data/logic: Catchup, EPG, playlists, remote keys, sync, token, Redact, translations, DialogueAudioProcessor, error policy, grid/play-index/aspect/browse-panel/player-language logic.
- No Compose UI tests, no ViewModel tests (`MainViewModel` untested), no `androidTest`. No tests for `TvPlayerScreen`, DRM setup, settings screens or setup screens.

## Smells and risks
- God files: `TvPlayerScreen.kt` 2248 lines, `JioApiClient` 1241, `ZeeRepository` 1165, `SettingsScreen` 1088, `GuideScreen` 1030, `MainScreen` 875. Hard to review and test.
- Hand-rolled navigation (state `when`): no back-stack or deep-link handling, and `Navigation.kt` has duplicated blocks (setup `when` appears twice, ~L323 and ~L346 regions).
- Single ViewModel with an `Application` dependency; player logic lives in composables (side effects, DRM setup in `LaunchedEffect`/`DisposableEffect`), which is hard to unit test.
- Mixed material3 and tv-material usage; `androidx.compose.material3` import is minor inconsistency.
- ~9 `!!` in ui/player/theme, 3 broad `catch (Exception)`; 11 files use `@OptIn`/`@Suppress`.
- Security/product risk: app authenticates against Jio/Zee private APIs with token headers and an unofficial stream path (terms-of-service / legal exposure). Credentials flow through `ServerClient` and LAN sync (`MiniHttpServer`); `crash/Redact` exists to scrub reports, which is good.
- Hard-coded Hindi-only second language; adding languages needs a new 6-file set.

---
# Part 3: Android data, sync, crash, i18n and build
# RCX-TV / android: exploration notes (package `com.fenyx.jtv`)

Read-only survey of build setup, manifest, application class, and `data/`, `sync/`, `crash/`, `i18n/` with their tests.

## Build
- Gradle modules: `:app`, `:baselineprofile`. Version catalog `gradle/libs.versions.toml`.
- AGP 9.5.3, Kotlin 2.4.0, Compose BOM 2026.12.00, Media3 1.11.1, OkHttp 4.12.1, Coil 2.7.0 (kept on 2.x on purpose), DataStore 1.3.0, Navigation3 1.2.2, tv-material 1.1.0, tvprovider 1.1.0.
- minSdk 24, targetSdk 36, compileSdk 37.1. Java/Kotlin toolchain 17. Version 2.0-beta.37 (code 237).
- **No product flavors.** Only `debug` and `release`. Release has R8 and resource shrinking. It signs from the gitignored `keystore.properties` and falls back to the debug key. Debug also uses the release key when that file exists.
- Locale filter `en` and `hi`. Lint treats MissingTranslation, ExtraTranslation and StringFormat* mismatches as fatal.
- Build features trimmed: no aidl, buildConfig or shaders. Baseline profile is applied through profileinstaller.
- A `assembleRelease` hook copies the APK to a per-machine folder when the `jtvLabApkDir` property is set.
- No Room, WorkManager, Hilt/Koin or Retrofit.

## Manifest
- Permissions: INTERNET, WAKE_LOCK, network/wifi state, CHANGE_WIFI_MULTICAST_STATE (NSD), REQUEST_INSTALL_PACKAGES (self-update), RECEIVE_BOOT_COMPLETED, SYSTEM_ALERT_WINDOW, FOREGROUND_SERVICE(+SPECIAL_USE), TV provider WRITE_EPG_DATA, WRITE_EXTERNAL_STORAGE (max SDK 28).
- Leanback and touchscreen are not required, so the app also installs on phones and tablets.
- Components: `MainActivity` (LAUNCHER and LEANBACK_LAUNCHER, PiP, VIEW filter for JSON backups), `BootReceiver` (exported), `WakeWatchService` (FGS specialUse), `TokenRefreshReceiver`, FileProvider.
- `allowBackup=true`, `usesCleartextTraffic=true`, `largeHeap=true`.

## Application and DI
`JioTvApplication` implements `ImageLoaderFactory` (Coil 40 MB memory and 64 MB disk cache, sharing `Net.client`). In `onCreate` it does the following:
- `CrashReports.install`.
- Starts a delayed (5 s) crash-upload coroutine.
- `AppLocale.applyToApp`.
- `TokenRefreshScheduler.schedule`.
- `LanSync.init`.
- `Net.warmUp`.

**DI is manual.** Everything is a Kotlin `object` singleton, or a class built from `Context` (`SettingsManager(context)`, `EpgRepository(context)`, `PeerStore(context)`). State is held in object fields. There is no injection seam.

## data/
- **Net.kt**: `JioClock` (box clock plus offset learned from the Jio `Date` header). `Net.client` is one shared OkHttp client (HTTP/2, 8-connection pool, IPv4-first DNS, forced UA `okhttp/4.12.0`), used by ExoPlayer and Coil. `warmUp()` runs on a daemon thread. `File.writeAtomically` writes to a temp file and renames.
- **JioApiClient.kt (1241 lines)**: OTP send/verify, token refresh, `getMobileChannelList` (v3.1 plus v1.4, merged by `ChannelSources`), `getStreamUrl` (geturl, catch-up, DRM, `__hdnea__` token expiry), channel cache file, stream-mode learning, prefetch.
  - Uses `HttpURLConnection` for auth and geturl on purpose, because header casing matters.
  - Concurrency: `refreshMutex` allows a single refresh, with `@Volatile` flags for rejection and proactive retry. `StreamUrlCache` (LRU, 6 entries, one-use `take`). `ConcurrentHashMap`s. `withContext(Dispatchers.IO)`.
- **ServerClient.kt**: talks to the optional companion server. `GET /api/credentials` and `POST /api/refresh` with `Authorization: Bearer <code>` return `AuthData`. It tries a candidate URL list in order. "jtv" mode tries `ServerDiscovery.lastFound`, then the hardcoded `192.168.10.10:8080`, `:5001`, and `https://jtv.ayushsoni.eu.org`. "server" mode uses the user's saved URL. Also defines `UserFacingException` (an English message plus a `UiText`).
- **ServerDiscovery.kt**: scans the /24 subnet (probe `:29180/jtv-server`) plus NSD `_jtv-server._tcp`. It returns a `channelFlow` bounded by `Semaphore` and `Mutex`, and ends in about 4 s.
- **SettingsManager.kt (615 lines)**: wrapper over a single Preferences DataStore ("settings"). It has a corruption handler that resets to defaults. It exposes a `Flow` per key (`distinctUntilChanged`). It stores auth tokens (sso/auth/refresh, mobile, crmid, ids), the server token, favourites with `updatedAt`, playlists as JSON, UI and player options, and backup export/import.
- **ZeeRepository.kt (1165 lines)**: bundled Zee third-party channels. It fetches a cookie and a channel list and parses them over `HttpURLConnection`.
- **EpgRepository.kt**: XMLTV and native Jio guide (`EpgProgram`, `EpgSyncStatus`), downloaded and parsed on IO.
- **AppUpdateManager.kt**: queries GitHub releases (`F-e-n-y-x/JioTV-AndroidTV-`) and downloads the APK for install.
- **Models and pure helpers**: `Channel`, `CatchupRequest`/`Catchup`, `Playlist`/`CustomPlaylist` (M3U and Xtream; each playlist has a 5000-number block; keys `pl:<id>:<group>`), `ChannelLanguage` (collapses language variants), `ChannelSources`, `CategoryPrefs`, `FavoriteOrder`, `FavoritesBackup` (JSON in Downloads, playlist passwords omitted), `RemoteKeys` (remappable remote buttons), `StreamUrlCache`, `WatchNext` (TV home row, failures swallowed), `TokenRefreshScheduler` (inexact alarm every few hours plus `TokenRefreshReceiver`).
- **Storage summary**: DataStore (settings, tokens, playlists, favourites), files in `filesDir` and `cacheDir` (channel cache, EPG, crash reports), SharedPreferences (locale on API <33, stream modes possibly), Downloads (backup). No database.

## sync/
LAN device-to-device sync with no server.
- **LanSync**: `object`. It starts and stops with the process lifecycle (foreground only). It runs a `MiniHttpServer` on an ephemeral port and advertises `_jtv._tcp` over NSD. Routes: `/info`, `/pair/start|confirm|cancel`, `/favorites` (GET and PUT, last-write-wins by `updatedAt`), `/play`, `/unpair`.
- Pairing: a 4-digit code (`SyncCrypto.pairCode`), then a shared 128-bit key used as a bearer token and compared in constant time.
- **MiniHttpServer**: raw `ServerSocket`. 8 KB header and 64 KB body limits, 5 s timeouts, at most 8 connections (`Semaphore`). It drops non-private peers (`LanAddress`).
- **SyncClient**: short-timeout HTTP calls to peers.
- **PeerStore**: DataStore-backed peers, device id and name.
- **PlaylistWebSetup**: LAN web page on `:8765` for adding playlists from a phone or PC. It needs the TV's 4-digit code and stops after 5 bad codes or 10 minutes.
- **SyncLogic**: pure rules (`FavoritesSync`, `PairingSession` with 5 attempts and a 2 min TTL, `SyncCrypto`).
- Threading: a `SupervisorJob` + `Dispatchers.IO` scope, with `Dispatchers.Main` for NSD register/discover and navigation.

## crash/
- `CrashReports`: an uncaught-exception handler chains to the previous handler. It collects ANR and native exit reasons (API 30+). Reports go to `filesDir/crash/<epoch>-<kind>.txt`, and uploaded ones get a `.sent` marker. It uploads to `POST /api/reports` with a bearer token, and provides the latest report for sharing.
- `Redact`: regex scrubbing of hdnea tokens, auth headers, JSON credential fields, JWTs, bearer tokens and Indian mobile numbers. It mirrors the server's redactor.

## i18n/
- `AppLocale`: no AppCompat. On Android 13+ it uses `LocaleManager`. On older versions it uses SharedPreferences plus override configurations.
- `UiText`: a sealed interface for translatable text that carries no Context and can nest args.
- Languages: en and hi only.

## Tests (JVM only, `app/src/test`, JUnit4 + coroutines-test, ~2200 lines)
- **Covered**: `crash/RedactTest`, `sync/SyncLogicTest`, `i18n/StringsTranslationTest`, and in data/: `ServerDiscovery`, `ServerClient`, `CustomPlaylist`, `Playlist`, `StreamUrlCache`, `ChannelLanguage`, `EpgRepository`, `UpdateVersion`, `RemoteKeys`, `CatchupRequest`, `JioApiClientToken`, `NotInPlan`, `ZeeRepository`, `FavoriteOrder`, `CategoryPrefs`, `ChannelSources`, `FavoritesBackup` (12 lines).
- **Not covered**: `MiniHttpServer`, `LanSync` routing, `PeerStore`, `PlaylistWebSetup`, `SyncClient`, `CrashReports` (writing, upload), `AppLocale`, `SettingsManager`, `TokenRefreshScheduler`, `AppUpdateManager`, network paths of `JioApiClient`/`ServerClient`/`ZeeRepository` (HTTP is hard-wired, no seam). The pure logic is well tested. The I/O layer is not.

## Risks and smells
1. **Secrets in plain text.** Jio tokens, refresh token, mobile number and server token sit in unencrypted DataStore. `allowBackup=true` is mitigated only if `backup_rules.xml` and `data_extraction_rules.xml` exclude them. These two XML files were not inspected.
2. **Cleartext traffic is enabled globally**, and the credentials fetch sends the bearer code over `http://` to LAN and hardcoded `192.168.10.10` hosts. Anyone on that LAN can read the token and the Jio credentials.
3. **Hardcoded IP and domain** in `JTV_SERVER_URLS`. A third party's host is trusted with a user's access code and credentials.
4. **Oversized god-objects**: `JioApiClient` (1241 lines), `ZeeRepository` (1165), `SettingsManager` (615), `LanSync` (564). Mutable global state in `object`s makes isolated testing hard.
5. **Mixed HTTP stacks**: `HttpURLConnection` in many places and OkHttp elsewhere. Duplicated gzip and error handling. The reason is documented for Jio calls only.
6. **Broad `catch (Exception)`** in `ServerClient` and `runCatching` widely. These swallow `CancellationException` inside suspend code, and every failure becomes "couldn't reach the server".
7. **Unscoped coroutines**: `JioTvApplication` and `LanSync` create their own `CoroutineScope`s, never cancelled for the app scope. This is acceptable for an application scope, but uncoordinated.
8. **Self-update path**: `REQUEST_INSTALL_PACKAGES` with a GitHub APK. No hash or signature verification was seen, so confirm in `AppUpdateManager`.
9. **Exported `BootReceiver`** and `SYSTEM_ALERT_WINDOW` for auto-start. This is a legitimate TV pattern, but it widens the attack surface.
10. **Reverse-engineered Jio and Zee APIs** (forced UA, scraped cookies). Fragile, and legally and ToS sensitive.
11. **Settings key naming** such as `group_language_variants_v2` shows ad hoc migrations with no versioned migration mechanism.
12. **Build**: very new or unusual versions (AGP 9.5.3, Kotlin 2.4.0, compileSdk 37.1) will need verification against what is actually published. The debug build can be signed with the release key.
