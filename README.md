# Lantern TV US · 2.54

## New in 2.54

- Home reuses featured shelves and franchise collections when you return to an unchanged library. Large movie and TV grids prepare rows in the background.
- Featured artwork has stronger text contrast. Compact layouts give actions, team names and video controls more room.
- Guide highlights rank each event group once. Failed poster requests respect the network client’s cooldown.
- Videos with an unknown duration keep Resume without showing a guessed percentage.

Install LanternTV-US-v2.54.apk over v2.53 to keep your settings.

## New in 2.34

- Tap Trailer on a movie or show to view it in Lantern. Direct video previews use a separate player and YouTube uses its embedded player. Close or Back returns to details. Some publishers disable embedded playback.
- Tap a cast member or type a name and select Find actor. Lantern combines provider cast data with matching credits from TMDB when configured, otherwise Apple movie search and TVmaze. Only the requested actor name is used as the search term. Your IPTV login and library are not sent to the credit services.
- Results show available matches in loaded categories. Credits can be incomplete, especially for alternate titles or missing years. Local matches stay available when a lookup fails.

## Version 2.33

## New in 2.33

- Home leads with Continue Watching and channel shortcuts. For You matches loaded genres from Continue Watching and My List on this device.
- Live TV keeps channels beside the picture on landscape tablets. More opens categories, Multi-View and the guide. Tap a future listing to set a reminder. Full Screen opens the player, where More includes audio tracks, picture size and picture-in-picture.
- Movies and TV Shows have featured banners, genres and a sort menu. Watch progress belongs to individual titles and episodes.
- Sports and Home share one score visibility preference. Pick favorite teams using the star on a game.
- Settings → General → Start on controls startup. Last screen remains the default. Accessibility holds captions and large text. Watch on TV holds receiver preferences. Simple Mode has been removed.
- The Android checks workflow retains demo screenshots for seven days. Robolectric does not render decoded video frames. Verify real video, TV handoff and network behavior on hardware.

## Changes in 2.32

- Roku and DLNA sessions stay active during status checks. Use Back to tablet to stop the TV. Direct casting still sends the complete stream address to the receiver. Choose trusted devices and apps.
- Movies and TV Shows can load beyond the first two English categories. Empty category results trigger a full-list request. Slow or unavailable providers can still produce partial results. Pick a category directly to retry it.
- Provider series IDs separate episodes, bookmarks and playback history for shows with identical names. Imported shows without IDs still use their titles.
- Game notifications wait for channel loading before tuning. Denied notifications and scheduling errors no longer report success.
- HTTP and HTTPS provider addresses, playback and guide refresh remain supported.

## Install

Open a newer APK signed with the same key on the tablet and tap Update. Keep the old installation to preserve local settings. For a first install, allow My Files to install apps if prompted, install, then revoke that permission. Android 8 or newer is required. Build a debug APK using the instructions below. It includes no provider subscription.

New installations start in demo mode with original looping shorts, fictional schedules and sample scores. On an upgrade, select Home to see the new dashboard. Use Settings → Advanced for provider sign-in, imports, Smart Buffer, guide refresh and skip markers. The optional four-digit PIN prevents accidental settings changes. Record it before leaving Advanced. There is no recovery service.

## Live TV recovery

After login, Live TV has up to 12 seconds before the other libraries and guide refresh start. After a dropped connection the app retries the full lineup once, then tries recognized US groups if available, within the Live TV deadline. Results can be incomplete. Use Retry on Live TV to request the full list again. Partial group results can supplement saved channels without replacing the saved list.

## Startup

The account check has an 18-second deadline. After authentication and local account setup the main tabs open. Live TV gets up to 60 seconds and each on-demand section gets up to 120 seconds independently. If Live TV is unavailable, choose Try again on that tab. When a request expires, Lantern interrupts its worker, asks the connection to disconnect and discards late results. A slow Live TV refresh cannot switch you away from Movies.

Remember login also enables an encrypted, account-specific channel cache in the app cache directory after a successful channel download. The first upgrade still needs one successful load to populate it. On later launches after authentication, saved channels can appear while a fresh list downloads. The system can evict this cache. A failed refresh leaves saved channels available. Sign out from a connected account to remove its cache.

Tests use a blocked catalog response to check navigation and a separate blocked worker to verify the timeout. Android Keystore caching, your actual account and tablet behavior still need a device check.

## New in 2.1

