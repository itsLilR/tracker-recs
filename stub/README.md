# Source API stub (tachiyomix 1.6)

Compile-only copy of the source API that the apps (Mihon, Komikku, SY, Yōkai) provide at runtime.
It mirrors Mihon **v0.21.3** (`source-api`, extensions lib **1.6**). Nothing here ends up in the APK.

Only members that exist in lib 1.6 are declared, so the extension cannot call anything an app
on 1.6 lacks. Members marked `@since tachiyomix 1.7` (SManga.genres, trackers, banner, …) are
deliberately left out until the apps ship 1.7.

One exception: `HttpSource` also declares Komikku's related-titles members. The extension only
overrides them, so apps without them are unaffected.

When a new lib version ships: update these files from Mihon's `source-api` at the release tag,
bump `extLib` in `extension/build.gradle.kts`, and fix whatever `TrackerRecsSource.kt` no longer
compiles against. The rest of the code never touches this API.
