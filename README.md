# TiPTV

An IPTV and media app for Android TV / Google TV (built for the TCL C6K).

- **Sources:** Xtream Codes, M3U playlists, Jellyfin and Plex. You can add several and switch between them.
- **Live TV:** categories, favorites, recently watched, channel zapping with ▲/▼ or CH+/CH−, and typing a channel number.
- **TV Guide:** a grid guide (channels down the side, a two-hour timeline across, a red line marking now), and a see-through guide over the video (press ◀ while watching). Listings come from XMLTV, or from the Xtream server as a fallback.
- **Catch-up:** replay past shows on channels where your provider keeps an archive (Xtream `tv_archive`, and M3U `catchup` attributes), restart the show that's on now, and carry on into the next show when one ends.
- **Movies and series:** poster grids by category with year and rating, a large featured title on Home, detail pages with a facts panel (type, release date, runtime, genres, rating, cast), cast photos, "More like this", My list and Mark as watched, seasons and episodes with watched ticks, resume where you left off, auto-play of the next episode, and a Continue watching row. With the TMDB add-on, titles are shown as logo images.
- **Search** across channels, movies and series.
- **Player:** Media3/ExoPlayer, which plays HLS, MPEG-TS, MP4 and MKV, with audio and subtitle track selection.
- **Add-ons:** TMDB artwork and descriptions, watch-progress sync with Plex and Jellyfin, subtitle styling, and OpenSubtitles downloads (see [Add-ons](#add-ons)).

## How it gets built

You don't need Android Studio. Every push to `main` runs **GitHub Actions** (`.github/workflows/build.yml`), which:

1. builds a signed release APK,
2. attaches it to a GitHub Release named `v1.0.<build number>`.

The newest APK is always available at:

```
https://github.com/<your-user>/<your-repo>/releases/latest/download/TiPTV.apk
```

> Make the repository **public** so the TV can download that link without signing in. The code contains no passwords: you enter your sources on the TV.

### Keeping updates installable (signing)

Android only installs an update over an existing app when both were signed with the same key. The workflow handles this in one of two ways:

- **Simple (default):** the first build generates a key and stores it in the GitHub Actions cache. GitHub removes cache entries that go unused for 7 days. If that happens, the next build uses a new key, and you'll have to uninstall the old app before installing the update (you'll lose favorites and history).
- **Permanent (recommended):** add four repository secrets (*Settings → Secrets and variables → Actions*): `KEYSTORE_BASE64` (your `.jks` file, base64-encoded), `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`.

## Installing on the TCL C6K (Google TV)

1. **Turn on developer mode:** *Settings → System → About*, then click **Android TV OS build** 7 times.
2. Install **Downloader** (by AFTVnews) from the Play Store.
3. *Settings → Apps → Security & restrictions → Unknown sources* and turn on **Downloader**.
4. Open Downloader and enter the `releases/latest/download/TiPTV.apk` URL above (or a short link to it). Then choose **Install**.
5. TiPTV appears in your apps row. Press and hold it to move it to your favorites.

To update, open the same URL in Downloader again. It always points to the newest build.

### Alternative: ADB over the network

```powershell
adb connect <tv-ip-address>:5555
adb install -r TiPTV.apk
```

(This needs *Developer options → USB debugging* or *Network debugging* turned on on the TV.)

## Adding sources

| Source | What you enter |
|---|---|
| Xtream Codes | Server URL (`http://host:port`), username and password. The TV guide is fetched from the server automatically. |
| M3U | The playlist URL. For a TV guide, use the playlist's `url-tvg` header or enter an XMLTV URL. |
| Jellyfin | Server URL (for example `http://192.168.1.20:8096`), username and password. |
| Plex | Choose **Link with plex.tv** and enter the code shown at **plex.tv/link**. The app finds your server, preferring a local connection. You can also enter a server URL and an `X-Plex-Token` by hand. |

Plex and Jellyfin movie and TV libraries appear under **Movies** and **Series**. Each library is shown as a category. Their files are played directly (no server-side transcoding).

## Add-ons

Turn these on under **Settings → Add-ons**. Each one is optional.

| Add-on | What it does | What you need |
|---|---|---|
| **Artwork & descriptions (TMDB)** | Adds missing posters (cards and detail pages), backdrops, episode thumbnails, plots, cast, director, runtime and ratings. It only fills gaps; artwork from your provider or server is kept. | A free API key from [themoviedb.org](https://www.themoviedb.org/settings/api). Either the v3 key or the v4 read-access token works. |
| **Watch progress sync (Plex & Jellyfin)** | Sends your position to the server while you watch, marks items as watched when they finish, and reads the server's resume points and watched status. Something you start on your phone shows up in **Continue watching** on the TV, and the other way round. | Nothing. It's on by default. IPTV progress is always kept on the TV. |
| **Subtitles** | Shows subtitles automatically in your language (embedded subtitle tracks, and subtitle files stored next to the video on Plex or Jellyfin). Lets you set text size (small to extra large) and style (outline, shadow or dark box). | Nothing. You can always pick a track from the player's CC button. |
| **Subtitle downloads (OpenSubtitles)** | Finds subtitles for videos that have none. With **Fetch automatically** on, the player downloads the best match in your language. Or use the **Subtitles** button on a movie or show to choose a file yourself. | A free [opensubtitles.com](https://www.opensubtitles.com) account. Create an API consumer in your profile to get an API key. Signing in is optional and raises the daily download limit. |

## Remote control

| Where | Key | Action |
|---|---|---|
| Anywhere | ◀ (from the content) | Open the side menu |
| TV Guide | ◀ / ▶ | Move through shows; the timeline scrolls by itself |
| TV Guide | OK | Show on now: watch live. Past show with ⟲: watch it from catch-up |
| Live player | ▲ / ▼, CH+ / CH− | Previous or next channel (during catch-up: back to live) |
| Live player | ◀ or GUIDE | Open the overlay guide. ▶ moves to the channel's schedule, where you can pick a past show or **Start over** |
| Live player | 0–9 | Jump to a channel number |
| Live player | OK | Show channel info. Press again for the controls (audio and subtitles) |
| Catch-up | OK / ◀ / ▶ | Show the controls and seek |
| Movie or episode | OK / ◀ / ▶ | Show the controls and seek |
| Any player | Back | Hide the controls, then leave the player |

## Project layout

```
app/src/main/java/com/tiptv/app/
  data/        Xtream, M3U, XMLTV, Jellyfin and Plex clients, TMDB and OpenSubtitles add-ons,
               plus Store (prefs) and Repo (loaded library)
  ui/          Compose screens: Home, Live TV, TV Guide, Movies, Series, details, Search, Favorites,
               Settings, and the player's overlay guide
  PlayerActivity.kt   Media3 player with live zapping, catch-up and VOD resume
```
