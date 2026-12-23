# Slate

An IPTV and media app for Google TV / Android TV, with a separate touch version for Android phones and tablets.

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

1. builds two signed release APKs: **Slate.apk** for Google TV / Android TV and **Slate-Mobile.apk** for phones and tablets,
2. attaches both to a GitHub Release named `v1.0.<build number>`.

The newest APKs are always available at:

```
https://github.com/dnh254/Slate/releases/download/latest/Slate.apk
https://github.com/dnh254/Slate/releases/download/latest/Slate-Mobile.apk
```

> Make the repository **public** so devices can download those links without signing in. The code contains no passwords: you enter your sources in the app.

### Keeping updates installable (signing)

Android only installs an update over an existing app when both were signed with the same key. Builds are signed with a permanent key from four repository secrets (*Settings → Secrets and variables → Actions*): `KEYSTORE_BASE64` (the `.jks` file, base64-encoded), `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. If they're missing, the build stops instead of producing an APK that couldn't update the installed app.

## Installing on Google TV

1. **Turn on developer mode:** *Settings → System → About*, then click **Android TV OS build** 7 times.
2. Install **Downloader** (by AFTVnews) from the Play Store.
3. *Settings → Apps → Security & restrictions → Unknown sources* and turn on **Downloader**.
4. Open Downloader and enter the `Slate.apk` URL above. Then choose **Install**.
5. Slate appears in your apps row. Press and hold it to move it to your favorites.

Shortcut: type the Downloader code **2879284** instead of the URL. It always gets the newest build.

After that, Slate updates itself: when a new build is out it offers **Update now** on start (or use *Settings → About → Check for updates*).

### Alternative: ADB over the network

```powershell
adb connect <tv-ip-address>:5555
adb install -r Slate.apk
```

(This needs *Developer options → USB debugging* or *Network debugging* turned on on the TV.)

## Phones and tablets

Phones and tablets (Android 8 or newer) have their own app, **Slate Mobile**. Open the `Slate-Mobile.apk` link above in the phone's browser, allow the browser to install apps when asked, and install. It updates itself the same way as the TV app.

- A touch layout made for the phone: a tab bar at the bottom (Home, Movies, Series, Live TV, My List), full-size text and buttons, swipeable featured titles, and poster grids that fit the screen. It works upright or sideways; the player always plays in landscape.
- Live TV plays the channel you tap in a preview at the top; tap **Watch** (or the preview) for full screen. The TV Guide is a button at the top of Live TV.
- In the player, tap the video to show the controls. Extra buttons appear with them: **Guide**, **▲ Channel**, **▼ Channel** on live TV, and **Subtitles** in movies and episodes.
- It's a separate app from the TV version. Pair it with the TV under **Settings → Sync devices** to share sources, keys, favorites and progress.

## Windows (PC and laptop)

**Slate for Windows** runs on Windows 10 and 11. Download and open:

```
https://github.com/dnh254/Slate/releases/download/latest/Slate-Windows.msi
```

- It installs for your user account only, so no admin rights are needed, and adds Slate to the Start menu and desktop. The installer isn't code-signed, so if Windows says *Windows protected your PC*, choose **More info → Run anyway**.
- Sign in with your Slate account: sources, My List, settings and watch progress are shared with your TV and phone.
- It plays through VLC's engine, which comes inside the installer, so nothing else is needed. In the player: **Space** play/pause, **← →** 10 s back/forward, **↑ ↓** volume (on live TV: change channel), **F** or double-click for full screen, **M** mute, **Esc** leave full screen, then the player.
- **Settings → Your videos** picks a folder or drive on the PC; it gets its own tab next to My List (on a USB drive, only while it's plugged in).
- It updates itself: a card appears when a new version is out.
- The TV Guide grid and subtitle downloads/auto-sync are only on the TV and phone apps for now.

The Windows app lives in `desktop/` (Compose for Desktop) and compiles the Android app's data layer (`app/src/main/java/com/tiptv/app/data`) directly.

## Your own videos (USB SSD / flash drive)

Plug a drive into the TV, then in **Settings → Your drive** choose **Allow access to videos** (once). The drive then gets its own tab, named after it, next to **My List**, with its movies and TV shows. The tab appears when the drive is plugged in and disappears when it's removed; its videos aren't mixed into Movies and Series.

- Files named like `Show Name S01E02.mkv` or `Show Name 2x05.mkv` (or inside a `Show Name/Season 1/` folder) are grouped into series and episodes. Everything else is a movie.
- Names like `Movie Title (2019).mkv` match best. With the TMDB add-on on, posters, descriptions and logos are filled in.
- A newly plugged-in drive can take a minute to show up while Android indexes it.
- Prefer a library of only your own files? Add a source of type **My files** instead.

## Cloud sync (TV, phone and tablet)

Keeps sources, favorites, settings, subtitle choices and watch progress the same on all your devices. Everything is encrypted on the device (AES-256) before it's uploaded, so the cloud only stores data it can't read. It uses your own free Firebase project (Spark plan).

### One-time Firebase setup

1. Go to [console.firebase.google.com](https://console.firebase.google.com), choose **Create a project**, name it `Slate`. Google Analytics can be turned off.
2. **Build → Authentication → Get started → Sign-in method:** enable **Email/Password** (for Slate accounts) and **Anonymous** (for pairing codes), and save each.
3. **Build → Firestore Database → Create database.** Pick a location close to you and choose **production mode**.
4. In Firestore, open the **Rules** tab, replace everything with the rules below, and click **Publish**:

   ```
   rules_version = '2';
   service cloud.firestore {
     match /databases/{database}/documents {
       match /groups/{group}/sections/{section} {
         allow get, create, update: if request.auth != null && group.size() >= 30;
       }
       match /pairing/{code} {
         allow get, create, delete: if request.auth != null && code.size() == 64;
       }
       match /users/{uid} {
         allow get, create, update: if request.auth != null && request.auth.uid == uid;
       }
     }
   }
   ```

5. Open **Project settings** (gear icon). Under **General**, copy the **Project ID** and the **Web API key**.
6. In this GitHub repository, open **Settings → Secrets and variables → Actions** and add two repository secrets: `FIREBASE_PROJECT_ID` and `FIREBASE_API_KEY`. Then rebuild: push a change, or use **Actions → Build APK → Run workflow**.

### Using it with an account (recommended)

When Slate opens on a new device, the first screen is **Sign in / Create account**; adding a source comes next, unless the account already has some.

1. On the first device, choose **Create account** and enter an email and a password (8+ characters). Then add your sources as usual.
2. On every other device (phone, tablet, another TV), **Sign in** with the same email and password. It goes straight to your sources, favorites, settings and progress; any sources it already had are kept and shared too.
3. Devices stay signed in. **Settings → Sync devices** has **Sync now**, **Change password** and **Sign out** (stops syncing on that device; it keeps its data).

Your data belongs to the account (the email), not the password: changing it, or resetting a forgotten one with **Forgot password**, keeps everything. The synced data is encrypted with a key that only your signed-in account can fetch (Firestore rules), so other accounts on the project can't read it. **Continue without an account** skips sign-in; you can sign in later in Settings.

### Using it with pairing codes (no account)

1. On the device that has your sources set up (for example the TV), open **Settings → Sync devices → Start syncing from this device**.
2. Choose **Show pairing code**. It shows a code like `ABCD-2345`, valid for 10 minutes.
3. On the phone or tablet, open **Settings → Sync devices**, type the code and choose **Join**. It gets the same sources, favorites, settings and progress. Any sources the phone already had are kept and shared as well.

After that, devices sync by themselves: when the app opens, every few minutes while it's open, a few seconds after you change something, and when you leave the app. Watch progress is merged item by item, so two devices watching different things don't overwrite each other. **Stop syncing here** disconnects one device and leaves the others as they are.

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
| **Episodes & artwork (TheTVDB)** | The reference for TV episode listings: fills in episode titles, descriptions and thumbnails, plus posters, backgrounds and descriptions that TMDB doesn't have. Works with or without TMDB (for shows TVDB goes first, for films TMDB does). TVDB has no user ratings; those come from the IMDb add-on. | An API key from [thetvdb.com](https://thetvdb.com) (Dashboard → API keys). Some keys also need a subscriber PIN. |
| **IMDb ratings (OMDb)** | Shows IMDb ratings under posters, on movie and series pages, and in the Home spotlight. Your provider's own ratings aren't shown. Each title is looked up once and remembered. | A free key from [omdbapi.com](https://www.omdbapi.com/apikey.aspx) (activate it from the email). Matching is exact with the TMDB add-on on. |
| **Watch progress sync (Plex & Jellyfin)** | Sends your position to the server while you watch, marks items as watched when they finish, and reads the server's resume points and watched status. Something you start on your phone shows up in **Continue watching** on the TV, and the other way round. | Nothing. It's on by default. IPTV progress is always kept on the TV. |
| **Subtitles** | Shows subtitles automatically in your language (embedded subtitle tracks, and subtitle files stored next to the video on Plex or Jellyfin). Lets you set text size (small to extra large) and style (outline, shadow or dark box). | Nothing. In a movie or episode, press ▼ to pick a track. |
| **Subtitle downloads (OpenSubtitles)** | Finds subtitles for videos that have none. With **Fetch automatically** on, the player downloads the best match in your language. Or use the **Subtitles** button on a movie or show to choose a file yourself. | A free [opensubtitles.com](https://www.opensubtitles.com) account. Create an API consumer in your profile to get an API key. Signing in is optional and raises the daily download limit. |
| **Subtitle auto-sync** | Lines downloaded subtitles (OpenSubtitles, Plex, Jellyfin files) up with the dialogue. It listens to the speech in the audio while you watch and, after about 2–3 minutes, shifts the subtitles to match. It also fixes the 23.976 / 24 / 25 fps speed mix-up where subtitles slowly drift. It keeps checking as you watch, and remembers the timing for next time. You can also adjust timing by hand in 0.1 s steps. Subtitles built into the video are already in time and aren't touched. | Nothing; it's on by default (Settings → Subtitles → Auto-sync). While on, Dolby/DTS audio in movies is decoded by the app instead of being passed to a soundbar. If the TV can't decode a track that way, the player switches back to passthrough for that video. |
| **Stremio add-ons** | Add-ons installed by address (the link ending in `manifest.json`) add their catalogs as rows on Home, their results to Search, and their links as sources to choose from on a title's page. Installed add-ons and titles you add to My List sync with your account. | The add-on's address. Only add-ons that offer ordinary web links (HTTP, HLS, MP4/MKV) work; torrent and debrid add-ons and links aren't supported. |

### Subtitle menu (movies and episodes)

Press **▼** while watching (or the CC / Menu key) to open it:

- **Tracks:** Off, the subtitles inside the video, and downloaded files.
- **Delay:** with a downloaded file showing, highlight it and press ◀ to show subtitles earlier or ▶ for later (0.1 s per press). Changes are saved for that video.
- **Auto-sync again:** forget the saved timing and match to the dialogue again.
- **Original timing:** undo all timing changes.

## Remote control

| Where | Key | Action |
|---|---|---|
| Anywhere | ▲ ▲ (press twice quickly) | Jump straight to the top bar: Home, Movies, Series, Live TV, TV Guide, My List, then Search and Settings on the right. A single ▲ from the top row of a screen gets there too |
| TV Guide | ◀ / ▶ | Move through shows; the timeline scrolls by itself |
| TV Guide | OK | Show on now: watch live. Past show with ⟲: watch it from catch-up |
| Live player | ▲ / ▼, CH+ / CH− | Previous or next channel (during catch-up: back to live) |
| Live player | ◀ or GUIDE | Open the overlay guide. ▶ moves to the channel's schedule, where you can pick a past show or **Start over** |
| Live player | 0–9 | Jump to a channel number |
| Live player | OK | Show channel info. Press again for the controls (audio and subtitles) |
| Catch-up | OK / ◀ / ▶ | Show the controls and seek |
| Live TV screen | ▲ / ▼ | Highlight a channel; after a moment it plays in the mini player on the right. OK opens it full screen |
| Movie or episode | OK | Play / pause and show the controls (title, seek bar, remaining time, buttons) |
| Movie or episode | ◀ / ▶ | Skip 10 s back / forward. Hold to go faster (30 s, then 1 min steps) |
| Movie or episode | ▲ | Show the controls. ▼ from the seek bar reaches the buttons: play, ±10 s, next episode, audio & subtitles, speed |
| Movie or episode | ▼ (or CC / Menu) | Audio & subtitles menu: audio track, subtitle track, delay, auto-sync |
| Any player | Back | Hide the controls, then leave the player |

## Project layout

```
app/src/main/java/com/tiptv/app/
  data/        Xtream, M3U, XMLTV, Jellyfin and Plex clients, TMDB and OpenSubtitles add-ons,
               plus Store (prefs) and Repo (loaded library)
  ui/          Compose screens: Home, Live TV, TV Guide, Movies, Series, details, Search, Favorites,
               Settings, the player's overlay guide and subtitle menu
  PlayerActivity.kt   Media3 player with live zapping, catch-up, VOD resume and subtitle timing
  SyncAudioSink.kt    Listens to the decoded audio for subtitle auto-sync
  data/SubtitleSync.kt  Subtitle parser (SRT, VTT, ASS) and the dialogue-matching solver
```
