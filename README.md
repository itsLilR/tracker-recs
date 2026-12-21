# Tracker Recs

A recommendations **source extension** for Mihon and its forks (Komikku, TachiyomiSY, Yōkai).
It reads nothing itself: it shows titles recommended by your trackers, which you then find in a
normal source (global search or Migrate).

* **MangaBaka** – your personal *For you* list, plus *similar* and *readers also like*
* **AniList** – community recommendations for what you're reading and have read
* Both are merged: a title suggested by both ranks higher
* Ranking uses the trackers' **community rating**, never your own scores
* Placeholder chapters (real numbers and release dates from MangaUpdates where known), so a title in your library can be migrated to a real source with read progress matched by chapter number
* Content setting: SFW (safe, suggestive, erotica) or NSFW only (pornographic)
* Filters: list, sort, type, status, genres (include/exclude), release years, minimum rating,
  content rating, hide titles already on your lists

## Setup
1. Install the APK, then in the app: Browse → Extensions → trust *Tracker Recs*.
2. Open its settings (⚙):
   * **MangaBaka token**: mangabaka.org → Settings → Developer → Personal access tokens → create one, paste it.
     It is stored only in the app's settings on your phone.
   * **AniList username**: your profile/list must be public.
3. Browse → Tracker Recs. *Popular* = For you, *Latest* = trending this week, Filter for everything else.
   Pick *Similar to a title* in the List filter and type a title to get recommendations for one series.

## Compatibility / maintenance
Built for extensions-lib **1.6** (accepted by every app above as of Dec 2026).
`TrackerRecsSource.kt` and `Filters.kt` are the only files that touch the app API; everything
else is plain Kotlin + OkHttp + org.json. The stub in `stub/` mirrors the exact 1.6 API.
`.github/workflows/compat.yml` checks weekly whether the apps still accept 1.6 (and Mihon's
unreleased `main`), failing early so there is time to move. How to move: `stub/README.md`.

Run `bash scripts/check-compat.sh` locally for the same check.

## Publishing an update
`bash scripts/publish-repo.sh` builds the signed APK and pushes it to the `repo` branch (the store). Bump `extVersion` first.
Store link for the apps: `https://raw.githubusercontent.com/lilrajoo/tracker-recs/repo/index.min.json`

## Build
`./gradlew :extension:assembleRelease` (JDK 17+). Release signing reads `signing.properties`
(gitignored) or `KEYSTORE_FILE` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`;
otherwise the debug key is used. Keep the same key, or updates won't install over the old version.

Live API test: `LIVE_API=1 ./gradlew :extension:testDebugUnitTest` (optional `ANILIST_USER`, `MANGABAKA_TOKEN` env vars).
