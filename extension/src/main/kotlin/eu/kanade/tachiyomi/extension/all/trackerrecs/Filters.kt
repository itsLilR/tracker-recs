package eu.kanade.tachiyomi.extension.all.trackerrecs

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

// App-facing filter UI. Converted straight into a [Query]; nothing else uses these classes.

internal class ListFilter : Filter.Select<String>("List (where titles come from)", ListMode.OFFERED.map { it.label }.toTypedArray(), 0)

internal class SortFilter : Filter.Select<String>("Sort by", SORTS.map { it.first }.toTypedArray(), 0)

internal class Check(val value: String, name: String, state: Boolean) : Filter.CheckBox(name, state)

internal class TypeFilter : Filter.Group<Check>(
    "Type",
    TYPES.map { (v, n) -> Check(v, n, v in Query.DEFAULT_TYPES) },
)

internal class StatusTri(val value: String, name: String) : Filter.TriState(name)

internal class StatusFilter : Filter.Group<StatusTri>(
    "Publication status (tap twice to exclude)",
    STATUSES.map { (v, n) -> StatusTri(v, n) },
)

internal class GenreTri(val genre: Genre) : Filter.TriState(genre.name)

internal class GenreFilter(title: String, genres: List<Genre>) : Filter.Group<GenreTri>(
    "$title (tap twice to exclude)",
    genres.map { GenreTri(it) },
)

internal class NsfwShowFilter(default: NsfwShow) :
    Filter.Select<String>("Doujinshi or manga", NsfwShow.values().map { it.label }.toTypedArray(), default.ordinal)

/** For genres that aren't ticked above; see [OtherGenres]. */
internal class OtherGenresFilter : Filter.Text("Other genres, e.g. Vampires, -Zombies")

internal class YearFrom : Filter.Text("Released from year, e.g. 2015")
internal class YearTo : Filter.Text("Released up to year")

internal class MinChaptersFilter : Filter.Text("Minimum chapters, e.g. 50")

internal val RATINGS = listOf(null, 60, 70, 75, 80, 85, 90)

internal class MinRatingFilter : Filter.Select<String>(
    "Minimum community score",
    RATINGS.map { if (it == null) "Any" else "$it+" }.toTypedArray(),
    0,
)

private val RATING_NAMES = mapOf(
    "safe" to "Safe",
    "suggestive" to "Suggestive",
    "erotica" to "Erotica",
    "pornographic" to "Pornographic",
)

/** Only the ratings the content setting allows, all ticked. */
internal class ContentFilter(allowed: List<String>) : Filter.Group<Check>(
    "Content rating",
    allowed.map { Check(it, RATING_NAMES[it] ?: it, true) },
)

/** Unticked again by the source once used, so it only ever refreshes once. */
internal class RefreshFilter : Filter.CheckBox("Refresh now (don't use saved picks)", false)

internal class HideListedFilter(state: Boolean) : Filter.CheckBox("Hide titles already on my lists", state)
internal class UseMangaBakaFilter : Filter.CheckBox("Use MangaBaka", true)
internal class UseAniListFilter : Filter.CheckBox("Use AniList", true)

internal fun buildFilters(settings: Settings): FilterList = FilterList(
    buildList {
        add(Filter.Header("\"For you\" shows your picks first, then all other titles matching the filters"))
        add(RefreshFilter())
        val nsfw = "pornographic" in settings.allowedRatings
        fun offered(kind: GenreKind) = genresFor(kind, nsfw) - settings.neverShow.toSet()
        if (nsfw) add(NsfwShowFilter(settings.nsfwShow))
        add(ListFilter())
        add(SortFilter())
        add(Filter.Separator())
        add(TypeFilter())
        add(StatusFilter())
        if (nsfw) add(GenreFilter("NSFW genres", offered(GenreKind.NSFW)))
        add(GenreFilter(if (nsfw) "Story genres" else "Genres", offered(GenreKind.STORY)))
        if (!nsfw) add(GenreFilter("Mature genres", offered(GenreKind.MATURE)))
        add(Filter.Header("Type any other genre or tag below. Commas between them, - in front to exclude"))
        add(OtherGenresFilter())
        add(YearFrom())
        add(YearTo())
        add(MinChaptersFilter())
        add(MinRatingFilter())
        if (settings.allowedRatings.size > 1) add(ContentFilter(settings.allowedRatings))
        add(Filter.Separator())
        add(HideListedFilter(settings.hideListed))
        add(UseMangaBakaFilter())
        add(UseAniListFilter())
    },
)

