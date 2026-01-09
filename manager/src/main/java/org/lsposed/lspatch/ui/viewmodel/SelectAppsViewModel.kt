package org.lsposed.lspatch.ui.viewmodel

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import org.lsposed.lspatch.util.LSPPackageManager
import org.lsposed.lspatch.util.LSPPackageManager.AppInfo

/**
 * ViewModel for app selection screens.
 *
 * Handles filtering the app list by search query and Xposed module status.
 * Supports both single and multi-selection modes.
 */
class SelectAppsViewModel : ViewModel() {

    companion object {
        private const val TAG = "SelectAppViewModel"
    }

    init {
        Log.d(TAG, "SelectAppsViewModel ${toString().substringAfterLast('@')} construct")
    }

    /** Whether the app list is currently being refreshed. */
    var isRefreshing by mutableStateOf(false)
        private set

    /** Apps matching the current filter. */
    var filteredList by mutableStateOf(listOf<AppInfo>())
        private set

    /** Currently selected apps (multi-select mode). */
    val multiSelected = mutableStateListOf<AppInfo>()

    /**
     * Filters the app list and optionally refreshes from system.
     * @param refresh Whether to fetch fresh data from PackageManager
     * @param filter Predicate to select matching apps
     */
    fun filterAppList(refresh: Boolean, filter: (AppInfo) -> Boolean) {
        viewModelScope.launch {
            if (LSPPackageManager.appList.isEmpty() || refresh) {
                isRefreshing = true
                LSPPackageManager.fetchAppList()
                isRefreshing = false
            }
            filteredList = LSPPackageManager.appList.filter(filter)
            Log.d(TAG, "Filtered ${filteredList.size} apps")
        }
    }
}
