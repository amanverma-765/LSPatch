package org.lsposed.lspatch.ui.viewmodel.manage

import android.util.Log
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import org.lsposed.lspatch.util.LSPPackageManager

/**
 * ViewModel for the Modules management tab.
 *
 * Provides a filtered list of installed apps that are Xposed modules,
 * along with their API version and description metadata.
 */
class ModuleManageViewModel : ViewModel() {

    companion object {
        private const val TAG = "ModuleManageViewModel"
    }

    /**
     * Extracted Xposed module metadata.
     * @property api Minimum Xposed API version required
     * @property description Module description from manifest
     * @property scope Reserved for future scope feature
     */
    class XposedInfo(
        val api: Int,
        val description: String,
        val scope: List<String>
    )

    /** List of Xposed modules with their metadata, derived from installed apps. */
    val appList: List<Pair<LSPPackageManager.AppInfo, XposedInfo>> by derivedStateOf {
        LSPPackageManager.appList.mapNotNull { appInfo ->
            val metaData = appInfo.app.metaData ?: return@mapNotNull null
            appInfo to XposedInfo(
                metaData.getInt("xposedminversion", -1).also { if (it == -1) return@mapNotNull null },
                metaData.getString("xposeddescription") ?: "",
                emptyList() // TODO: scope
            )
        }.also {
            Log.d(TAG, "Loaded ${it.size} Xposed modules")
        }
    }
}
