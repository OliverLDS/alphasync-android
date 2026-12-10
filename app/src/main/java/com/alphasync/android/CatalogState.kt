package com.alphasync.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException

@Composable
internal fun <T : Any> rememberCatalogState(catalog: PublishedCatalog<T>, refresh: Int): State<LoadState<T>> =
    produceState<LoadState<T>>(LoadState.Loading, catalog, refresh) {
        val cached = withContext(Dispatchers.IO) { catalogResult(catalog::current) }
        value = cached
        val updated = withContext(Dispatchers.IO) { catalogResult { catalog.refresh(force = refresh != 0) } }
        if (updated is LoadState.Ready || cached is LoadState.Failed) value = updated
    }

private inline fun <T> catalogResult(read: () -> T): LoadState<T> = try {
    LoadState.Ready(read())
} catch (_: IOException) {
    LoadState.Failed
} catch (_: JSONException) {
    LoadState.Failed
}
