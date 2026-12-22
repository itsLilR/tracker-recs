# Anime source API stub (extensions-lib 16)

Compile-only copy of the anime source API that Kanshō (and Aniyomi-style forks) provide at runtime.
It mirrors Kanshō's `source-api` (`eu.kanade.tachiyomi.animesource`): same package names, same
signatures, same default-vs-abstract members, with bodies replaced by `throw Exception("Stub!")`.
Nothing here ends up in the APK. `androidx.preference` and `NetworkHelper` come from `:stub`.

Only what the extension can use is declared. App-only additions (related-anime helpers, Komikku
extras) are deliberately left out. When the app's API changes, update these files from
`source-api/src/commonMain/kotlin/eu/kanade/tachiyomi/animesource` and fix what no longer compiles.
