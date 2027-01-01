# AsafNuvio TV: rules for Claude

This repo is AsafNuvio TV, Asaf's Android TV app (application id `il.asafnuvio.tv`). It is a fork of Nuvio Arc
(ysosrs123/NuvioTV-Fork), which takes official Nuvio TV (NuvioMedia/NuvioTV). It is public: never write anything
private here.

## Talking to Asaf

- He writes in Hebrew; always answer in English.
- Texts he will send to his users are in Hebrew and say "I" (הוספתי), never "we".
- Release notes and Telegram posts: no line starts with English letters, few English words, say "Nuvio" (not "Arc").

## Branches and upstreams

- Base branch: `arc-base`. Work on a feature branch, merge into `arc-base` with `--no-ff`.
- Arc (`main`): merged whole. Official Nuvio TV (`dev`): Arc merges it in batches; between those, cherry-pick
  (`-x`) official fix/perf commits that apply cleanly, and leave conflicting ones for Arc.
- Lite (hackerslash/NuvioTV-Lite) and other forks: ideas only.
- `claude/auto-*` branches come from the daily cloud check (07:00 Israel). Each push gets a test build and a
  Telegram message to Asaf. That check never pushes to `arc-base` and never releases.

## What is ours (keep it through every merge)

- Everything under `app/src/main/java/com/nuvio/tv/asafnuvio/` and every line or block marked with an `AsafNuvio`
  comment. Hooks into Arc's code are small and tagged; keep new ones that way.
- Exception: blocks marked `AsafNuvio fix [name]` are repairs to Arc's or Nuvio's own code, listed in
  `ASAFNUVIO-FIXES.md`. On every merge, check whether upstream now fixes the same problem. If it does, take theirs and
  remove ours as that file says; if in doubt, keep ours and say so in the summary. Mark and list each new one.
- Branding: the app is "AsafNuvio TV"; a lone "Arc" in user text is "AsafNuvio". After taking upstream strings,
  redo the rename. Never touch `about_made_with_love` (it credits Arc's author).
- Look and defaults: `AppTheme.ASAFNUVIO` (default in `ThemeAccess`), the ASAFNUVIO interface experience in
  `V2Appearance`, intro off in `V2AppearancePreferenceStore`, our `ThemeDataStore` constants (screensaver 1 minute,
  dim 70%, black 100) with `asafNuvioThemeOnce` and `keepPreviousDefaults` as a no-op.
- `.github/workflows/asafnuvio-*.yml` are ours. The build writes `local.properties` there (including
  `INTRODB_API_URL`; empty values in such lines silently switch features off).
- Our strings live in `res/values/asafnuvio.xml` and `res/values-iw/asafnuvio.xml` (Hebrew written by Asaf's
  rules). Do not bulk-translate the app.

## Our features (AsafNuvio TV only; keep them working through every merge)

- Identity: name "AsafNuvio TV", our icon and logo, the AsafNuvio theme (the site's blue to purple), set once per
  profile (`AsafNuvioLook`). The in-app updater reads our releases (asaf27064/AsafNuvioTV).
- One-scan sign-in: the sign-in QR leads to the AsafNuvio site, which sets the build up and approves the TV code with
  the viewer's own Nuvio account (`AsafNuvioLink`).
- Free build: started without an account, the app installs the site's free build (add-ons and collections) by itself
  (`AsafNuvioFreeBuild`).
- Screensaver: on after 1 minute; one question per device "which screen is connected" (OLED goes fully black, a
  regular screen dims) (`AsafNuvioScreenAsk`, `ThemeDataStore`).
- Subtitles from the site: the match percentage as a coloured badge, a tapped AI row is taken at once, the AI
  translation's progress, and a short note at an episode's start saying which subtitle was chosen (`AsafNuvioSubs`).
- Telegram (`asafnuvio/telegram/`): the viewer's own Telegram account (QR sign-in, per profile, this device only);
  sources found in their chats, groups and channels by the title's names, with a local index; live broadcasts of their
  channels; all played through a local stream server. Needs the repo secrets `TELEGRAM_API_ID`/`TELEGRAM_API_HASH`.
- Sources page: Arc's Stream choice (sort, filters, "Play the best for this TV", viewing styles). Our own sort bar
  was retired on 2026-12-22 by Asaf's choice; do not bring it back. Ours on top of Arc's: every profile starts on
  Custom, the build's order (`ASAFNUVIO_BUILD_ORDER_FIRST` in `StreamRulesSource`), never on Arc's Recommended.
  `SourceSort.kt` still holds what the player's "closest version" uses (`PlayerBestSource.kt`).
- Arc's own AI translation row in the subtitles list stays hidden (`showTranslateRow` in `SubtitleSelectionOverlay`):
  AI subtitles come from the site. The intro is always Ignition (`V2AppearancePreferenceStore`): Arc of light draws
  Arc's name from `ArcLetteringOutlines`, which our lettering picture does not cover.
- Player: Dolby Vision and HDR films are released when the app leaves and rebuilt on return (a screensaver such as
  Aerial Views takes the box's one Dolby Vision decoder) (`isHdrVideo`, `releaseForBackground`).
- Live TV page (`asafnuvio/livetv/`, in the menu, on by default, a switch in the design settings): while it is on, the
  build's live tiles are off Home (`LiveTv.offHome`) and each channel stands on the page once (`LiveTv.withoutTwins`).
  Only in this app: the build itself stays whole for the regular Nuvio (Asaf, 2027-01-02: no duplicates).
- Sleep timer in the player (`SleepTimer`): minutes, or the end of the episode.
- Skip intro/recap/credits for series through IntroDB (`INTRODB_API_URL` in the build).
- Problem reports go to the AsafNuvio site (`PLAYBACK_REPORTS_BASE_URL` in the build).
- Update notes show as a Markdown list (`AsafNuvioNotes` in `UpdateRepository`).
- More history and plans: `ASAFNUVIO.md`.

## Never

- Never mention, credit or link other Hebrew Kodi/Nuvio builds or their Telegram channels in code, comments or
  commits.
- Never print a stream URL path: debrid and add-on URLs carry the user's key. Host names only.
- Never commit secrets; never read or paste them. Never take another app's keys or IDs.
- Never change a default or a behavior Asaf has not approved; nothing opens to the public without his own yes.
- Never post to the Telegram channel without showing Asaf the exact text and getting his approval first.
- Changes must not affect users who do not use the feature.

## Building and releasing

- Only through GitHub Actions: `gh workflow run asafnuvio-build.yml --ref <branch> -f release=false|true`.
  `release=true` publishes `v1.2.0-an.N`, which the in-app updater installs. Concurrency is per ref with
  cancel-in-progress: a new run on the same branch cancels the running one.
- The signing key is only in the repo secrets. Never build a release locally.
- Release notes: Hebrew Markdown list (`- item` lines; the update dialog renders Markdown), then
  `gh release edit <tag> --notes-file <file>`.
- Poll GitHub sparingly (long sleeps, few calls); heavy polling hits the API rate limit.
- Local checks: `./gradlew :app:testFullDebugUnitTest --tests "com.nuvio.tv.asafnuvio.*"` (JDK 17, e.g.
  Android Studio's jbr). The emulator exists only on Asaf's computer; a cloud session relies on the CI build and
  leaves the emulator check for later.

## Commits

- Say what changed and why, plainly; name Asaf's report when a change comes from one.
- End every commit message with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Features built in the phone app (asaf27064/AsafNuvioMobile) belong here too where they fit, and the other way round.
