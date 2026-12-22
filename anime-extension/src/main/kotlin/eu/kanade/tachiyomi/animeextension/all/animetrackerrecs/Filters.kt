package eu.kanade.tachiyomi.animeextension.all.animetrackerrecs

import eu.kanade.tachiyomi.animesource.model.AnimeFilter
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList

// App-facing filter UI. Converted straight into a [Query]; nothing else uses these classes.

internal class ListFilter : AnimeFilter.Select<String>("List", ListMode.values().filter { it != ListMode.SEARCH }.map { it.label }.toTypedArray(), 0)

internal class SortFilter : AnimeFilter.Select<String>("Sort", SORTS.map { it.first }.toTypedArray(), 0)

internal class Check(val value: String, name: String, state: Boolean = false) : AnimeFilter.CheckBox(name, state)

internal class FormatFilter : AnimeFilter.Group<Check>("Format (none ticked = any)", FORMATS.map { Check(it.first, it.second) })

internal class StatusFilter : AnimeFilter.Group<Check>("Status (none ticked = any)", STATUSES.map { (v, n) -> Check(v, n) })

internal class GenreTri(val genre: Genre) : AnimeFilter.TriState(genre.name)

internal class GenreFilter(adult: Boolean) : AnimeFilter.Group<GenreTri>(
    "Genres (tap twice to exclude)",
    GENRES.filter { adult || !it.adult }.map { GenreTri(it) },
)

internal class YearFrom : AnimeFilter.Text("Released from year (e.g. 2015)")
internal class YearTo : AnimeFilter.Text("Released up to year")

internal val RATINGS = listOf(null, 60, 65, 70, 75, 80, 85)

internal class MinRatingFilter : AnimeFilter.Select<String>(
    "Minimum community rating",
    RATINGS.map { if (it == null) "Any" else "$it+" }.toTypedArray(),
    0,
)

internal class HideListedFilter(state: Boolean) : AnimeFilter.CheckBox("Hide titles already on my list", state)

private val LIST_MODES = ListMode.values().filter { it != ListMode.SEARCH }

internal fun buildFilters(settings: Settings): AnimeFilterList = AnimeFilterList(
    buildList {
        add(AnimeFilter.Header("\"For you\" needs your AniList username in the settings; without it you get trending"))
        add(ListFilter())
        add(SortFilter())
        add(AnimeFilter.Separator())
        add(FormatFilter())
        add(StatusFilter())
        add(GenreFilter(settings.adult))
        add(YearFrom())
        add(YearTo())
        add(MinRatingFilter())
        add(AnimeFilter.Separator())
        add(HideListedFilter(settings.hideListed))
    },
)

internal fun AnimeFilterList.toQuery(text: String, settings: Settings, defaultMode: ListMode): Query {
    var q = defaultQuery(settings, defaultMode).copy(text = text.trim())
    var modeTouched = false
    for (f in this) {
        when (f) {
            is ListFilter -> {
                modeTouched = f.state != 0
                q = q.copy(mode = LIST_MODES[f.state])
            }
            is SortFilter -> q = q.copy(sort = SORTS[f.state].second)
            is FormatFilter -> q = q.copy(formats = f.state.filter { it.state }.map { it.value }.toSet())
            is StatusFilter -> q = q.copy(statuses = f.state.filter { it.state }.map { it.value }.toSet())
            is GenreFilter -> q = q.copy(
                includeGenres = f.state.filter { it.isIncluded() }.map { it.genre.name }.toSet(),
                excludeGenres = f.state.filter { it.isExcluded() }.map { it.genre.name }.toSet(),
            )
            is YearFrom -> q = q.copy(yearFrom = f.state.trim().toIntOrNull())
            is YearTo -> q = q.copy(yearTo = f.state.trim().toIntOrNull())
            is MinRatingFilter -> q = q.copy(minRating = RATINGS[f.state])
            is HideListedFilter -> q = q.copy(hideListed = f.state)
            else -> {}
        }
    }
    // Typing in the search box without choosing a list means a plain title search
    if (!modeTouched && q.text.isNotBlank()) q = q.copy(mode = ListMode.SEARCH)
    return q
}

internal fun defaultQuery(settings: Settings, mode: ListMode) = Query(
    mode = mode,
    adult = settings.adult,
    hideListed = settings.hideListed,
)
