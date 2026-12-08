# RCX - Live TV+ changelog

**Unreleased.** This is the TV redesign (version 2.0-beta track, `com.rcx.tv`). Nothing here is published yet.

RCX - Live TV+ runs on Fire TV, Android TV and Google TV only (Android 7.0 / API 24 and up). It is a fresh install:
the package changed from the old JTV builds, so those do not update to this one.

## Design
- Renamed to **RCX - Live TV+**. Code, repo and package stay RCX-TV / `com.rcx.tv`.
- TV only. Phone and tablet layouts are gone, and the manifest requires leanback.
- New design system with the Inter font (Anek Devanagari for Hindi).
- Netflix-style **Home**: a billboard and endless rows (categories, popular, by language, because-you-watched).
- **TV Guide**: time grid, info header, and catch-up replay of past shows.
- **Settings** is two panes.
- The page header and the categories column are shared by Live Channels and TV Guide.

## Navigation
- Left **navigation rail**: Search, Home, Live Channels, Favourites, TV Guide, Settings. It dims and blurs the screen behind it when open.
- **Menu key** opens a channel-number pad: up to 4 digits, plays after a short pause (at once on 4 digits).
- **Remote buttons**: assign any action to any button, tap or hold, with Standard, Fire TV, Basic and Air-mouse profiles.
- App language: English or Hindi. A separate channel-language filter limits which channels are listed.
- Focus fixes: Right from the categories column falls back to the content group in Live and Guide.

## Playback
- **Highest quality by default.** On a stall the player steps down one level and steps back up after 45 s of smooth playing (`QualityPolicy`). Manual quality choices are kept.
- `PlaybackRecovery`: per-error retry budgets (network, expired token, DRM, decoder, live-window, parse).
- **Fast zapping**: neighbouring channels are prefetched (`ZapController`).

## Security
- Jio tokens, the server access code and playlist passwords are encrypted with an Android Keystore key.
- Cleartext HTTP is allowed only to private, loopback, link-local and `.local` hosts on calls that carry a server access code. Other hosts need HTTPS.
- The in-app updater checks the APK's SHA-256 and signing certificate before installing.
- Android backup is off.

## Server
- Discovery answers on `/rcx-server` and, for older apps, `/jtv-server`. mDNS announces `_rcx-server._tcp` and the old `_jtv-server._tcp`.
- `RCX_SERVER_TOKEN` replaces `JTV_SERVER_TOKEN`. The old name still works and logs a deprecation line.
- `/api/credentials` and `/api/refresh` answer 401 when no access code or admin password is set. Exceptions: loopback requests, or `ALLOW_OPEN_CREDENTIALS=1`.
- Docker image: `ghcr.io/rohan3004/rcx-server`. The image runs as the `node` user (uid 1000), so a volume made by an older image may need a one-time `chown` (see `server/README.md`).
- The lite server (`lite/`) has the same discovery names and credential API.
