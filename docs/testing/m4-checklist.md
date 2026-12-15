# Milestone 4 (Walkman) phone checklist

APK: `dist/DumbBo-m4.apk` (install with `adb install -r`, do NOT sideload from a browser: Android 13+ greys out the notification-access toggle for such installs; if that happens: Settings > Apps > DumbBo > ⋮ > Allow restricted settings).

1. Swipe Home to page 2: a Walkman body outline (PHONES label, top buttons, ribbed dial) holds the cassette, album art, title/artist, progress bar with times and the control row. Nothing of the player is outside the outline.
2. Page 1: above the dock, ONE cassette outline holds the album-art thumbnail, `TITLE - ARTIST`, the reel window and the rewind / play-pause / fast-forward / repeat strip. Tapping the body opens page 2; tapping a button acts without leaving page 1.
3. No notification access yet: page 2 says WALKMAN NEEDS NOTIFICATION ACCESS + ALLOW ACCESS; the mini cassette says TAP TO SET UP. ALLOW ACCESS opens DumbBo's own toggle (or the list of apps as fallback). Grant it. DumbBo does not read your notifications in this milestone.
4. Play something in Spotify: art, title, artist, progress and the reel (spokes turn clockwise, 40 degrees per second while playing, still when paused) appear on both cassettes.
5. Controls on page 2: play/pause, previous/next (dashed = unavailable), -15s/+15s change the position; the progress bar follows.
6. Pause Spotify: reels stop; the title stays. Close Spotify entirely: NOTHING PLAYING + OPEN SPOTIFY.
7. Open All Apps or Settings: reels are not spinning in the background (battery). Return: they resume.
8. Normal mode: DumbBo shows nothing of its own.
9. Themes Paper and AMOLED; large font (Settings > Display > Font size largest): nothing clipped, cassette never disappears.
10. Onboarding (Settings > reset or fresh install): 4th step asks for notification access, skippable.
Known/unverified: the Live Caption overlay of your phone can cover part of the screen in screenshots; album art from other music apps is ignored (Spotify only).
