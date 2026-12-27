package eu.kanade.tachiyomi.extension.all.trackerrecs

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import java.lang.ref.WeakReference

// App-facing filter UI. Converted straight into a [Query]; nothing else uses these classes.

internal class ListFilter : Filter.Select<String>("List (where titles come from)", ListMode.OFFERED.map { it.label }.toTypedArray(), 0)

internal class SortFilter(default: String) : Filter.Select<String>(
    "Sort by",
    SORTS.map { it.first }.toTypedArray(),
    SORTS.indexOfFirst { it.second == default }.coerceAtLeast(0),
)

internal class Check(val value: String, name: String, state: Boolean) : Filter.CheckBox(name, state)

internal class TypeFilter(ticked: Set<String>) : Filter.Group<Check>(
    "Type",
    TYPES.map { (v, n) -> Check(v, n, v in ticked) },
)

internal class StatusTri(val value: String, name: String, state: Int) : Filter.TriState(name, state)

internal class StatusFilter(included: Set<String>, excluded: Set<String>) : Filter.Group<StatusTri>(
    "Publication status (tap twice to exclude)",
    STATUSES.map { (v, n) ->
        val state = when (v) {
            in excluded -> Filter.TriState.STATE_EXCLUDE
            in included -> Filter.TriState.STATE_INCLUDE
            else -> Filter.TriState.STATE_IGNORE
        }
        StatusTri(v, n, state)
    },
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

internal class YearFrom(year: Int?) : Filter.Text("Released from year, e.g. 2015", year?.toString().orEmpty())
internal class YearTo(year: Int?) : Filter.Text("Released up to year", year?.toString().orEmpty())

internal class MinChaptersFilter(chapters: Int?) : Filter.Text("Minimum chapters, e.g. 50", chapters?.toString().orEmpty())

internal val RATINGS = listOf(null, 60, 70, 75, 80, 85, 90)

internal class MinRatingFilter(default: Int?) : Filter.Select<String>(
    "Minimum community score",
    RATINGS.map { if (it == null) "Any" else "$it+" }.toTypedArray(),
    RATINGS.indexOf(default).coerceAtLeast(0),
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
internal class UseMangaBakaFilter(state: Boolean) : Filter.CheckBox("Use MangaBaka", state)
internal class UseAniListFilter(state: Boolean) : Filter.CheckBox("Use AniList", state)

/**
 * The filter lists the app is holding. It asks for one when a source is opened and keeps it, so a setting
 * changed after that has to be written into it. Only what the setting changed is touched. Filters that a
 * setting adds or removes (content, never show) still need Reset.
 */
internal class HeldFilters(private val build: () -> FilterList) {
    private val held = mutableListOf<WeakReference<FilterList>>()

    /** What the settings said the last time the held lists were looked at. */
    private var seen: FilterList? = null

    @Synchronized
    fun give(): FilterList {
        update()
        return build().also { held += WeakReference(it) }
    }

    @Synchronized
    fun update() {
        val now = build()
        val before = seen
        seen = now
        held.removeAll { it.get() == null }
        if (before != null) held.forEach { list -> list.get()?.let { follow(it, before, now) } }
    }

    private fun follow(mine: List<Any?>, before: List<Any?>, now: List<Any?>) {
        fun List<Any?>.same(f: Filter<*>) = filterIsInstance<Filter<*>>().firstOrNull { it.javaClass == f.javaClass && it.name == f.name }
        for (f in mine.filterIsInstance<Filter<*>>()) {
            val old = before.same(f)?.state ?: continue
            val new = now.same(f)?.state ?: continue
            val state = f.state
            if (state is List<*> && old is List<*> && new is List<*>) {
                follow(state, old, new)
            } else if (old != new) {
                @Suppress("UNCHECKED_CAST")
                (f as Filter<Any>).state = new
            }
        }
    }
}

internal fun buildFilters(settings: Settings): FilterList = FilterList(
    buildList {
        add(Filter.Header("\"For you\" shows your picks first, then all other titles matching the filters"))
        add(RefreshFilter())
        val nsfw = "pornographic" in settings.allowedRatings
        fun offered(kind: GenreKind) = genresFor(kind, nsfw) - settings.neverShow.toSet()
        if (nsfw) add(NsfwShowFilter(settings.nsfwShow))
        add(ListFilter())
        val d = settings.defaults
        add(SortFilter(d.sort))
        add(Filter.Separator())
        add(TypeFilter(d.types))
        add(StatusFilter(d.statuses, d.excludeStatuses))
        add(GenreFilter(if (nsfw) "Story genres" else "Genres", offered(GenreKind.STORY)))
        if (nsfw) add(GenreFilter("NSFW genres", offered(GenreKind.NSFW)))
        if (!nsfw) add(GenreFilter("Mature genres", offered(GenreKind.MATURE)))
        add(Filter.Header("Type any other genre or tag below. Commas between them, - in front to exclude"))
        add(OtherGenresFilter())
        add(YearFrom(d.yearFrom))
        add(YearTo(d.yearTo))
        add(MinChaptersFilter(d.minChapters))
        add(MinRatingFilter(d.minRating))
        if (settings.allowedRatings.size > 1) add(ContentFilter(settings.allowedRatings))
        add(Filter.Separator())
        add(HideListedFilter(settings.hideListed))
        add(UseMangaBakaFilter(settings.useMangaBaka))
        add(UseAniListFilter(settings.useAniList))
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
    if (q.mode == ListMode.SEARCH && q.text.isNotBlank()) q = q.withoutDefaults(settings.defaults)
    // Never outside the content setting; nothing ticked = everything it allows
    q = q.copy(contentRatings = q.contentRatings.filter { it in settings.allowedRatings }.ifEmpty { settings.allowedRatings })
    return q.show(show).without(settings.neverShow)
}

/**
 * Searching for a title by name must find it, so what is still on its default doesn't narrow the search.
 * Filters changed by hand still do.
 */
private fun Query.withoutDefaults(d: Defaults): Query {
    val plain = Query()
    return copy(
        sort = if (sort == d.sort) plain.sort else sort,
        types = if (types == d.types) plain.types else types,
        statuses = if (statuses == d.statuses - d.excludeStatuses) plain.statuses else statuses,
        excludeStatuses = if (excludeStatuses == d.excludeStatuses) plain.excludeStatuses else excludeStatuses,
        yearFrom = yearFrom.takeIf { it != d.yearFrom },
        yearTo = yearTo.takeIf { it != d.yearTo },
        minRating = minRating.takeIf { it != d.minRating },
        minChapters = minChapters.takeIf { it != d.minChapters },
    )
}

internal fun defaultQuery(settings: Settings, mode: ListMode) = plainQuery(settings, mode).show(settings.nsfwShow).without(settings.neverShow)

private fun plainQuery(settings: Settings, mode: ListMode): Query {
    val d = settings.defaults
    return Query(
        mode = mode,
        // The Latest tab is its own order
        sort = if (mode == ListMode.TRENDING_7D) Query().sort else d.sort,
        types = d.types,
        statuses = d.statuses - d.excludeStatuses,
        excludeStatuses = d.excludeStatuses,
        yearFrom = d.yearFrom,
        yearTo = d.yearTo,
        minRating = d.minRating,
        minChapters = d.minChapters,
        contentRatings = settings.allowedRatings,
        hideListed = settings.hideListed,
        useMangaBaka = settings.useMangaBaka,
        useAniList = settings.useAniList,
    )
}
