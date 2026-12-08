<div align="center">

<img src="screenshot/rcx-logo.webp" width="120" alt="RCX - Live TV+" />

# RCX - Live TV+

**Live TV for the big screen, made for a plain TV remote.**

[![Beta](https://img.shields.io/github/v/release/rohan3004/RCX-TV?include_prereleases&label=release&color=F0A12E)](https://github.com/rohan3004/RCX-TV/releases)
![Android](https://img.shields.io/badge/Android%20TV-7.0%2B-3DDC84?logo=android&logoColor=white)
[![License](https://img.shields.io/badge/license-Apache--2.0-blue)](LICENSE)

<a href="https://github.com/rohan3004/RCX-TV/releases"><b>⬇️ Releases</b></a>

</div>

---

RCX - Live TV+ is the app's name on screen. The repository, code and Android package are called **RCX-TV** (`com.rcx.tv`).

## Supported devices

The app is **TV only**: Fire TV, Android TV and Google TV. The manifest requires `android.software.leanback`, so phones and tablets cannot install it from a store and get no launcher icon. The minimum is Android 7.0 (API 24).

| Device | OS | API | Supported |
|---|---|---|---|
| Fire TV Stick 3rd gen, Fire TV Cube 2nd gen | Fire OS 6 | 25 | yes |
| Fire TV Stick Lite, Fire TV Stick 4K / 4K Max | Fire OS 7 / 8 | 28+ | yes |
| Android TV, Google TV (incl. Chromecast with Google TV) | Android 7.0+ | 24+ | yes |
| Fire TV Stick 1st/2nd gen, Fire TV 1st gen | Fire OS 5 | 22 | **no** (below API 24) |
| Phones, tablets | any | any | **no** |

Not verified on physical Fire TV hardware yet.

## What's in it

**Navigation**
- A **left navigation rail**: Search, Home, Live Channels, Favourites (once you have one), TV Guide and Settings. When it opens it dims and blurs the screen behind it.
- **Home** is Netflix-style: a billboard on top and endless rows below (categories, popular, by language, because-you-watched).
- **Live Channels** and **TV Guide** share one categories column.
- **TV Guide** is a time grid with an info header. Press OK on a past show to replay it (catch-up).
- **Search** looks through channels (and shows).
- **Settings** has two panes: sections on the left, options on the right.
- **Menu key**: opens a channel-number pad. Type up to 4 digits; it plays after a short pause, or at once on 4 digits.
- **Remote buttons** (Settings): bind an action to any button, tap or hold. Profiles for Standard, Fire TV, Basic and Air-mouse remotes.

**Language**
- App language: English or Hindi (Settings). Channel names and show titles stay as Jio sends them.
- A separate channel-language filter chooses which channel languages are listed.

**Playback**
- Quality is **Highest** by default. If playback stalls, the player steps down one quality level, then steps back up after 45 s of smooth playing (`QualityPolicy`). Manual quality choices are kept.
- `PlaybackRecovery` decides what to do on errors (retry, refresh the token, re-resolve the stream URL, reset DRM, fall back on the decoder) with a retry budget per error type.
- Fast zapping: channels next to the current one are prefetched (`ZapController`).
- Voice Boost (dialogue enhancer), HLS and DASH/Widevine through Media3 / ExoPlayer.
- The UI font is Inter, with Anek Devanagari for Hindi.

**Security**
- Jio tokens, the server access code and playlist passwords are encrypted with an Android Keystore key before they are stored.
- Plain `http://` is allowed only for the home network (private, loopback, link-local and `.local` hosts) on every call that carries a server access code. Anything else must be HTTPS.
- The in-app updater checks the APK's SHA-256 and that its signing certificate matches the installed app before installing.
- Android backup is turned off (`allowBackup="false"`).

---

## 📥 Install (sideload)

The app is not on a store. Download `RCX-TV-v<version>.apk` from [Releases](https://github.com/rohan3004/RCX-TV/releases). Each release also lists the file's SHA-256 (`.sha256`).

**This is a fresh install.** The package changed from the older JTV builds (`com.fenyx.jtv`) to `com.rcx.tv`, so those builds do not update to this one. Install RCX - Live TV+ next to the old app, or remove the old one first. Sign in again and set up favourites again.

### Fire TV

1. **Settings → My Fire TV → Developer options.** (If it is missing, open About and click the device name 7 times.)
2. Turn on **ADB debugging** and **Apps from Unknown Sources**. On newer Fire OS, "Install unknown apps" is set per app (for example for Downloader).
3. Install with one of these:
   - **ADB** (from a computer on the same network; the TV's IP is under Settings → My Fire TV → About → Network):
     ```bash
     adb connect <TV_IP>:5555
     adb install -r RCX-TV-v<version>.apk
     ```
     Accept the "Allow USB debugging" prompt on the TV the first time.
   - **Downloader app** (from the Amazon Appstore): open it, enter the APK's download URL, then Install.
4. The app appears under **Your Apps & Channels**.

### Android TV / Google TV

Turn on Developer options (Settings → Device Preferences → About → click Build 7 times), enable USB/network debugging, and use the same `adb connect` / `adb install` commands. Or copy the APK to a USB stick and open it with a file manager such as X-plore or File Commander, after allowing installs from that app.

### First start

Sign in with your Jio number and OTP, or connect to your own [RCX-TV server](#️-your-own-server-optional) with an access code.

Later updates come through the in-app updater. Releases are signed with one key, so updating keeps your login and favourites.

---

## 🎮 Remote controls

- **Arrows and OK** move and open. While watching, ↑/↓ and CH+/CH− change channel, and **0–9** jump to a channel number.
- **Menu** opens the channel-number pad (up to 4 digits, plays after a short pause or at once on 4 digits).
- **Hold OK** on a channel opens its menu (favourite, move, group by category).
- **Back** closes the current overlay, then leaves the player.
- **Settings → Remote buttons** lets you put an action on any button (tap or hold) or pick a profile: Standard, Fire TV, Basic or Air-mouse.

---

## ⭐ Favourites

1. **Add:** hold OK on any channel and choose **Add to Favorites**.
2. **Reorder:** in Favourites, hold OK on a channel and choose **Move** (◀ ▶ one place, ▲ ▼ a row; OK saves, Back cancels), or **Move to top / bottom**.
3. **Group by category:** lines favourites up by category.
4. **Back up and restore** (Settings → Favourites): saves to `Downloads/RCX-TV-backup.json`. Restore adds to your current favourites and never deletes any. Backups include your playlists but not their passwords.

CH+/CH− follow your favourites order when you watch from Favourites.

---

## 🖥️ Your own server (optional)

A server at home lets you **sign in to Jio once and share it with every TV**. Each TV connects with a short access code, and the server keeps the login fresh. The app still plays channels straight from Jio; the server hands out the login.

The app lists the servers on your home network (**Sign-in → Self-hosted server**). Both kinds of server use one port, **29180**, and answer discovery on `/rcx-server` (the older `/jtv-server` still works).

| | **RCX-TV server** (full) | **RCX-TV lite** |
|---|---|---|
| What it is | Docker image (Node + React) | One small file, **under 1 MB** |
| Runs on | NAS, home server, Raspberry Pi, any Docker host | OpenWrt routers, Raspberry Pi, Linux or Windows PC, Docker |
| One login for all TVs | ✅ | ✅ |
| Found automatically by the app | ✅ | ✅ |
| Web player in the browser | ✅ | — |
| M3U playlist + EPG for VLC, TiviMate, Kodi… | ✅ | — |

```bash
docker run -d --name rcx-server --restart unless-stopped -p 29180:29180 \
  -v rcx-data:/app/data ghcr.io/rohan3004/rcx-server:latest
```

Details, Portainer and compose are in [`server/README.md`](server/README.md). The lite server is in [`lite/README.md`](lite/README.md).

Settings that matter:
- `RCX_SERVER_TOKEN` is the server token variable. The old `JTV_SERVER_TOKEN` still works but logs a deprecation line.
- Credentials are **closed by default**: `/api/credentials` and `/api/refresh` answer 401 until you set an access code or admin password. Exceptions: requests from the machine itself (loopback), or `ALLOW_OPEN_CREDENTIALS=1` on a trusted home network.
- Do not forward port 29180 from your router to the internet.

Then open `http://<server-ip>:29180`, set a password, sign in to Jio, add an access code and enter it in the app.

---

## 🛠️ Building from source

You need **JDK 17 or later** and the Android SDK.

```bash
git clone https://github.com/rohan3004/RCX-TV.git
cd RCX-TV/android
./gradlew :app:assembleRelease   # → app/build/outputs/apk/release/
```

**Signing.** Put a `keystore.properties` file next to `android/gradlew` (it is gitignored):

```properties
storeFile=rcx-release.keystore
storePassword=YOUR_STORE_PASSWORD
keyAlias=YOUR_ALIAS
keyPassword=YOUR_KEY_PASSWORD
```

Create the keystore once with `keytool -genkeypair -v -keystore rcx-release.keystore -alias rcx -keyalg RSA -keysize 2048 -validity 10000`. **Without `keystore.properties`, the release build is signed with the debug key.** An APK signed with a different key cannot update an installed one.

| Area | Technology |
|---|---|
| UI | Jetpack Compose (Compose for TV), custom design system |
| Media | AndroidX Media3 / ExoPlayer (HLS + DASH/Widevine) |
| Architecture | MVVM · Kotlin Coroutines · StateFlow · Navigation 3 |
| Storage | DataStore (secrets encrypted with the Android Keystore) |

Developer notes are in [`android/developer_guide.md`](android/developer_guide.md) and [`docs/`](docs/). Unreleased changes are in [`.github/BETA_NOTES.md`](.github/BETA_NOTES.md).

---

## 🙏 Credits

RCX - Live TV+ is a fork of the JTV app by Ayush (F-e-n-y-x), used under the Apache License 2.0 (see [NOTICE](NOTICE)).

Built with reference to:
- [dineshintry/plugin.kodi.jiotv](https://github.com/dineshintry/plugin.kodi.jiotv)
- [JioTV-Go/jiotv_go](https://github.com/JioTV-Go/jiotv_go)
- [rathee-ashish/zee-playlist](https://github.com/rathee-ashish/zee-playlist) (Zee and sports feeds)

Fonts: [Inter](https://github.com/rsms/inter) and [Anek Devanagari](https://github.com/EkType/Anek), both SIL Open Font License 1.1 (see [`third_party/fonts`](third_party/fonts/README.md)).

## ⚖️ Disclaimer

RCX - Live TV+ is an independent, unofficial client made for **educational purposes**. It is **not** affiliated with, authorised, maintained, or endorsed by JioTV, Jio Platforms or Reliance. You need a valid Jio account to sign in, and you're responsible for how you use it.

## 📄 License

[Apache License 2.0](LICENSE). You may use, modify, fork or port it, as long as you keep the copyright and licence notice ([NOTICE](NOTICE)).

---

<p align="center">Made with 💖 by Rohan Chakravarty</p>
