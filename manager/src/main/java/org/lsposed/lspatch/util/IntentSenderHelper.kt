package org.lsposed.lspatch.util

import android.content.IIntentReceiver
import android.content.IIntentSender
import android.content.Intent
import android.content.IntentSender
import android.os.Bundle
import android.os.IBinder

/**
 * Helper for creating [IntentSender] instances from custom [IIntentSender] implementations.
 *
 * Android's [PackageInstaller] requires an [IntentSender] to report installation results.
 * Since [IntentSender] normally requires a [PendingIntent], this helper uses reflection
 * to create one directly from an [IIntentSender] binder, allowing synchronous result handling.
 *
 * @see IIntentSenderAdaptor for the callback-based implementation
 */
object IntentSenderHelper {

    /**
     * Creates an [IntentSender] from an [IIntentSender] binder.
     * Uses reflection to access the package-private constructor.
     *
     * @param binder The [IIntentSender] implementation
     * @return A new [IntentSender] wrapping the binder
     */
    fun newIntentSender(binder: IIntentSender): IntentSender {
        return IntentSender::class.java.getConstructor(IIntentSender::class.java).newInstance(binder)
    }

    /**
     * [IIntentSender] implementation that forwards results to a callback.
     *
     * Used to receive installation/uninstallation results from [PackageInstaller].
     * When the system calls [send], the result [Intent] is passed to the listener.
     *
     * @property listener Callback receiving the result [Intent]
     */
    class IIntentSenderAdaptor(private val listener: (Intent) -> Unit) : IIntentSender.Stub() {
        /** Handles send from older Android versions. */
        override fun send(
            code: Int,
            intent: Intent,
            resolvedType: String?,
            finishedReceiver: IIntentReceiver?,
            requiredPermission: String?,
            options: Bundle?
        ): Int {
            listener(intent)
            return 0
        }

        /** Handles send from newer Android versions (includes whitelistToken). */
        override fun send(
            code: Int,
            intent: Intent,
            resolvedType: String?,
            whitelistToken: IBinder?,
            finishedReceiver: IIntentReceiver?,
            requiredPermission: String?,
            options: Bundle?
        ) {
            listener(intent)
        }
    }
}
