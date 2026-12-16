# YonSound desktop preview · parity & handoff

Baseline: Android production source and existing desktop at main
`3a39d67592bf4c2a8bf7abc7f0ce0a6cd6a40938`. This change does not include the
Android refactor branch or Joko's separate Android patch. There are no changes
to Android source, dependencies, Gradle root or release behavior.

| Android capability | Desktop Studio | Evidence / remaining |
| --- | --- | --- |
| Home, recommendations, recent listening | Adapted into desktop navigation on a three-column canvas; reads shared catalog and local history | Catalog requires network; offline preview verifies UI, not live catalog |
| Search songs, artists, albums, details | All three result lists and artist/album detail implemented | Local title search and UI are offline-testable; perform live catalog smoke on target OS |
| Charts & discover | Apple Music Indonesia and Deezer global sources; chart entry opens normal catalog search | No direct playback of IDs from external charts. Full Android moods, regions and smart mixes still differ |
| Vinyl, synced lyrics, seek, queue, likes | Resizable Lyrics/Queue inspector, synced LRC/LRCLIB, playback bar, move/remove queue, light/dark and reduce motion | UI preview from actual Compose; validate live native audio and lookup separately |
| Radio / audio settings | Uses existing shared queue adapter, mood mode, autoplay, track repeat, volume, speed and sleep timer | MIME still AAC/MP4 for remote JavaFX backend; device compatibility varies. Skips/changes must be tested against legal content on target OS |
| Playlists, library and history | Create/remove playlists, playlist tracks, liked music, album/artist links, existing local JSON preserved, URL/Google import, Rewind summary | Test Google with owner-approved OAuth configuration. No tokens/secrets included. Android-specific folders management and full Rewind stories are not carried over |
| Local music | Pick WAV, MP3, M4A, AAC, AIFF or MP4 in file chooser; existing library and optional adjacent LRC | Actual decoding depends on JavaFX. No background scan, file tagging, online track download manager or cross-device sync |
| Desktop extras | Keyboard commands, compact dock, mini player, resizable queue/lyrics; native packaging workflow | Verify on fresh Windows x64 without preinstalled Java |
| Mobile integrations | Android lock-screen/AOD, Android notification/widgets, Bluetooth permissions | Not directly applicable. Windows media keys, notifications and system tray parity are separate follow-up |
| Advanced Android processing and settings | EQ, normalization, crossfade, silence skip, persistent session/queue restoral, Android routing/settings | Not part of this preview; validate device/codec first |

## Reproduce

- JDK 21 and Gradle 8.11.1: `gradle --project-dir desktop test installDist`.
- Windows: `desktop/build/install/YonSound/bin/YonSound.bat`; Linux/macOS: `desktop/build/install/YonSound/bin/YonSound` with Java 21.
- `--classic` selects the old JavaFX UI for comparison. Keep the same preferences and existing local library.
- `--qa-audio=/path/example.wav --qa-art=/path/cover.png` opens only the supplied local fixture, in temporary app state. Use an adjacent `example.lrc` for timeline marks. Fixture is optional, never shipped as app data. `--qa-render=/path/output --qa-page=VINYL` uses the same Compose UI rendered offscreen at several window sizes. It does **not** prove the OS window, playback or installer. Do not use an ordinary media folder as `--qa-state`.
- Manual Windows workflow and clean install/upgrade/uninstall checks: [Windows preview](windows/README.md). No Store submission, push, remote workflow run, signature, or production publishing in this handoff.
