# Telegram in AsafNuvio TV: the design

Goal: the most stable and fastest Telegram playback possible, straight from the viewer's own Telegram account, with no
server in between.

## Where it plugs in
The official app already has a media-server layer (`data/mediaserver`: Jellyfin, Emby, Plex, Silo). A server there
finds a title by its ids (`lookupTitle`, `findEpisode`), lists playable copies (`candidates`) and prepares playback
(`preparePlayback`). Telegram is one more `ServerProvider`:
- its "library" is the chats the viewer joined;
- `lookupTitle` / `findEpisode` search those chats;
- `preparePlayback` returns the address of the local streaming proxy.

Almost all of it lives in new files under `data/mediaserver/telegram/` and `features/telegram/`, so syncing with the
official Nuvio stays clean. The only shared edits: registering the provider, and its settings screen.

## The library: TDLib
- TDLib, Telegram's official client library (Boost Software License 1.0), through its JSON interface.
- Android builds: the prebuilt `libtdjson.so` of [up9cloud/android-libtdjson](https://github.com/up9cloud/android-libtdjson)
  (MIT; TDLib 1.8.65, June 2026), fetched at build time with a pinned checksum. Later, if needed, TDLib is built from
  source in CI for the newest release.
- `api_id` / `api_hash` of our own app (my.telegram.org), from the CI secrets `TELEGRAM_API_ID` / `TELEGRAM_API_HASH`.
  Never anyone else's.

## Sign-in: QR first
1. The TV shows a QR code (`requestQrCodeAuthentication`).
2. On the phone: Telegram → Settings → Devices → Link Desktop Device → scan. Done.
3. Two-step password, if the account has one: typed once on the TV (or sent from the phone page).
4. Fallback: phone number and code.
The session stays on the device (TDLib's encrypted database). "Disconnect" logs out and deletes it.

## Playback: fast and stable
- A local HTTP server on 127.0.0.1 serves each file to the player with Range requests.
- Reads go to TDLib `downloadFile` with `offset` / `limit` and top priority for the bytes the player asks for now.
- Read-ahead sized from the file's bitrate (size / duration), so a 4K remux and a 720p episode both start fast.
- Several parts in flight at once; a seek cancels what is no longer needed at once.
- The first and the last megabytes (the container's index) are fetched first, so the player opens without waiting.
- A cache limit (by free space) with clean-up (`optimizeStorage`), so the box never fills up.
- Flood-wait and network changes are handled by TDLib; the proxy retries a broken read without failing the stream.

## Finding sources
- For a title: its names in Hebrew and English (and the original one) from TMDB, the year, and for an episode the
  season and episode (S01E02, 1x02, "עונה 1 פרק 2").
- Search: `searchChatMessages` in the viewer's chats (video and document filters) plus `searchMessages` across them,
  results scored by name, year, episode, size and quality, wrong episodes and samples dropped.
- A local index of recent posts per chat, warmed in the background, so a second search is instant.
- The results show in the source list labelled "טלגרם", with quality, size and the channel's name.

## Steps
1. TDLib in the build, sign-in by QR, a settings screen (connected as..., disconnect).
2. The streaming proxy, tested with seeks on large files.
3. Search and matching for movies and episodes; the source list.
4. Polish: cache settings, chosen chats only, Hebrew texts.