- On Home tap Search everything. Try Packers FOX, a program title, or a movie. Choose Channels, Programs, Movies or TV Shows to narrow the results. Search runs on the device against loaded categories and guide data. Only a limited set of matches is returned. Narrow a broad search to see more. Upcoming programs open the system calendar. Save an alert there.
- Home remembers up to ten distinct channels, stored as IDs and resolved against the available lineup. Recent history starts when you tune in this version. The first channel appears as Last watched, then Recently watched appears after a second channel.
- Full-screen live video has a Channels strip with All, Favorites and Recent. Browse without tuning. Select a card to change the channel, or tap Back to close the strip. The separate Guide button opens channel search.
- Tap Live, My teams or a league in Live Scores. For a supported game tap Game stats on the card to open its team and player breakdown. Data availability depends on the sport and event. The original manual picker remains available in the live player.
- XMLTV program subtitles, categories and supported HTTP or HTTPS artwork are retained. For a newly supplied guide, tap Settings → Advanced → Refresh guide. Event highlights favor saved channels, artwork and programs listed on multiple stations. Guide artwork can load from the image host named by your provider.
- A favorite team's live game can take the Home banner when a team matchup is recognized in the guide. Otherwise the banner prefers entertainment highlights, then sports, then your on-demand library. Check the channel name since matching is approximate.

## Find a game or event

- With an imported channel list, Home checks the unofficial ESPN scoreboard. In-progress games refresh roughly every 30 seconds in the foreground. Other leagues are checked every three minutes. Games, logos and broadcasts may be missing, delayed or regional. Home requests football, basketball, baseball, hockey, MLS, Premier League, UFC, Formula 1 and NASCAR. Non-team events may only have a title and status. Coverage outside the original seven leagues is experimental.
- Tap Teams to favorite a team. Hide scores suppresses score numbers on Home and the optional player ticker. Settings → Sports enables the ticker. For detailed statistics, open Stats in live playback and choose a supported league and game.
- A single matching live guide entry for both team names can open directly. Otherwise Find channel offers network candidates or the full guide. Check the listed program. Similar team names, blackouts and inaccurate provider schedules can still cause mismatches.
- Trending sports and events are local guide highlights selected from English titles. These are not popularity rankings. Without matching XMLTV entries these rows may be absent. The guide supplies channel, title and available images. No separate entertainment artwork or popularity service is connected.
- Tap Remind Me for an upcoming game and allow notifications. Upcoming game durations default to three hours. Demo times are illustrative.
- Movie and TV sort cycles through provider order, alphabetical, year and date added or updated. Metadata depends on the provider. Missing posters use provider art first and then TVmaze or eligible Wikimedia results. If a reliable match is unavailable, a readable title remains.

## Check at home

1. Refresh the guide in Advanced. Open Home during a game and compare two successive updates with a trusted scoreboard. Select Teams and mark a favorite. Toggle Hide scores and check the ticker disappears.
2. Check the network before tuning. Open Guide in the full-screen player, browse without selecting and close it. Confirm the same channel continues. Test Channel + and Channel − and star a channel.
3. Save a reminder for an upcoming program in the calendar. Confirm its local time, network and alert. Check that opening a live event plays the listed channel.
4. Verify Settings → Accessibility and Watch on TV, then rotate the tablet with larger menus enabled.

## Xtream Codes

Open Settings → Advanced → Xtream Codes. Enter the full server address, optional port, username and password on the tablet. Include http:// if your provider uses HTTP. A hostname alone defaults to HTTPS. Tap Test connection, then Sign in. HTTP sends credentials without transport encryption. Remember login stores credentials encrypted using Android Keystore. Enable it to sign in automatically and refresh the guide after closing the app. Sign out and forget login removes the account and restores demo mode.

US channels and English or US movie and series categories load after authentication. Episodes load when opening a series. Explicit country data takes priority over US category labels. Missing US tags can hide titles. Use direct Cast only with trusted receivers since Xtream stream URLs contain credentials.

Four additional automated tests cover the login dialog, endpoint formatting, rejection and simulated provider listings. Actual provider compatibility and physical device behavior remain unverified.

## Build from source

Unzip and open LanternTV in Android Studio. Use JDK 17, Android SDK 35, Build Tools 34.0.0 and Gradle 8.9 via the included wrapper. Let Gradle sync with Google and Maven Central. Run on a tablet or use:

    ./gradlew assembleDebug testDebugUnitTest

On Windows use gradlew.bat. The APK is under app/build/outputs/apk/debug. The debug key is local to the build machine. A rebuild with a different key requires uninstalling the earlier APK, which removes its data. No signing key is in the ZIP.

## Add authorized content

Settings → Advanced → Provider setup opens the Android document picker. Use UTF-8 files up to 64 MiB. The app copies imported files to private app storage. Treat them as sensitive. Clear app storage to erase them. Use offline demo keeps saved imports for later.

