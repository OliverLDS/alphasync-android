package com.alphasync.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException

internal val LocalCatalogResume = compositionLocalOf { 0 }

@Composable
internal fun <T : Any> rememberCatalogState(catalog: PublishedCatalog<T>, refresh: Int): State<LoadState<T>> {
    val resume = LocalCatalogResume.current
    var lastRefresh by remember(catalog) { mutableIntStateOf(0) }
    return produceState<LoadState<T>>(LoadState.Loading, catalog, refresh, resume) {
        val force = refresh != lastRefresh
        lastRefresh = refresh
        val cached = withContext(Dispatchers.IO) { catalogResult(catalog, catalog::current) }
        value = if (cached is LoadState.Ready) cached.copy(refreshing = true) else LoadState.Loading
        val updated = withContext(Dispatchers.IO) { catalogResult(catalog) { catalog.refresh(force) } }
        value = if (updated is LoadState.Ready || cached is LoadState.Failed) updated else cached
    }
}

private inline fun <T : Any> catalogResult(catalog: PublishedCatalog<T>, read: () -> T): LoadState<T> = try {
    LoadState.Ready(read(), catalog.lastRefreshFailed)
} catch (_: IOException) {
    LoadState.Failed
} catch (_: JSONException) {
    LoadState.Failed
}
