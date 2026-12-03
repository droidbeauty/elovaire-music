package elovaire.music.droidbeauty.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import elovaire.music.droidbeauty.app.core.ServerSettingsActions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class ServerCacheState(
    val usageBytes: Long? = null,
    val measuring: Boolean = false,
    val clearing: Boolean = false,
    val failed: Boolean = false,
)

internal class ServerSettingsViewModel(private val actions: ServerSettingsActions) : ViewModel() {
    private val mutableCacheState = MutableStateFlow(ServerCacheState())
    val cacheState = mutableCacheState.asStateFlow()

    init { refresh() }

    fun refresh() {
        if (mutableCacheState.value.measuring || mutableCacheState.value.clearing) return
        mutableCacheState.value = mutableCacheState.value.copy(measuring = true, failed = false)
        viewModelScope.launch {
            try {
                mutableCacheState.value = ServerCacheState(usageBytes = actions.cacheUsageBytes())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableCacheState.value = ServerCacheState(failed = true)
            }
        }
    }

    fun clear() {
        if (mutableCacheState.value.measuring || mutableCacheState.value.clearing) return
        mutableCacheState.value = mutableCacheState.value.copy(clearing = true, failed = false)
        viewModelScope.launch {
            try {
                actions.clearCache()
                mutableCacheState.value = ServerCacheState(usageBytes = actions.cacheUsageBytes())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableCacheState.value = ServerCacheState(failed = true)
            }
        }
    }

    companion object {
        fun factory(actions: ServerSettingsActions): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass == ServerSettingsViewModel::class.java)
                return ServerSettingsViewModel(actions) as T
            }
        }
    }
}
