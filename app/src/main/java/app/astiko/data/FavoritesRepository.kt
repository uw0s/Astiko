package app.astiko.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.astiko.data.model.LineVariant
import app.astiko.data.model.Provider
import app.astiko.data.model.Stop
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray

/*
 * Favorites persisted locally with DataStore.
 * Stops are stored as JSON so they show offline without a fetch.
 * Line favorites are direction-level LineVariant snapshots (key "lines"),
 * complete enough to open the direction screen without a fetch.
 */

interface FavoritesStore {
    val favoriteStops: StateFlow<List<Stop>>

    suspend fun toggle(stop: Stop)

    suspend fun replace(stop: Stop)

    fun stopNames(provider: Provider): Flow<Map<String, String>>

    suspend fun rename(
        stop: Stop,
        name: String,
    )

    val favoriteLines: StateFlow<List<LineVariant>>

    suspend fun toggle(variant: LineVariant)
}

private const val STOP_NAME_LIMIT = 25
private const val STOP_NAME_MAX_UNITS = 1024
private val grapheme = Regex("\\X")

internal fun limitStopName(name: String): String {
    if (name.length <= STOP_NAME_LIMIT) return name
    // Look one code point (up to two UTF-16 units) past the cap so a long
    // sequence of combining marks isn't mistaken for a complete character.
    val bounded = name.take(STOP_NAME_MAX_UNITS + 2)
    return grapheme
        .findAll(bounded)
        .take(STOP_NAME_LIMIT)
        .takeWhile { it.range.last < STOP_NAME_MAX_UNITS }
        .joinToString("") { it.value }
}

internal val Context.favoritesDataStore by preferencesDataStore(name = "favorites")

/**
 * [scope] hosts the eager shares of both state flows. The stored favorites
 * have to be known before the first UI frame, so a lazy read would let the
 * empty list pop in late.
 */
class FavoritesRepository(
    private val dataStore: DataStore<Preferences>,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : FavoritesStore {
    // Lenient per-entry decoding. Unknown keys or providers drop only the
    // unreadable entries, never the whole favorites list.
    private val json = Json { ignoreUnknownKeys = true }

    private val stopsKey = stringPreferencesKey("stops")
    private val linesKey = stringPreferencesKey("lines")

    override val favoriteStops: StateFlow<List<Stop>> =
        dataStore.data
            .map { prefs -> prefs[stopsKey]?.let { decode(it, Stop.serializer()) } ?: emptyList() }
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private fun namePrefix(provider: Provider) = "stop_name:${provider.name}:"

    private fun nameKey(stop: Stop) = stringPreferencesKey(namePrefix(stop.provider) + stop.id)

    override fun stopNames(provider: Provider): Flow<Map<String, String>> {
        val prefix = namePrefix(provider)
        return dataStore.data.map { prefs ->
            buildMap {
                prefs.asMap().forEach { (key, value) ->
                    if (key.name.startsWith(prefix) && value is String) {
                        put(key.name.removePrefix(prefix), value)
                    }
                }
            }
        }
    }

    override suspend fun rename(
        stop: Stop,
        name: String,
    ) {
        dataStore.edit { prefs ->
            val current = prefs[stopsKey]?.let { decode(it, Stop.serializer()) } ?: return@edit
            if (current.none { it.provider == stop.provider && it.id == stop.id }) return@edit
            val key = nameKey(stop)
            val trimmed = limitStopName(name.trim()).trimEnd()
            if (trimmed.isEmpty()) prefs.remove(key) else prefs[key] = trimmed
        }
    }

    override suspend fun toggle(stop: Stop) {
        toggle(
            key = stopsKey,
            serializer = Stop.serializer(),
            same = { a, b -> a.id == b.id && a.provider == b.provider },
            value = stop,
            removeWithFavorite = nameKey(stop),
        )
    }

    /** Re-save a favorite in place. Persists enriched serving lines for next launch. */
    override suspend fun replace(stop: Stop) {
        dataStore.edit { prefs ->
            val current = prefs[stopsKey]?.let { decode(it, Stop.serializer()) } ?: return@edit
            val next =
                current.map {
                    if (it.id == stop.id && it.provider == stop.provider) stop else it
                }
            prefs[stopsKey] = json.encodeToString(ListSerializer(Stop.serializer()), next)
        }
    }

    override val favoriteLines: StateFlow<List<LineVariant>> =
        dataStore.data
            .map { prefs ->
                prefs[linesKey]?.let { decode(it, LineVariant.serializer()) } ?: emptyList()
            }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    override suspend fun toggle(variant: LineVariant) {
        toggle(
            key = linesKey,
            serializer = LineVariant.serializer(),
            same = { a, b -> a.isSameRoute(b) },
            value = variant,
        )
    }

    /** One read-modify-write for both favorite kinds; the identity predicate
     *  and the serializer are the only differences. */
    private suspend fun <T> toggle(
        key: Preferences.Key<String>,
        serializer: KSerializer<T>,
        same: (T, T) -> Boolean,
        value: T,
        removeWithFavorite: Preferences.Key<String>? = null,
    ) {
        dataStore.edit { prefs ->
            val current = prefs[key]?.let { decode(it, serializer) } ?: emptyList()
            val next =
                if (current.any { same(it, value) }) {
                    if (removeWithFavorite != null) prefs.remove(removeWithFavorite)
                    current.filterNot { same(it, value) }
                } else {
                    current + value
                }
            prefs[key] = json.encodeToString(ListSerializer(serializer), next)
        }
    }

    /** Lenient per-entry decoding: one unreadable entry drops only itself,
     *  unknown keys or providers never lose the whole list. */
    private fun <T> decode(
        raw: String,
        serializer: KSerializer<T>,
    ): List<T> {
        val array =
            runCatching { json.parseToJsonElement(raw) as? JsonArray }.getOrNull()
                ?: return emptyList()
        return array.mapNotNull { element ->
            runCatching { json.decodeFromJsonElement(serializer, element) }.getOrNull()
        }
    }
}
