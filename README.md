# IPTV Player (Android)

A simple IPTV client in the style of TV Smarters — log in with an **Xtream Codes**
account (server + username + password) or a plain **M3U playlist URL**, then browse
Live TV / Movies / Series and play streams with ExoPlayer.

## What's included

- Login screen with two modes: Xtream Codes, or M3U URL
- Saved profiles (stored locally on-device, quick reconnect)
- Live TV, Movies, and Series tabs (Movies/Series only apply to Xtream logins —
  a plain M3U playlist is just one flat list of channels grouped by category)
- Category → channel/series list → episode list → player navigation
- Playback via Media3 ExoPlayer (handles HLS `.m3u8` and most IPTV stream formats)
- **Chromecast support** — tap the Cast icon (home screen or player) to send live
  channels, movies and series episodes to a Chromecast / Google TV. Once connected,
  every channel you open plays on the TV; movies/episodes keep their resume position.

## Chromecast notes

- Uses Google's *Default Media Receiver*, so no Cast developer registration is needed.
- The phone and the Chromecast must be on the same Wi-Fi network, and the phone needs
  Google Play Services (the Cast icon is hidden on devices without it).
- The Chromecast fetches the stream itself, straight from your IPTV server:
  - Xtream live channels are cast as HLS (`.m3u8`) instead of `.ts`, since Chromecast
    can't play raw MPEG-TS streams.
  - HLS needs CORS headers, which most IPTV servers don't send. So HLS (live TV) is
    relayed through a small HTTP server on the phone that adds them — the app must
    keep running (screen off is fine) while you cast live TV.
  - MP4 movies work everywhere; MKV only on newer devices (Chromecast with Google TV).
  - Chromecast can't decode AC3 / E-AC3 / DTS audio (common in `.mkv` episodes),
    so those play without sound unless your TV/soundbar handles passthrough.
  - When the Chromecast can't play something, the player shows an error instead
    of "Casting to …".

## What's NOT included (possible next steps)

- Electronic Program Guide (EPG / XMLTV)
- Favorites / search
- Parental controls, multi-screen, catch-up TV / DVR
- App icon / launcher graphics (uses the system default icon placeholder)

## How to build the APK

1. Install **Android Studio** (free): https://developer.android.com/studio
2. Open Android Studio → **Open** → select this `IPTVPlayer` folder
3. Let it sync (first sync will download Gradle + dependencies — needs internet).
   If it asks about the Gradle wrapper, let it generate/use one automatically.
4. Once synced: **Build → Build Bundle(s) / APK(s) → Build APK(s)**
5. Find the APK at `app/build/outputs/apk/debug/app-debug.apk`
6. Copy that file to your Android phone (email, USB, cloud drive, etc.) and open it
   to install. You'll need to allow "install from unknown sources" the first time,
   since this isn't from the Play Store.

## Building a release APK (to share with others)

The debug APK above is fine for your own phone. For an APK other people install,
build a **signed release** — it's optimized, not debuggable, and signed with your
own key, so future versions install as updates.

**One-time setup**

1. Create your signing key (pick a password when asked; keep the file *outside*
   this project):
   ```
   keytool -genkey -v -keystore D:\keys\iptvplayer-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias iptvplayer
   ```
   `keytool` comes with Android Studio, in `C:\Program Files\Android\Android Studio\jbr\bin\`.
2. Copy `keystore.properties.example` to `keystore.properties` and fill in the
   path, passwords and alias.
3. **Back up the `.jks` file and its password** somewhere safe. If you lose it you
   can never publish an update to this app again — users would have to uninstall.

`keystore.properties`, `*.jks` and APKs are git-ignored. Never commit them.

**Each release**

1. In `app/build.gradle.kts`, raise `versionCode` by 1 and set `versionName`
   (e.g. `1.1`).
2. In Android Studio: **Build → Select Build Variant…** → set `app` to **release**,
   then **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
3. The APK is at `app/build/outputs/apk/release/app-release.apk`.
   (If it's named `app-release-unsigned.apk`, `keystore.properties` wasn't found.)
4. On GitHub: **Releases → Draft a new release**, tag it (e.g. `v1.1`), and attach
   the APK. Don't commit APKs into the repository.

## Notes on the Xtream Codes login

Most IPTV subscription providers that advertise "Xtream Codes" or "Xtream UI"
compatibility give you three things: a **server URL** (e.g. `http://example.com:8080`),
a **username**, and a **password** — enter exactly those into the Xtream Codes tab.
The app calls the standard `player_api.php` endpoint that these panels expose.
