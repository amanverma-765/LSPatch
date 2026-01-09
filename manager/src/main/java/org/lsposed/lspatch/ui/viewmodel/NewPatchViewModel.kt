package org.lsposed.lspatch.ui.viewmodel

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import org.lsposed.lspatch.Patcher
import org.lsposed.lspatch.share.PatchConfig
import org.lsposed.lspatch.util.LSPPackageManager
import org.lsposed.lspatch.util.LSPPackageManager.AppInfo
import org.lsposed.patch.util.Logger

/**
 * ViewModel for the APK patching workflow.
 *
 * Manages state for the multi-step patching process:
 * - APK selection
 * - Patch configuration (mode, options)
 * - Patching execution with logging
 * - Result handling
 *
 * Uses a state machine pattern with [PatchState] and [ViewAction].
 */
class NewPatchViewModel : ViewModel() {

    companion object {
        private const val TAG = "NewPatchViewModel"
    }

    /** States for the patching workflow. */
    enum class PatchState {
        INIT, SELECTING, CONFIGURING, PATCHING, FINISHED, ERROR
    }

    /** User actions that drive state transitions. */
    sealed class ViewAction {
        object DoneInit : ViewAction()
        data class ConfigurePatch(val app: AppInfo) : ViewAction()
        object SubmitPatch : ViewAction()
        object LaunchPatch : ViewAction()
    }

    /** Current workflow state. */
    var patchState by mutableStateOf(PatchState.INIT)
        private set

    /** Use manager mode (true) or embedded modules (false). */
    var useManager by mutableStateOf(true)
    /** Make the patched app debuggable. */
    var debuggable by mutableStateOf(false)
    /** Override versionCode to 1 for downgrade installation. */
    var overrideVersionCode by mutableStateOf(false)
    /** Signature bypass level (0-2). */
    var sigBypassLevel by mutableStateOf(2)
    /** Inject loader as classes.dex instead of replacing. */
    var injectDex by mutableStateOf(false)
    /** Modules to embed (embedded mode only). */
    var embeddedModules = emptyList<AppInfo>()

    /** App being patched (set in CONFIGURING state). */
    lateinit var patchApp: AppInfo
        private set
    /** Compiled patch options (set when PATCHING begins). */
    lateinit var patchOptions: Patcher.Options
        private set

    /** Real-time log output during patching. Each entry is (logLevel, message). */
    val logs = mutableStateListOf<Pair<Int, String>>()
    private val logger = object : Logger() {
        override fun d(msg: String) {
            if (verbose) {
                Log.d(TAG, msg)
                logs += Log.DEBUG to msg
            }
        }

        override fun i(msg: String) {
            Log.i(TAG, msg)
            logs += Log.INFO to msg
        }

        override fun e(msg: String) {
            Log.e(TAG, msg)
            logs += Log.ERROR to msg
        }
    }

    fun dispatch(action: ViewAction) {
        viewModelScope.launch {
            when (action) {
                is ViewAction.DoneInit -> doneInit()
                is ViewAction.ConfigurePatch -> configurePatch(action.app)
                is ViewAction.SubmitPatch -> submitPatch()
                is ViewAction.LaunchPatch -> launchPatch()
            }
        }
    }

    private fun doneInit() {
        patchState = PatchState.SELECTING
    }

    private fun configurePatch(app: AppInfo) {
        Log.d(TAG, "Configuring patch for ${app.app.packageName}")
        patchApp = app
        patchState = PatchState.CONFIGURING
    }

    private fun submitPatch() {
        Log.d(TAG, "Submit patch")
        if (useManager) embeddedModules = emptyList()
        patchOptions = Patcher.Options(
            injectDex = injectDex,
            config = PatchConfig(useManager, debuggable, overrideVersionCode, sigBypassLevel, null, null),
            apkPaths = listOf(patchApp.app.sourceDir) + (patchApp.app.splitSourceDirs ?: emptyArray()),
            embeddedModules = embeddedModules.flatMap { listOf(it.app.sourceDir) + (it.app.splitSourceDirs ?: emptyArray()) }
        )
        patchState = PatchState.PATCHING
    }

    private suspend fun launchPatch() {
        logger.i("Launch patch")
        patchState = try {
            Patcher.patch(logger, patchOptions)
            PatchState.FINISHED
        } catch (t: Throwable) {
            logger.e(t.message.orEmpty())
            logger.e(t.stackTraceToString())
            PatchState.ERROR
        } finally {
            LSPPackageManager.cleanTmpApkDir()
        }
    }
}
