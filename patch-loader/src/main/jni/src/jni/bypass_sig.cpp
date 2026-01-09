/**
 * @file bypass_sig.cpp
 * @brief Native implementation of signature bypass via openat() hook.
 *
 * This file implements the native-level signature bypass for LSPatch.
 * It hooks the __openat() function in libc to redirect APK file access
 * from the patched APK to the cached original APK.
 *
 * This is used for signature bypass level 2+ (PM_OPENAT) to handle apps
 * that read their own APK directly via open()/openat() syscalls instead
 * of using PackageManager APIs.
 *
 * @see org.lsposed.lspd.nativebridge.SigBypass - JNI interface
 * @see org.lsposed.lspatch.loader.SigBypass - Java-level bypass
 */

//
// Created by VIP on 2021/4/25.
//

#include "bypass_sig.h"

#include "../src/native_api.h"
#include "elf_util.h"
#include "logging.h"
#include "native_util.h"
#include "patch_loader.h"
#include "utils/hook_helper.hpp"
#include "utils/jni_helper.hpp"

using lsplant::operator""_sym;

namespace lspd {

/** Path to the currently installed (patched) APK that will be intercepted. */
std::string apkPath;

/** Path to the cached original APK that accesses will be redirected to. */
std::string redirectPath;

/** libc shared library name for symbol resolution. */
inline static constexpr auto kLibCName = "libc.so";

/**
 * @brief Gets or releases the libc ELF image for symbol lookup.
 *
 * Uses lazy initialization - the ELF image is only loaded when first needed.
 * Call with release=true to free memory after hook installation is complete.
 *
 * @param release If true, releases the cached ELF image
 * @return Reference to the ELF image unique_ptr
 */
std::unique_ptr<const SandHook::ElfImg> &GetC(bool release = false) {
    static std::unique_ptr<const SandHook::ElfImg> kImg = nullptr;
    if (release) {
        kImg.reset();
    } else if (!kImg) {
        kImg = std::make_unique<SandHook::ElfImg>(kLibCName);
    }
    return kImg;
}

inline static auto __openat_ =
    "__openat"_sym.hook->*[]<lsplant::Backup auto backup>(int fd, const char *pathname, int flag,
                                                          int mode) static -> int {
    if (pathname == apkPath) {
        LOGD("Redirect openat from {} to {}", pathname, redirectPath);
        return backup(fd, redirectPath.c_str(), flag, mode);
    }
    return backup(fd, pathname, flag, mode);
};

/**
 * @brief Installs the __openat hook using the provided handler.
 * @param handler LSPlant hook handler with inline hooker configured
 * @return true if hook was successfully installed
 */
bool HookOpenat(const lsplant::HookHandler &handler) { return handler(__openat_); }

/**
 * @brief JNI implementation of SigBypass.enableOpenatHook().
 *
 * Installs the native openat() hook to redirect APK file access.
 * When the patched APK path is opened, the hook redirects to the
 * cached original APK path instead.
 *
 * @param env JNI environment (implicit from LSP_DEF_NATIVE_METHOD)
 * @param clazz JNI class reference (implicit from LSP_DEF_NATIVE_METHOD)
 * @param origApkPath Path to the patched APK to intercept
 * @param cacheApkPath Path to redirect file access to
 */
LSP_DEF_NATIVE_METHOD(void, SigBypass, enableOpenatHook, jstring origApkPath,
                      jstring cacheApkPath) {
    auto r = HookOpenat(lsplant::InitInfo{
        .inline_hooker =
            [](auto t, auto r) {
                void *bk = nullptr;
                return HookInline(t, r, &bk) == 0 ? bk : nullptr;
            },
        .art_symbol_resolver = [](auto symbol) { return GetC()->getSymbAddress(symbol); },
    });
    if (!r) {
        LOGE("Hook __openat fail");
        return;
    }
    lsplant::JUTFString str1(env, origApkPath);
    lsplant::JUTFString str2(env, cacheApkPath);
    apkPath = str1.get();
    redirectPath = str2.get();
    LOGD("apkPath {}", apkPath.c_str());
    LOGD("redirectPath {}", redirectPath.c_str());
    GetC(true);
}

/** JNI native method registration table for SigBypass class. */
static JNINativeMethod gMethods[] = {
    LSP_NATIVE_METHOD(SigBypass, enableOpenatHook, "(Ljava/lang/String;Ljava/lang/String;)V")};

/**
 * @brief Registers native methods for the SigBypass JNI bridge.
 *
 * Called during LSPatch initialization to register the enableOpenatHook
 * native method with the JVM.
 *
 * @param env JNI environment
 */
void RegisterBypass(JNIEnv *env) { REGISTER_LSP_NATIVE_METHODS(SigBypass); }

}  // namespace lspd
