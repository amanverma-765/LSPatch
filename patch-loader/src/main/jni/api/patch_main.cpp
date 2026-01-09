/*
 * This file is part of LSPosed.
 *
 * LSPosed is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LSPosed is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LSPosed.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2022 LSPosed Contributors
 */

/**
 * @file patch_main.cpp
 * @brief JNI entry point for liblspatch.so native library.
 *
 * This file contains the JNI_OnLoad function which is automatically called
 * by the Android runtime when the native library is loaded via System.load().
 * It serves as the native-side entry point for the LSPatch runtime.
 *
 * @see LSPAppComponentFactoryStub.bootstrap() - Java side that loads this library
 * @see PatchLoader - Main native initialization class
 */

//
// Created by Nullptr on 2022/3/17.
//

#include <jni.h>

#include "config_impl.h"
#include "patch_loader.h"

/**
 * @brief JNI library initialization entry point.
 *
 * Called automatically when liblspatch.so is loaded. This function:
 * 1. Initializes the PatchLoader singleton
 * 2. Initializes the configuration implementation
 * 3. Triggers the full LSPatch loading sequence
 *
 * After this function completes, the Xposed framework is fully initialized
 * and LSPApplication.onLoad() has been called.
 *
 * @param vm The Java Virtual Machine instance
 * @param reserved Reserved parameter (unused)
 * @return JNI_VERSION_1_6 on success, JNI_ERR on failure
 */
JNIEXPORT jint JNI_OnLoad(JavaVM* vm, void* reserved) {
    JNIEnv* env;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        return JNI_ERR;
    }
    lspd::PatchLoader::Init();
    lspd::ConfigImpl::Init();
    lspd::PatchLoader::GetInstance()->Load(env);
    return JNI_VERSION_1_6;
}
