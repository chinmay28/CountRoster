package io.github.chinmay28.countroster.phone.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.chinmay28.countroster.core.ui.HiddenMode
import io.github.chinmay28.countroster.phone.PhoneData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * What every phone screen shares: the database, where to go next, the
 * session's hidden-mode switch, and a refresh counter every write bumps so
 * the screens re-read.
 */
class PhoneEnv(
    val data: PhoneData,
    val scope: CoroutineScope,
    val snackbar: SnackbarHostState,
    val nav: PhoneNav,
) {
    private val hidden = HiddenMode()
    var hiddenEnabled by mutableStateOf(false)
        private set
    var version by mutableIntStateOf(0)
        private set

    fun registerBrandTap() {
        if (hidden.registerTap(System.currentTimeMillis(), LocalDate.now().year)) {
            hiddenEnabled = hidden.enabled
            changed()
        }
    }

    fun changed() {
        version++
    }

    /** A write: runs on the database thread, refreshes on success, shows the error otherwise. */
    fun <T> act(onFail: (() -> Unit)? = null, onDone: ((T) -> Unit)? = null, block: PhoneData.() -> T) {
        scope.launch {
            val r = runCatching { data.run(block) }
            r.onSuccess {
                changed()
                onDone?.invoke(it)
            }
            r.onFailure {
                onFail?.invoke()
                snackbar.showSnackbar(it.message ?: it.toString())
            }
        }
    }

    fun message(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }
}

interface PhoneNav {
    fun home()
    fun groups()
    fun data()
    fun tracker(id: String)
    fun edit(id: String)
    fun newTracker()
    fun quick(id: String)
    fun back()
    fun switchToServer()
}

val LocalEnv = staticCompositionLocalOf<PhoneEnv> { error("no PhoneEnv") }

/** Loads [block] on the database thread, again whenever a write lands or [keys] change. */
@Composable
fun <T> load(env: PhoneEnv, vararg keys: Any?, block: PhoneData.() -> T): State<Result<T>?> =
    produceState<Result<T>?>(null, env.version, env.hiddenEnabled, *keys) {
        value = runCatching { env.data.run(block) }
    }
