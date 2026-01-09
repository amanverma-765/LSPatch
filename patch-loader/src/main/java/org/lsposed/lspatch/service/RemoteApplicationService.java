package org.lsposed.lspatch.service;

import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Log;
import android.widget.Toast;

import org.lsposed.lspatch.share.Constants;
import org.lsposed.lspd.models.Module;
import org.lsposed.lspd.service.ILSPApplicationService;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Remote module service for LSPatch Manager mode.
 *
 * <p>When LSPatch operates in manager mode ({@code useManager=true}),
 * modules are managed by the LSPatch Manager app instead of being embedded.
 * This service connects to the Manager's ModuleService via bound service IPC.
 *
 * <h2>Manager Mode Benefits</h2>
 * <ul>
 *   <li>Modules can be enabled/disabled without re-patching</li>
 *   <li>Module updates don't require app re-patching</li>
 *   <li>Centralized module management across all patched apps</li>
 * </ul>
 *
 * <h2>Connection Flow</h2>
 * <ol>
 *   <li>Binds to Manager's ModuleService with the target package name</li>
 *   <li>Waits up to 1 second for service connection</li>
 *   <li>Receives module list and configuration from Manager</li>
 * </ol>
 *
 * <p>If the Manager is not installed or connection times out, a
 * {@link RemoteException} is thrown and the app shows a toast message.
 *
 * @see LocalApplicationService
 * @see ILSPApplicationService
 */
public class RemoteApplicationService implements ILSPApplicationService {

    /** Log tag for remote service messages. */
    private static final String TAG = "LSPatch";

    /** Fully qualified class name of the Manager's ModuleService. */
    private static final String MODULE_SERVICE = Constants.MANAGER_PACKAGE_NAME + ".manager.ModuleService";

    /** The connected Manager service binder, or {@code null} if disconnected. */
    private volatile ILSPApplicationService service;

    /**
     * Creates a new RemoteApplicationService and connects to the Manager.
     *
     * <p>This constructor binds to the LSPatch Manager's ModuleService and
     * blocks until the connection is established (max 1 second timeout).
     *
     * <p>On Android Q+, uses the modern bindService API. On older versions,
     * uses reflection to call bindServiceAsUser for proper user context.
     *
     * @param context Application context for service binding
     * @throws RemoteException If Manager is not installed or connection fails
     */
    @SuppressLint("DiscouragedPrivateApi")
    public RemoteApplicationService(Context context) throws RemoteException {
        try {
            var intent = new Intent()
                    .setComponent(new ComponentName(Constants.MANAGER_PACKAGE_NAME, MODULE_SERVICE))
                    .putExtra("packageName", context.getPackageName());
            // TODO: Authentication
            var latch = new CountDownLatch(1);
            var conn = new ServiceConnection() {
                @Override
                public void onServiceConnected(ComponentName name, IBinder binder) {
                    Log.i(TAG, "Manager binder received");
                    service = Stub.asInterface(binder);
                    latch.countDown();
                }

                @Override
                public void onServiceDisconnected(ComponentName name) {
                    Log.e(TAG, "Manager service died");
                    service = null;
                }
            };
            Log.i(TAG, "Request manager binder");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.bindService(intent, Context.BIND_AUTO_CREATE, Executors.newSingleThreadExecutor(), conn);
            } else {
                var handlerThread = new HandlerThread("RemoteApplicationService");
                handlerThread.start();
                var handler = new Handler(handlerThread.getLooper());
                var contextImplClass = context.getClass();
                var getUserMethod = contextImplClass.getMethod("getUser");
                var bindServiceAsUserMethod = contextImplClass.getDeclaredMethod(
                        "bindServiceAsUser", Intent.class, ServiceConnection.class, int.class, Handler.class, UserHandle.class);
                var userHandle = (UserHandle) getUserMethod.invoke(context);
                bindServiceAsUserMethod.invoke(context, intent, conn, Context.BIND_AUTO_CREATE, handler, userHandle);
            }
            boolean success = latch.await(1, TimeUnit.SECONDS);
            if (!success) throw new TimeoutException("Bind service timeout");
        } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException |
                 InterruptedException | TimeoutException e) {
            Toast.makeText(context, "Unable to connect to Manager", Toast.LENGTH_SHORT).show();
            var r = new RemoteException("Failed to get manager binder");
            r.initCause(e);
            throw r;
        }
    }

    /**
     * {@inheritDoc}
     * <p>Log muting is not supported in remote mode.
     * @return Always {@code false}
     */
    @Override
    public boolean isLogMuted() throws RemoteException {
        return false;
    }

    /**
     * {@inheritDoc}
     * <p>Delegates to the Manager service for legacy module list.
     * @return Module list from Manager, or empty list if disconnected
     */
    @Override
    public List<Module> getLegacyModulesList() throws RemoteException {
        return service == null ? new ArrayList<>() : service.getLegacyModulesList();
    }

    /**
     * {@inheritDoc}
     * <p>Delegates to the Manager service for modern module list.
     * @return Module list from Manager, or empty list if disconnected
     */
    @Override
    public List<Module> getModulesList() throws RemoteException {
        return service == null ? new ArrayList<>() : service.getModulesList();
    }

    /**
     * {@inheritDoc}
     * <p>Returns the standard shared_prefs directory for the given package.
     * @param packageName Package to get preferences path for
     * @return Absolute path to shared_prefs directory
     */
    @Override
    public String getPrefsPath(String packageName) {
        return new File(Environment.getDataDirectory(), "data/" + packageName + "/shared_prefs/").getAbsolutePath();
    }

    /** {@inheritDoc} */
    @Override
    public IBinder asBinder() {
        return service == null ? null : service.asBinder();
    }

    /**
     * {@inheritDoc}
     * <p>Manager binder injection is not used in this implementation.
     * @return Always {@code null}
     */
    @Override
    public ParcelFileDescriptor requestInjectedManagerBinder(List<IBinder> binder) {
        return null;
    }
}