- Channels accept extended M3U or M3U8 lists of absolute HTTP or HTTPS stream URLs. Match tvg-id to XMLTV channel IDs. An HLS media manifest is a stream, so include its address as a channel in the list. Custom request headers, DRM and embedded user information in playlist URLs are outside this preview. Media3 handles supported progressive, HLS and DASH media subject to device codecs.
- Optional XMLTV accepts plain or gzip XML with programme entries with start, stop and title. Use YYYYMMDDhhmmss +0000 or a numeric timezone offset. Refresh guide rereads the selected file, including an updated file exposed through a document provider. Import a replacement if the file moves. The app keeps the next 48 hours in memory.
- On demand uses an independent JSON file adapter. Each array entry is one movie or episode. Replace the placeholder with an authorized HTTP or HTTPS media address before importing. No channel-name guessing.

```json
[
  {"country":"US","title":"My movie","version":"movie-cut-1","url":"<HTTP or HTTPS MP4>","genre":"Family","description":"A short film","introMs":[0,5000],"creditsMs":[40000,45000],"postMs":45000},
  {"origin_country":["US"],"show":"My series","season":1,"episode":1,"title":"Arrival","version":"episode-1-cut-A","url":"<HTTP or HTTPS HLS>","mime":"application/x-mpegURL"}
]
```

Use immutable, unique version IDs per actual edit. The key also includes the URL, so refreshed signed links can reset progress and overrides. Marker pairs are start inclusive and end exclusive in milliseconds. Supply only verified times. postMs is the first post-credits scene. Missing markers cause no automatic jump. Manual overrides accept seconds, m:ss or h:mm:ss after duration is known. Off disables a marker. Reset restores the original. Markers operate on seekable tablet playback. No audio detection. Imported titles use local fallback illustrations.

For a provider-specific adapter, supply redacted documentation or sample catalog responses showing authentication type, pagination, movie and episode IDs, seasons, playback URL resolution, expiry, MIME types, artwork rights, version IDs and marker units. Leave out passwords, tokens and live links.

## TV check at home

1. Put the Galaxy tablet with Google Play services and a Google Cast receiver on the same Wi-Fi without guest isolation. Use a permitted HTTPS MP4 reachable by both, then a receiver-compatible HLS channel. The offline files cannot be sent by URL.
2. Play the movie locally. At 0:15 tap Watch on TV and select the TV. Confirm the tablet video and sound stop, only the TV plays, and Lantern names the TV. Wait 10 seconds, then tap Back to tablet. Verify the TV stops and the tablet continues near 0:25.
3. Reopen the chooser. The last successful TV should be starred and listed first when available. Repeat with a live channel and confirm the same channel returns at the live edge. For a single-connection provider, inspect its session dashboard for overlap.
4. To test failure, start a handoff and switch off the receiver before it loads. Confirm the tablet position is retained. If Lantern cannot confirm the receiver stopped, stop the TV manually and tap Watch on tablet. Try again after reconnecting.
5. For mirroring, swipe down twice on a supported Galaxy tablet, choose Smart View, approve the TV, play a demo and disconnect in Quick Settings. Mirroring shares the whole screen. Direct Cast uses the Google default receiver, which controls its own buffer and must support the media, network access and CORS. Roku and DLNA have separate controls. For Fire TV, use a compatible receiver or screen mirroring.

## Playback checks

- Settings → Advanced → Test poor connection in demo mode deliberately blocks two MP4 reads for 8.5 seconds each. Keep the test playing without seeking. Look for two rebuffer events, the larger-buffer notice, then recovery. Reopen to repeat. The clip is single-quality. Test quality reduction on a real multivariant stream. After two stalls the tablet requests up to 720p and 1.8 Mbps where possible. Real stream preferences persist. The app schedules three retries after fatal failures, at 1, 2.5 and 5 seconds. Media3 can also retry individual reads.
- For a real reconnect check, interrupt Wi-Fi during a live stream until the buffer empties. Restore Wi-Fi during retries. Repeat with Wi-Fi off until Try again appears, then reconnect and retry.
- Open Harbor Patrol, play an episode and tap Undo after the intro. Verify playback returns without another immediate skip. Set manual intro bounds in Settings, replay, then reset. Enable auto-skip credits. Verify the last three seconds remain and Cancel prevents the next episode. Try Captions → English and each caption size.


## Verification

The local JVM and Android 14 Robolectric suite covers playlists, guide, region and category rules, provider responses, match selection, score parsing, event timing, logo import, saved titles, progress, markers, Undo, next episode, retry policy and simulated route changes. The screenshots use Robolectric native graphics. It does not decode live video, so the player may show Loading. No physical Samsung, Google Cast receiver, Android emulator, production IPTV login, calendar alert, live data synchronization or real network interruption was verified here.

## HTTP support

Xtream login, provider guide refresh, imported IPTV URLs and tablet playback accept HTTP and HTTPS. The tests cover HTTP endpoint formatting and complete a login and XMLTV refresh against a local HTTP server. Provider playback and TV receiver behavior still require device testing.
