package eu.kanade.tachiyomi.extension.all.trackerrecs

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import org.json.JSONArray
import org.json.JSONObject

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

/** Back on "None" once loaded: the filters below then hold the preset's values and can be changed as usual. */
internal class PresetFilter(val presets: List<Preset>) : Filter.Select<String>(
    "Load a preset (replaces the filters below)",
    (listOf(if (presets.isEmpty()) "None saved yet" else "None") + presets.map { it.name }).toTypedArray(),
    0,
)

/** Emptied once saved. */
internal class SavePresetFilter : Filter.Text("Save the filters below as a preset, type a name")

internal class HideListedFilter(state: Boolean) : Filter.CheckBox("Hide titles already on my lists", state)
internal class UseMangaBakaFilter : Filter.CheckBox("Use MangaBaka", true)
internal class UseAniListFilter : Filter.CheckBox("Use AniList", true)

internal fun buildFilters(settings: Settings): FilterList = FilterList(
    buildList {
        add(Filter.Header("\"For you\" shows your picks first, then all other titles matching the filters"))
        add(RefreshFilter())
        // Always there, even with nothing saved: SY's own saved searches go by position
        add(PresetFilter(settings.presets))
        add(SavePresetFilter())
        add(Filter.Separator())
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

// ------------------------------------------------------------------ presets

/** Everything chosen, by name rather than position, so presets survive filters being added, moved or reworded. */
internal fun FilterList.values(): JSONObject {
    val o = JSONObject()
    val include = JSONArray()
    val exclude = JSONArray()
    fun ticked(f: Filter.Group<Check>) = JSONArray(f.state.filter { it.state }.map { it.value })
    for (f in this) {
        when (f) {
            is ListFilter -> o.put("list", ListMode.OFFERED[f.state].name)
            is SortFilter -> o.put("sort", SORTS[f.state].second)
            is TypeFilter -> o.put("types", ticked(f))
            is StatusFilter -> {
                o.put("status", JSONArray(f.state.filter { it.isIncluded() }.map { it.value }))
                o.put("status_not", JSONArray(f.state.filter { it.isExcluded() }.map { it.value }))
            }
            is GenreFilter -> f.state.forEach { g ->
                if (g.isIncluded()) include.put(g.genre.mbTagId.toString())
                if (g.isExcluded()) exclude.put(g.genre.mbTagId.toString())
            }
            is NsfwShowFilter -> o.put("nsfw_show", NsfwShow.values()[f.state].key)
            is OtherGenresFilter -> o.put("other_genres", f.state)
            is YearFrom -> o.put("year_from", f.state)
            is YearTo -> o.put("year_to", f.state)
            is MinChaptersFilter -> o.put("min_chapters", f.state)
            is MinRatingFilter -> o.put("min_rating", RATINGS[f.state] ?: 0)
            is ContentFilter -> o.put("content", ticked(f))
            is HideListedFilter -> o.put("hide_listed", f.state)
            is UseMangaBakaFilter -> o.put("mangabaka", f.state)
            is UseAniListFilter -> o.put("anilist", f.state)
            else -> {}
        }
    }
    return o.put("genres", include).put("genres_not", exclude)
}

/** Sets every filter to what [saved] holds. Filters newer than the preset get their default. */
internal fun FilterList.load(saved: JSONObject, settings: Settings) {
    val defaults = buildFilters(settings).values()
    fun from(key: String) = if (saved.has(key)) saved else defaults
    fun text(key: String) = from(key).optString(key)
    fun flag(key: String) = from(key).optBoolean(key)
    fun set(key: String) = from(key).arr(key).strings().toSet()
    fun tri(value: String, key: String) = when (value) {
        in set(key) -> Filter.TriState.STATE_INCLUDE
        in set("${key}_not") -> Filter.TriState.STATE_EXCLUDE
        else -> Filter.TriState.STATE_IGNORE
    }
    fun tick(f: Filter.Group<Check>, key: String) = set(key).let { on -> f.state.forEach { it.state = it.value in on } }
    for (f in this) {
        when (f) {
            is ListFilter -> f.state = ListMode.OFFERED.indexOfFirst { it.name == text("list") }.coerceAtLeast(0)
            is SortFilter -> f.state = SORTS.indexOfFirst { it.second == text("sort") }.coerceAtLeast(0)
            is TypeFilter -> tick(f, "types")
            is StatusFilter -> f.state.forEach { it.state = tri(it.value, "status") }
            is GenreFilter -> f.state.forEach { it.state = tri(it.genre.mbTagId.toString(), "genres") }
            is NsfwShowFilter -> f.state = NsfwShow.of(text("nsfw_show")).ordinal
            is OtherGenresFilter -> f.state = text("other_genres")
            is YearFrom -> f.state = text("year_from")
            is YearTo -> f.state = text("year_to")
            is MinChaptersFilter -> f.state = text("min_chapters")
            is MinRatingFilter -> f.state = RATINGS.indexOf(from("min_rating").optInt("min_rating")).coerceAtLeast(0)
            is ContentFilter -> tick(f, "content")
            is HideListedFilter -> f.state = flag("hide_listed")
            is UseMangaBakaFilter -> f.state = flag("mangabaka")
            is UseAniListFilter -> f.state = flag("anilist")
            else -> {}
        }
    }
}

/** Puts the preset picked in the filter, if any, into the other filters. */
internal fun FilterList.loadPicked(settings: Settings) {
    val f = filterIsInstance<PresetFilter>().firstOrNull() ?: return
    val picked = f.presets.getOrNull(f.state - 1)
    f.state = 0
    picked?.let { load(it.values, settings) }
}

/** The preset to save if a name was typed, once. */
internal fun FilterList.takeNewPreset(mode: ContentMode): Preset? {
    val f = filterIsInstance<SavePresetFilter>().firstOrNull() ?: return null
    val name = f.state.trim().ifEmpty { return null }
    f.state = ""
    return Preset(name, mode, values())
}
