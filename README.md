# Tracker Recs

A recommendations **source extension** for Mihon and its forks (Komikku, TachiyomiSY, Yōkai).
It reads nothing itself: it shows titles recommended by your trackers, which you then find in a
normal source (global search or Migrate).

* **MangaBaka** – your personal *For you* list, plus *similar* and *readers also like*
* **AniList** – community recommendations for what you're reading and have read
* Both are merged: a title suggested by both ranks higher
* Ranking uses the trackers' **community rating**, never your own scores
* In Komikku, a title's related section shows similar series and what its readers also like
* *For you* picks you've seen on 3 different days move down to make way for others (can be switched off)
* Placeholder chapters (real numbers and release dates from MangaUpdates where known), so a title in your library can be migrated to a real source with read progress matched by chapter number
* Content setting: choose which content ratings are shown
* Says how fresh the *For you* picks are when it opens; Filter → *Refresh now* fetches new ones
* Sort any list, *For you* included, by popular this week or this month
* *Never show* setting: genres kept out of every list and out of the filter (Boys Love by default)
* Any MangaBaka tag without a tick box can be typed under *Other genres*
* Search and *Similar to* understand long titles like `[Group] Romaji | English [English]`
* Default filters in the settings (sort, type, status, score, chapters, years) for what you browse; a title search ignores them
* Save filters with the save button left of *Filter* in Komikku and TachiyomiSY (Mihon has none)
* Filters: list, sort, type, status (include/exclude), genres (include/exclude), release years, minimum chapters,
  minimum community score, content rating, hide titles already on your lists

## Setup
1. Install the APK, then in the app: Browse → Extensions → trust *Tracker Recs*.
2. Open its settings (⚙):
   * **MangaBaka token**: mangabaka.org → Settings → Developer → Personal access tokens → create one, paste it.
     It is saved in the app's settings on your phone, and left out of the app's backups unless you include
     sensitive settings. Without them, paste it again after restoring a backup.
   * **AniList username**: your profile/list must be public.
3. Browse → Tracker Recs. *Popular* = For you, *Latest* = popular this week, Filter for everything else.
   Pick *Similar to the title you search* in the List filter and search a title to get recommendations for one series.

## Compatibility / maintenance
Built for extensions-lib **1.6** (accepted by every app above as of Dec 2026).
`TrackerRecsSource.kt` and `Filters.kt` are the only files that touch the app API; everything
else is plain Kotlin + OkHttp + org.json. The stub in `stub/` mirrors the exact 1.6 API.
`.github/workflows/compat.yml` checks weekly whether the apps still accept 1.6 (and Mihon's
unreleased `main`), failing early so there is time to move. How to move: `stub/README.md`.

Run `bash scripts/check-compat.sh` locally for the same check.

## Publishing an update
`bash scripts/publish-repo.sh` builds the signed APK and pushes it to the `repo` branch (the store). Bump `extVersion` first.
Store link for the apps: `https://raw.githubusercontent.com/itsLilR/tracker-recs/repo/index.min.json`

## Build
`./gradlew :extension:assembleRelease` (JDK 17+). Release signing reads `signing.properties`
(gitignored) or `KEYSTORE_FILE` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`;
otherwise the debug key is used. Keep the same key, or updates won't install over the old version.

Live tests: `LIVE_API=1 ./gradlew :extension:testDebugUnitTest` runs every filter in every list and checks each result (about 5 minutes; set `ANILIST_USER` to include *For you*). `.github/workflows/live.yml` does this weekly.

## Anime edition (Kanshō / Aniyomi-style apps)
`anime-extension/` is a separate extension, **Anime Tracker Recs** (`eu.kanade.tachiyomi.animeextension.all.animetrackerrecs`),
for anime apps on extensions-lib 16 (Kanshō, Aniyomi and forks). MangaBaka is manga only, so it uses **AniList** (type ANIME,
public GraphQL, no login). Same idea as the manga one: it shows recommendations, you find the title in a real source
(Migrate or global search).

* *Popular* = **For you**: AniList community recommendations seeded from what you're watching, have completed or are rewatching
  (recent entries weigh more), ranked by votes and community rating, never by your own scores; titles on your list are hidden.
  No username set → AniList trending instead of an error. *Latest* = trending now. Search = AniList title search.
* Filter lists: For you, Similar to a title (type it in the search box), Trending, Popular this season, Top rated, Upcoming; plus
  sort, format (TV / movie / OVA / ONA / special), status, genres include/exclude, release years, minimum rating, hide titles on my list.
* Settings: AniList username (public profile), title language, content rating, hide listed, how many titles to base picks on.
* Placeholder episodes numbered 1..aired so far (movies get one), so a library entry can be migrated with progress matched by episode
  number. Playback fails with "Recommendations only. Use Migrate or global search to watch this."
* Build: `./gradlew :anime-extension:assembleRelease` → `anime-extension/build/outputs/apk/release/`. Same signing as the manga
  extension. `anime-stub/` mirrors the app's anime source API (see `anime-stub/README.md`). Bump `extVersion` in
  `anime-extension/build.gradle.kts` for each release.
* Live test: `LIVE_API=1 ./gradlew :anime-extension:testDebugUnitTest` (optional `ANILIST_USER` for For you).
