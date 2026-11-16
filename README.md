# DuckTV

Netflix-style Android TV / Google TV / Fire TV client (Kotlin, Jetpack Compose, Media3) for
Stremio-protocol addons such as your personal PenguPlay install, with TMDB metadata and
Hindi / Telugu / Tamil / Malayalam rows.

## Get the APK (no local tools)
1. Create a **private** GitHub repo and push this folder to `main`.
2. Open the repo's **Actions** tab, run **Build APK** (it also runs on every push).
3. Download the `DuckTV-debug-apk` artifact and unzip it to get `app-debug.apk`.

## Install on the TV
- **Android TV / Google TV:** install "Downloader" or use `adb connect <tv-ip>` then `adb install app-debug.apk`.
- **Fire TV:** Settings > My Fire TV > Developer options > Install unknown apps (Downloader), or `adb install`.

## First run
Enter in the Setup screen (or bake in at build time, see below):
- **PenguPlay addon URL** – the manifest link from your own PenguPlay account (`.../manifest.json` or `stremio://...`).
- **TMDB v3 API key** – free at themoviedb.org > Settings > API.

Typing on a remote is slow. Faster: put them in `local.properties` before building
(`ADDON_URL=...`, `TMDB_API_KEY=...`) or add repo secrets of the same names. **Baked-in values live inside
the APK**, so keep the repo and the APK private.

## Notes
- Only direct-URL streams play (HTTP / HLS). Torrent-only (`infoHash`) results are filtered out.
- Player: audio and subtitle tracks via the gear icon; resume position is saved per stream URL.
- Use only content you are licensed to access.

## In-app updates and "Buy me a coffee"
- Every build is signed with the same key and gets a higher version number, so a new APK installs **over** the old one.
- The app checks `version.json` of the newest release in a **public** releases repo (default `taurus777/DuckTV-releases`;
  override with the repo variable `RELEASES_REPO` / `UPDATE_URL`). To switch it on: create that public repo, add a
  fine-grained token with *Contents: read & write* on it as the `RELEASES_TOKEN` secret. Each build then publishes
  `DuckTV.apk` + `version.json` there, and the app offers the update on start (Settings > About > Check for updates).
- Set the repository variable `COFFEE_URL` to your Buy Me a Coffee page (shown as a QR code in the rail's bottom entry).
