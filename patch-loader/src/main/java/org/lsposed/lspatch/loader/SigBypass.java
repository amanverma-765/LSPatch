package org.lsposed.lspatch.loader;

import static org.lsposed.lspatch.share.Constants.ORIGINAL_APK_ASSET_PATH;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.content.pm.Signature;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.Base64;
import android.util.Log;

import com.google.gson.JsonSyntaxException;

import org.lsposed.lspatch.loader.util.XLog;
import org.lsposed.lspatch.share.Constants;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipFile;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Signature bypass implementation for LSPatch.
 *
 * <p>Many Android apps verify their own APK signature as a tamper-detection mechanism.
 * Since LSPatch modifies and re-signs the APK, these checks would fail. This class
 * hooks the Android framework to return the original signature when apps query it.
 *
 * <h2>Bypass Levels</h2>
 * <p>LSPatch supports multiple bypass levels (defined in {@link Constants}):
 * <ul>
 *   <li><b>Level 0 (DISABLE)</b>: No bypass - signature queries return LSPatch's signature</li>
 *   <li><b>Level 1 (PM)</b>: Hooks PackageManager - covers most signature checks</li>
 *   <li><b>Level 2 (PM_OPENAT)</b>: Also hooks file access - covers apps that read APK directly</li>
 *   <li><b>Level 3 (MAX)</b>: Reserved for future use</li>
 * </ul>
 *
 * <h2>How It Works</h2>
 * <ol>
 *   <li>Original signature is stored in config.json during patching</li>
 *   <li>At runtime, LSPatch hooks {@link PackageParser#generatePackageInfo}</li>
 *   <li>Also proxies {@link PackageInfo#CREATOR} to catch IPC signature queries</li>
 *   <li>When the app queries its signature, we return the original instead</li>
 *   <li>For level 2+, native openat() hook redirects APK reads to original</li>
 * </ol>
 *
 * @see Constants#SIGBYPASS_LV_DISABLE
 * @see Constants#SIGBYPASS_LV_PM
 * @see Constants#SIGBYPASS_LV_PM_OPENAT
 */
public class SigBypass {

    /** Log tag for signature bypass messages. */
    private static final String TAG = "LSPatch-SigBypass";

    /**
     * Cache of package names to their original signatures.
     * Maps package name -> hex signature string. A null value means
     * the package was checked but has no LSPatch config.
     */
    private static final Map<String, String> signatures = new HashMap<>();

    /**
     * Replaces the signature in a PackageInfo with the original signature.
     *
     * <p>This method is called whenever a PackageInfo is created, either from
     * PackageParser or from IPC parceling. It looks up the original signature
     * from the LSPatch config embedded in the app's metadata.
     *
     * <p>Signature replacement supports both legacy {@code signatures} array
     * (pre-Android P) and modern {@code signingInfo} (Android P+).
     *
     * @param context     Application context for PackageManager access
     * @param packageInfo The PackageInfo to modify (mutated in place)
     */
    private static void replaceSignature(Context context, PackageInfo packageInfo) {
        boolean hasSignature = (packageInfo.signatures != null && packageInfo.signatures.length != 0) || packageInfo.signingInfo != null;
        if (hasSignature) {
            String packageName = packageInfo.packageName;
            String replacement = signatures.get(packageName);
            if (replacement == null && !signatures.containsKey(packageName)) {
                try {
                    var metaData = context.getPackageManager().getApplicationInfo(packageName, PackageManager.GET_META_DATA).metaData;
                    String encoded = null;
                    if (metaData != null) encoded = metaData.getString("lspatch");
                    if (encoded != null) {
                        var json = new String(Base64.decode(encoded, Base64.DEFAULT), StandardCharsets.UTF_8);
                        try {
                            var patchConfig = new JSONObject(json);
                            replacement = patchConfig.getString("originalSignature");
                        } catch (JSONException e) {
                            Log.w(TAG, "fail to get originalSignature", e);
                        }
                    }
                } catch (PackageManager.NameNotFoundException | JsonSyntaxException ignored) {
                }
                signatures.put(packageName, replacement);
            }
            if (replacement != null) {
                if (packageInfo.signatures != null && packageInfo.signatures.length > 0) {
                    XLog.d(TAG, "Replace signature info for `" + packageName + "` (method 1)");
                    packageInfo.signatures[0] = new Signature(replacement);
                }
                if (packageInfo.signingInfo != null) {
                    XLog.d(TAG, "Replace signature info for `" + packageName + "` (method 2)");
                    Signature[] signaturesArray = packageInfo.signingInfo.getApkContentsSigners();
                    if (signaturesArray != null && signaturesArray.length > 0) {
                        signaturesArray[0] = new Signature(replacement);
                    }
                }
            }
        }
    }

    /**
     * Hooks PackageParser.generatePackageInfo() to intercept signature queries.
     *
     * <p>PackageParser is used when apps call {@code PackageManager.getPackageInfo()}
     * with signature flags. This hook intercepts the result and replaces signatures
     * before they're returned to the app.
     *
     * @param context Application context passed to signature replacement
     */
    private static void hookPackageParser(Context context) {
        XposedBridge.hookAllMethods(PackageParser.class, "generatePackageInfo", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                var packageInfo = (PackageInfo) param.getResult();
                if (packageInfo == null) return;
                replaceSignature(context, packageInfo);
            }
        });
    }

    /**
     * Proxies PackageInfo.CREATOR to intercept IPC signature queries.
     *
     * <p>When PackageInfo is passed across process boundaries (e.g., from
     * system_server), it's serialized via Parcel. This proxy intercepts the
     * deserialization to replace signatures after the PackageInfo is recreated.
     *
     * <p>Also clears Parcel's internal CREATOR caches to ensure our proxy
     * is used for all future deserialization.
     *
     * @param context Application context passed to signature replacement
     */
    private static void proxyPackageInfoCreator(Context context) {
        Parcelable.Creator<PackageInfo> originalCreator = PackageInfo.CREATOR;
        Parcelable.Creator<PackageInfo> proxiedCreator = new Parcelable.Creator<>() {
            @Override
            public PackageInfo createFromParcel(Parcel source) {
                PackageInfo packageInfo = originalCreator.createFromParcel(source);
                replaceSignature(context, packageInfo);
                return packageInfo;
            }

            @Override
            public PackageInfo[] newArray(int size) {
                return originalCreator.newArray(size);
            }
        };
        XposedHelpers.setStaticObjectField(PackageInfo.class, "CREATOR", proxiedCreator);
        try {
            Map<?, ?> mCreators = (Map<?, ?>) XposedHelpers.getStaticObjectField(Parcel.class, "mCreators");
            mCreators.clear();
        } catch (NoSuchFieldError ignore) {
        } catch (Throwable e) {
            Log.w(TAG, "fail to clear Parcel.mCreators", e);
        }
        try {
            Map<?, ?> sPairedCreators = (Map<?, ?>) XposedHelpers.getStaticObjectField(Parcel.class, "sPairedCreators");
            sPairedCreators.clear();
        } catch (NoSuchFieldError ignore) {
        } catch (Throwable e) {
            Log.w(TAG, "fail to clear Parcel.sPairedCreators", e);
        }
    }

    /**
     * Applies signature bypass hooks based on the configured level.
     *
     * <p>This is the main entry point called from {@link LSPApplication#onLoad()}.
     * It installs the appropriate hooks based on the bypass level:
     * <ul>
     *   <li>Level 1+: Hooks PackageParser and PackageInfo.CREATOR</li>
     *   <li>Level 2+: Also enables native openat() hook for APK file access</li>
     * </ul>
     *
     * @param context        Application context for hook installation
     * @param sigBypassLevel The bypass level from patch config (0-3)
     * @throws IOException If determining the original APK path fails (level 2+)
     */
    static void doSigBypass(Context context, int sigBypassLevel) throws IOException {
        if (sigBypassLevel >= Constants.SIGBYPASS_LV_PM) {
            hookPackageParser(context);
            proxyPackageInfoCreator(context);
        }
        if (sigBypassLevel >= Constants.SIGBYPASS_LV_PM_OPENAT) {
            String cacheApkPath;
            try (ZipFile sourceFile = new ZipFile(context.getPackageResourcePath())) {
                cacheApkPath = context.getCacheDir() + "/lspatch/origin/" + sourceFile.getEntry(ORIGINAL_APK_ASSET_PATH).getCrc() + ".apk";
            }
            org.lsposed.lspd.nativebridge.SigBypass.enableOpenatHook(context.getPackageResourcePath(), cacheApkPath);
        }
    }
}
