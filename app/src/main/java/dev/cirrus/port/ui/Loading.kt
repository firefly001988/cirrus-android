package dev.cirrus.port.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException

sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Success<T>(val value: T) : LoadState<T>
    data class Error(val message: String) : LoadState<Nothing>
}

class LoaderHandle<T>(val state: LoadState<T>, val retry: () -> Unit)

/** A small one-shot loader with a retry trigger. Keys behave like LaunchedEffect keys. */
@Composable
fun <T> rememberLoader(vararg keys: Any?, load: suspend () -> T): LoaderHandle<T> {
    var reload by remember { mutableIntStateOf(0) }
    var state by remember(keys.toList(), reload) { mutableStateOf<LoadState<T>>(LoadState.Loading) }
    LaunchedEffect(keys.toList(), reload) {
        state = LoadState.Loading
        state = try {
            LoadState.Success(load())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadState.Error(e.message ?: "加载失败，请稍后重试")
        }
    }
    return LoaderHandle(state) { reload += 1 }
}

/** Runs an optional page section without letting a single failed API call hide the rest. */
suspend fun <T> safeCall(fallback: T, block: suspend () -> T): Pair<T, Exception?> = try {
    block() to null
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    fallback to e
}