internal fun FilterList.toQuery(text: String, settings: Settings, defaultMode: ListMode, tags: () -> List<OtherGenres.Tag> = { emptyList() }): Query {
    var q = plainQuery(settings, defaultMode).copy(text = text.trim())
    var show = settings.nsfwShow
    var modeTouched = false
    for (f in this) {
        when (f) {
            is ListFilter -> {
                modeTouched = f.state != 0
                q = q.copy(mode = ListMode.OFFERED[f.state])
            }
            is SortFilter -> q = q.copy(sort = SORTS[f.state].second)
            is TypeFilter -> q = q.copy(types = f.state.filter { it.state }.map { it.value }.toSet())
            is StatusFilter -> q = q.copy(
                statuses = f.state.filter { it.isIncluded() }.map { it.value }.toSet(),
                excludeStatuses = f.state.filter { it.isExcluded() }.map { it.value }.toSet(),
            )
            is GenreFilter -> q = q.copy(
                includeGenres = q.includeGenres + f.state.filter { it.isIncluded() }.map { it.genre },
                excludeGenres = q.excludeGenres + f.state.filter { it.isExcluded() }.map { it.genre },
            )
            is OtherGenresFilter -> if (f.state.isNotBlank()) {
                val (include, exclude) = OtherGenres.parse(f.state, tags, if ("pornographic" in settings.allowedRatings) BLOCKED_TAGS_NSFW else BLOCKED_TAGS)
                include.firstOrNull { g -> settings.neverShow.any { it == g || g.mbTagId in it.subTags } }?.let {
                    throw ApiException("\"${it.name}\" is hidden. Untick it under Never show in this extension's settings to see it.")
                }
                q = q.copy(includeGenres = (q.includeGenres + include).distinct(), excludeGenres = (q.excludeGenres + exclude).distinct())
            }
            is NsfwShowFilter -> show = NsfwShow.values()[f.state]
            is YearFrom -> q = q.copy(yearFrom = f.state.trim().toIntOrNull())
            is YearTo -> q = q.copy(yearTo = f.state.trim().toIntOrNull())
            is MinChaptersFilter -> q = q.copy(minChapters = f.state.trim().toIntOrNull()?.takeIf { it > 0 })
            is MinRatingFilter -> q = q.copy(minRating = RATINGS[f.state])
            is ContentFilter -> q = q.copy(
                contentRatings = f.state.filter { it.state }.map { it.value },
            )
            is HideListedFilter -> q = q.copy(hideListed = f.state)
            is UseMangaBakaFilter -> q = q.copy(useMangaBaka = f.state)
            is UseAniListFilter -> q = q.copy(useAniList = f.state)
            else -> {}
        }
    }
    // List left on its default: "For you" if nothing was typed, else a title search.
    if (!modeTouched) q = q.copy(mode = if (q.text.isBlank()) defaultMode else ListMode.SEARCH)
    // Never outside the content setting; nothing ticked = everything it allows
    q = q.copy(contentRatings = q.contentRatings.filter { it in settings.allowedRatings }.ifEmpty { settings.allowedRatings })
    return q.show(show).without(settings.neverShow)
}

internal fun defaultQuery(settings: Settings, mode: ListMode) = plainQuery(settings, mode).show(settings.nsfwShow).without(settings.neverShow)

private fun plainQuery(settings: Settings, mode: ListMode) = Query(
    mode = mode,
    contentRatings = settings.allowedRatings,
    hideListed = settings.hideListed,
)
