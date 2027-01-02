# Our fixes in code that belongs to Arc or Nuvio

These are repairs, not features. We keep each one only until Arc or the official Nuvio fixes the same problem; then
theirs goes in and ours comes out.

**In the code:** every block is marked `AsafNuvio fix [name]` (with `start` and `end`, or at the end of a single line).
Find them all: `git grep -n "AsafNuvio fix \["`. One fix: `git grep -n "AsafNuvio fix \[sound-check\]"`.

**Exactly what changed, with Arc's original lines:** `git show <commit>` of the entry. To take a fix out, restore those
lines; a marked line may replace one of Arc's (for example `PROBE_ATTEMPTS` was 3), so deleting it is not enough.

**When merging Arc or Nuvio:**
1. Look at what they changed in the files listed below, and search their commits for the words given there.
2. They fixed the same problem: take theirs, remove every block with that name and its tests, and move the entry to
   "Replaced" with their commit. Check the scenario in "How to check" first: theirs must cover it.
3. They changed the same lines for another reason: keep ours on top of theirs, and run the tests listed.
4. Not sure: keep ours and tell Asaf.

## Active

### [sound-check] Dolby and DTS fall off the protected sound output
- **Since:** 2027-01-02, commit `5f83f62e3`. Seen on a Shield with a receiver (report 4D0X0W03).
- **Problem:** Arc's own sound output (IEC 61937, with filler that keeps the receiver locked in a pause or a seek) opens
  only after a check has passed. The check could run while a screen mode switch had the HDMI sound down, or while the
  last film's output was still closing, or be left over from a film that started with the receiver off. The film then
  played on Android's output to its end, and that output loses the sound for a moment at each seek.
- **Our fix:** the check waits for the HDMI link after a mode switch (also the switch back on leaving a film); each film
  gets a whole check of its own, with a quick second try; the first Dolby/DTS sound waits for the answer, 6 seconds at most.
- **Files:** `core/player/AfrSettle.kt` (`soundLinkSettling`, `linkSettling`), `core/player/FrameRateUtils.kt`
  (`lastModeChangeAtElapsed`), `ui/screens/player/iec/IecAudioTrack.kt` (the check),
  `ui/screens/player/iec/IecPassthroughAudioSink.kt` (`waitForSoundCheck`, `soundCheckHolds`),
  `ui/screens/player/PlayerRuntimeControllerInitialization.kt` (one hook).
- **Tests:** `SoundCheckWaitTest`, `AfrSoundLinkTest`.
- **Look for upstream:** IEC probe, `startIec61937Probe`, `iec61937Ready`, `tryDolbyIec`, "no sound after a frame rate
  switch", "sound drops after a seek/pause".
- **How to check:** receiver off, start a film, receiver on, leave and start it again at once; the report must say
  `Passthrough, IEC 61937`, and a line `iec_sound_check_wait` shows when the sound waited.
- **State:** confirmed by Asaf on his Shield, 2027-01-02 (report 431Y245I): about 2 seconds instead of 25.

### [sound-return] No sound when the receiver is turned on in the middle of a film
- **Since:** 2027-01-02, commit `5f83f62e3`.
- **Problem:** when HDMI went away and came back, a Dolby/DTS film already on Android's output was left as it was; the
  player was rebuilt only if it had been decoding to PCM.
- **Our fix:** such a film gets its sound opened again once, unless our own screen mode switch was the cause.
- **Files:** `ui/screens/player/PassthroughOutputReturn.kt` (`reopenAfterReturn`),
  `ui/screens/player/PlayerRuntimeControllerAudioDelayRoutes.kt` (its one caller). Uses `lastModeChangeAtElapsed` of
  [sound-check].
- **Tests:** `PassthroughOutputReturnTest.receiverTurnedOnInTheMiddleOfAFilm_opensTheSoundAgainOnce`.
- **Look for upstream:** `shouldRebuild`, `schedulePassthroughReturnCheck`, `PASSTHROUGH_RETURN`, "receiver turned on".
- **How to check:** start a film with the receiver off, turn it on after a minute.
- **State:** confirmed by Asaf on his Shield, 2027-01-02 (report 431Y245I): about 2 seconds instead of 25. Helps only where the box reports the receiver coming on.

### [sound-count] The film stands still when the receiver is turned on in the middle
- **Since:** 2027-01-02, branch `telegram-storage`.
- **Problem:** the Shield keeps the protected sound output open when HDMI goes away and comes back, and counts the
  played sound from zero again without an error. The picture waited about 25 seconds (report 5H5G274M).
- **Our fix:** a count that fell far behind for half a second opens the sound output again, by Arc's own path for a
  lost output.
- **Files:** `ui/screens/player/iec/IecPassthroughAudioSink.kt` (`headStartedOver`, `reason` of
  `reopenAfterDeadOutput`).
- **Tests:** `SoundCountRestartTest`.
- **Look for upstream:** `reopenAfterDeadOutput`, `head_started_over`, "head restarted".
- **State:** confirmed by Asaf on his Shield, 2027-01-02 (report 431Y245I): about 2 seconds instead of 25.

### [hdr-start] Sound is heard before the picture of an HDR film
- **Since:** 2027-01-02, branch `telegram-storage`.
- **Problem:** the TV goes black while it changes to HDR or Dolby Vision at the first picture; the film started
  meanwhile. Arc holds only after its early switch, which is off.
- **Our fix:** every HDR film stands on its first picture for two seconds in all, once, on a screen with HDR.
- **Files:** `ui/screens/player/FilmHeaderRate.kt` (`hdrStartLeftMs`, `holdFilmForHdrPicture`),
  `PlayerRuntimeController.kt` (`hdrStartHeldFor`).
- **Tests:** `FilmHeaderRateTest`.
- **Look for upstream:** `HDR_HOLD_MS`, `holdFilmForHdrPicture`, `debug.arc.afr.header`.
- **State:** confirmed by Asaf on his Shield, 2027-01-02: picture and sound start together.

### [sound-skip] The receiver goes silent after a few skips
- **Since:** 2027-01-02, branch `telegram-storage`.
- **Problem:** on the protected sound output a skip or a pause is filled with pause bursts; after about four skips in an
  Atmos film Asaf's receiver stayed silent while the app kept sending sound (reports 63517002, 2U1J4Y1H).
- **Our fix:** the filler is encoded silence, also for Atmos. It is Arc's own test option, turned on. The receiver may
  show plain Dolby for a moment during a skip in an Atmos film.
- **Files:** `ui/screens/player/iec/IecPassthroughAudioSink.kt` (`DOLBY_HOLD_SILENCE_DEFAULT`,
  `dolbyHoldAtmosSilenceEnabled`).
- **Tests:** `DolbyIecTest`.
- **Look for upstream:** `dolby_hold`, `DOLBY_HOLD_SILENCE_DEFAULT`, "pause bursts".
- **State:** Asaf compared it with a new output per skip on his Shield and chose this one (report 2J113J1Z, 16 skips).

## Replaced by an upstream fix

None yet.
