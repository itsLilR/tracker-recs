package eu.kanade.tachiyomi.extension.all.trackerrecs

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

// App-facing filter UI. Converted straight into a [Query]; nothing else uses these classes.

internal class ListFilter : Filter.Select<String>("List", ListMode.values().map { it.label }.toTypedArray(), 0)

internal class SortFilter : Filter.Select<String>("Sort (Search / browse)", SORTS.map { it.first }.toTypedArray(), 0)

internal class Check(val value: String, name: String, state: Boolean) : Filter.CheckBox(name, state)

internal class TypeFilter : Filter.Group<Check>(
    "Type",
    TYPES.map { (v, n) -> Check(v, n, v in Query.DEFAULT_TYPES) },
)

internal class StatusFilter : Filter.Group<Check>(
    "Publication status (none ticked = any)",
    STATUSES.map { (v, n) -> Check(v, n, false) },
)

internal class GenreTri(val genre: Genre) : Filter.TriState(genre.name)

internal class GenreFilter(nsfw: Boolean) : Filter.Group<GenreTri>(
    "Genres (tap twice to exclude)",
    GENRES.filter { nsfw || !it.nsfw }.map { GenreTri(it) },
)

internal class YearFrom : Filter.Text("Released from year (e.g. 2015)")
internal class YearTo : Filter.Text("Released up to year")

internal val RATINGS = listOf(null, 60, 70, 75, 80, 85, 90)

internal class MinRatingFilter : Filter.Select<String>(
    "Minimum community rating",
    RATINGS.map { if (it == null) "Any" else "$it+" }.toTypedArray(),
    0,
)

internal class ContentFilter : Filter.Group<Check>(
    "Content rating (18+)",
    listOf(
        Check("safe", "Safe", true),
        Check("suggestive", "Suggestive", true),
        // Only shown when NSFW is on in settings, so 18+ is included by default there
        Check("erotica", "Erotica", true),
        Check("pornographic", "Pornographic", true),
    ),
)

internal class HideListedFilter(state: Boolean) : Filter.CheckBox("Hide titles already on my lists", state)
internal class UseMangaBakaFilter : Filter.CheckBox("Use MangaBaka", true)
internal class UseAniListFilter : Filter.CheckBox("Use AniList", true)

internal fun buildFilters(settings: Settings): FilterList = FilterList(
    buildList {
        add(Filter.Header("\"For you\" and \"Similar\" combine both trackers"))
        add(ListFilter())
        add(SortFilter())
        add(Filter.Separator())
        add(TypeFilter())
        add(StatusFilter())
        add(GenreFilter(settings.nsfw))
        add(YearFrom())
        add(YearTo())
        add(MinRatingFilter())
        if (settings.nsfw) add(ContentFilter())
        add(Filter.Separator())
        add(HideListedFilter(settings.hideListed))
        add(UseMangaBakaFilter())
        add(UseAniListFilter())
    },
)

internal fun FilterList.toQuery(text: String, settings: Settings, defaultMode: ListMode): Query {
    var q = defaultQuery(settings, defaultMode).copy(text = text.trim())
    var modeTouched = false
    for (f in this) {
        when (f) {
            is ListFilter -> {
                modeTouched = f.state != 0
                q = q.copy(mode = ListMode.values()[f.state])
            }
            is SortFilter -> q = q.copy(sort = SORTS[f.state].second)
            is TypeFilter -> q = q.copy(types = f.state.filter { it.state }.map { it.value }.toSet())
            is StatusFilter -> q = q.copy(statuses = f.state.filter { it.state }.map { it.value }.toSet())
            is GenreFilter -> q = q.copy(
                includeGenres = f.state.filter { it.isIncluded() }.map { it.genre },
                excludeGenres = f.state.filter { it.isExcluded() }.map { it.genre },
            )
            is YearFrom -> q = q.copy(yearFrom = f.state.trim().toIntOrNull())
            is YearTo -> q = q.copy(yearTo = f.state.trim().toIntOrNull())
            is MinRatingFilter -> q = q.copy(minRating = RATINGS[f.state])
            is ContentFilter -> q = q.copy(
                contentRatings = f.state.filter { it.state }.map { it.value }.ifEmpty { SAFE_RATINGS },
            )
            is HideListedFilter -> q = q.copy(hideListed = f.state)
            is UseMangaBakaFilter -> q = q.copy(useMangaBaka = f.state)
            is UseAniListFilter -> q = q.copy(useAniList = f.state)
            else -> {}
        }
    }
    // Opening the filter sheet without choosing a list: "For you" if nothing was typed, else search.
    if (!modeTouched) q = q.copy(mode = if (q.text.isBlank()) defaultMode else ListMode.SEARCH)
    if (!settings.nsfw) q = q.copy(contentRatings = SAFE_RATINGS)
    return q
}

internal fun defaultQuery(settings: Settings, mode: ListMode) = Query(
    mode = mode,
    contentRatings = if (settings.nsfw) ALL_RATINGS else SAFE_RATINGS,
    hideListed = settings.hideListed,
)
