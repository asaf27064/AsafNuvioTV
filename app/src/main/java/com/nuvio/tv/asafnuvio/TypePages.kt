package com.nuvio.tv.asafnuvio

import android.content.Context
import com.nuvio.tv.data.local.CollectionsDataStore
import com.nuvio.tv.domain.model.AddonCatalogCollectionSource
import com.nuvio.tv.domain.model.Collection
import com.nuvio.tv.domain.model.CollectionFolder
import com.nuvio.tv.domain.model.CollectionSource
import com.nuvio.tv.domain.model.FolderViewMode
import com.nuvio.tv.domain.model.TmdbCollectionMediaType
import com.nuvio.tv.domain.model.TmdbCollectionSource
import com.nuvio.tv.domain.model.TraktCollectionSource
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf

/**
 * "Movies" and "Series" pages in the side menu (Asaf, 2026-12-25: films apart from series, "קטלוגים של סרטים יהיו
 * בסרטים וסדרות בסדרות"). Not a second Home, which a small box could not hold: a page is a folder made up of the rows
 * of the profile's first collection that hold its type, then the profile's collections with only the folders that have
 * something of the type. A folder opened from the page shows only its rows of that type.
 */
object TypePages {
    enum class Kind(val id: String) { MOVIES("movies"), SERIES("series") }

    const val MOVIES_ROUTE = "asafnuvio_movies"
    const val SERIES_ROUTE = "asafnuvio_series"
    const val FOLDER_ID = "page"
    private const val PAGE_PREFIX = "asafnuvio.page."
    private const val ONLY = "~asafnuvio.only."
    private const val TOP_ROWS = 8
    private const val PICKS_PLACE = 1

    fun isPage(route: String) = route == MOVIES_ROUTE || route == SERIES_ROUTE

    fun pageId(kind: Kind) = PAGE_PREFIX + kind.id

    /** The page this collection id stands for, or null for a real collection. */
    fun pageOf(collectionId: String): Kind? = Kind.entries.firstOrNull { collectionId == pageId(it) }

    /** A real collection's id and the type its folders are cut to, null for all of it. */
    fun split(collectionId: String): Pair<String, Kind?> {
        val kind = Kind.entries.firstOrNull { collectionId.endsWith(ONLY + it.id) } ?: return collectionId to null
        return collectionId.removeSuffix(ONLY + kind.id) to kind
    }

    fun holds(source: CollectionSource, kind: Kind): Boolean = when (source) {
        // The anime lists hold films and series together, so they stay on Home; live channels and sport are neither.
        is AddonCatalogCollectionSource -> source.type.lowercase() in (if (kind == Kind.MOVIES) MOVIE_TYPES else SERIES_TYPES)
        is TmdbCollectionSource -> (source.mediaType == TmdbCollectionMediaType.MOVIE) == (kind == Kind.MOVIES)
        is TraktCollectionSource -> (source.mediaType == TmdbCollectionMediaType.MOVIE) == (kind == Kind.MOVIES)
    }

    private val MOVIE_TYPES = setOf("movie")
    private val SERIES_TYPES = setOf("series")

    /** The collection with only its folders, and their rows, of one type; null when nothing is left. */
    fun only(collection: Collection, kind: Kind): Collection? {
        val folders = collection.folders.mapNotNull { folder ->
            val sources = folder.sources.filter { holds(it, kind) }
            if (sources.isEmpty()) null else folder.copy(sources = sources)
        }
        return if (folders.isEmpty()) null else collection.copy(id = collection.id + ONLY + kind.id, folders = folders)
    }

    /** The collections as Home shows them: pinned first, then in the profile's order, without the hidden ones. */
    fun asOnHome(collections: List<Collection>, order: List<String>, hidden: Set<String>): List<Collection> {
        val place = order.withIndex().associate { it.value to it.index }
        return collections.distinctBy { it.id }
            .filter { "collection_${it.id}" !in hidden }
            .sortedWith(compareBy({ !it.pinToTop }, { place["collection_${it.id}"] ?: Int.MAX_VALUE }))
    }

    /** The page as a folder: its rows. The tiles under them are [tiles]. */
    fun page(shown: List<Collection>, kind: Kind, title: String): Collection {
        val rows = shown.firstNotNullOfOrNull { c -> only(c, kind) }?.folders.orEmpty()
            .flatMap { it.sources }.distinctBy(::rowId).take(TOP_ROWS)
        return Collection(
            id = pageId(kind),
            title = title,
            viewMode = FolderViewMode.FOLLOW_LAYOUT,
            showAllTab = false,
            folders = listOf(CollectionFolder(id = FOLDER_ID, title = title, sources = rows))
        )
    }

    fun tiles(shown: List<Collection>, kind: Kind): List<Collection> = shown.mapNotNull { only(it, kind) }

    /** "Picked for you" (Asaf, 2026-12-26) is the page's second row, wherever it stands in [rows]. */
    fun <T> withPicksSecond(rows: List<T>, isPicks: (T) -> Boolean): List<T> {
        val (picks, others) = rows.partition(isPicks)
        return if (picks.isEmpty()) rows else others.take(PICKS_PLACE) + picks + others.drop(PICKS_PLACE)
    }

    /** Rows are told apart by add-on, type and catalog; the same catalog twice would be one key twice. */
    private fun rowId(source: CollectionSource): Any =
        if (source is AddonCatalogCollectionSource) Triple(source.addonId, source.type, source.catalogId) else source

    // ---- in the menu

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun collections(): CollectionsDataStore
    }

    private const val PREFS = "asafnuvio"
    private const val KEY = "type_pages"
    private val on = MutableStateFlow<Boolean?>(null)

    fun chosen(context: Context): StateFlow<Boolean?> {
        if (on.value == null) {
            on.value = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)
        }
        return on.asStateFlow()
    }

    fun set(context: Context, value: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, value).apply()
        on.value = value
    }

    /** Whether the menu has the pages: switched on, and the profile's collections hold both films and series. */
    fun inMenu(context: Context): Flow<Boolean> {
        val deps = runCatching { EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java) }.getOrNull()
            ?: return flowOf(false)
        return combine(chosen(context), deps.collections().collections) { wanted, collections ->
            wanted == true && Kind.entries.all { kind -> collections.any { c -> c.folders.any { f -> f.sources.any { holds(it, kind) } } } }
        }.distinctUntilChanged()
    }
}
