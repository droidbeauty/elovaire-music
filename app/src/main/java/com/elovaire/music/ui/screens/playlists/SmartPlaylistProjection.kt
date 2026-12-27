package elovaire.music.droidbeauty.app.ui.screens

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import elovaire.music.droidbeauty.app.core.AndroidAppClock
import elovaire.music.droidbeauty.app.data.smartplaylists.BuiltInSmartPlaylistType
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylist
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylistEngine
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylistRule
import elovaire.music.droidbeauty.app.data.smartplaylists.SmartPlaylistSortField
import elovaire.music.droidbeauty.app.domain.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

internal val LocalSmartProjection = staticCompositionLocalOf<SmartPlaylistEngine.Projection?> { null }

private class Revision(val value: Any) {
    override fun equals(other: Any?) = other is Revision && value === other.value
    override fun hashCode() = System.identityHashCode(value)
}

@Composable
internal fun rememberSmartProjection(songs: List<Song>) =
    remember(Revision(songs)) { SmartPlaylistEngine.Projection(songs) }

@Composable
internal fun smartProjection(
    definitions: List<SmartPlaylist>,
    songs: List<Song>,
    favorites: Set<Long>,
    counts: Map<Long, Int>,
    countOnly: Boolean = false,
): SmartPlaylistEngine.Batch? {
    val projection = LocalSmartProjection.current?.takeIf { it.songs === songs } ?: remember(songs) { SmartPlaylistEngine.Projection(songs) }
    val rules = remember(definitions) { definitions.map { it.copy(name = "", createdAtMs = 0, updatedAtMs = 0) } }
    val usesFavorites = remember(rules) {
        rules.any { it.rules.any { rule -> rule is SmartPlaylistRule.FavoriteIs } }
    }
    val usesCounts = remember(rules, countOnly) {
        rules.any {
            (!countOnly && it.sort.field == SmartPlaylistSortField.PlayCount) ||
                it.rules.any { rule -> rule is SmartPlaylistRule.PlayCount }
        }
    }
    val relevantFavorites = if (usesFavorites) favorites else emptySet()
    val relevantCounts = if (usesCounts) counts else emptyMap()
    var clockRevision by remember { mutableLongStateOf(0L) }
    val usesClock = remember(rules) { rules.any { it.builtInType == BuiltInSmartPlaylistType.RecentlyAdded } }
    if (usesClock) {
        val context = LocalContext.current.applicationContext
        DisposableEffect(context) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) { clockRevision++ }
            }
            ContextCompat.registerReceiver(context, receiver, IntentFilter(Intent.ACTION_TIME_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
            onDispose { context.unregisterReceiver(receiver) }
        }
    }
    val work = remember(projection, rules, Revision(relevantFavorites), Revision(relevantCounts), countOnly, clockRevision) {
        flow {
            while (true) {
                val batch = projection.project(rules, relevantFavorites, relevantCounts, countOnly)
                if (batch.nextChangeMs == Long.MAX_VALUE) {
                    emit(batch)
                    break
                }
                val wait = batch.nextChangeMs - AndroidAppClock.wallTimeMs()
                if (wait > 0) {
                    emit(batch)
                    delay(wait)
                }
            }
        }.flowOn(Dispatchers.Default)
    }
    // A replacement request starts with no actionable results from the previous generation.
    val batch = key(work) { work.collectAsStateWithLifecycle(initialValue = null).value } ?: return null
    return remember(batch, definitions) {
        SmartPlaylistEngine.Batch(
            batch.results.mapIndexed { index, result -> result.copy(playlist = definitions[index]) },
            batch.nextChangeMs,
            batch.previewCount,
        )
    }
}
