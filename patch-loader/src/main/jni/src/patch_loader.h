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
 * @file patch_loader.h
 * @brief Native loader for LSPatch - handles DEX loading and ART hooks.
 *
 * This header declares the PatchLoader class which is the LSPatch-specific
 * implementation of the LSPosed Context base class. It handles the native
 * side of initializing the Xposed framework in patched applications.
 */

//
// Created by Nullptr on 2022/3/17.
//

#pragma once

#include "context.h"

namespace lspd {

    /** Global hook handler configuration for LSPlant. */
    inline lsplant::InitInfo handler;

    /**
     * @brief Native loader for LSPatch runtime initialization.
     *
     * This class extends the LSPosed Context to provide LSPatch-specific
     * initialization logic. It is responsible for:
     * - Loading the LSPatch DEX (loader.dex) into an InMemoryDexClassLoader
     * - Initializing ART hooks via LSPlant
     * - Disabling profile-guided compilation
     * - Setting up the entry point to call LSPApplication.onLoad()
     *
     * The loader follows a singleton pattern - use Init() once, then
     * GetInstance() to access the single instance.
     */
    class PatchLoader : public Context {
    public:
        /**
         * @brief Creates the singleton PatchLoader instance.
         * Must be called before GetInstance().
         */
        inline static void Init() {
            instance_ = std::make_unique<PatchLoader>();
        }

        /**
         * @brief Returns the singleton PatchLoader instance.
         * @return Pointer to the PatchLoader instance
         */
        inline static PatchLoader* GetInstance() {
            return static_cast<PatchLoader*>(instance_.get());
        }

        /**
         * @brief Main entry point - performs full LSPatch initialization.
         *
         * This method orchestrates the complete native initialization:
         * 1. Reads DEX bytes from LSPAppComponentFactoryStub.dex field
         * 2. Initializes ART hooks and disables optimizations
         * 3. Loads DEX into InMemoryDexClassLoader
         * 4. Registers JNI methods for signature bypass
         * 5. Calls LSPApplication.onLoad() to start Java-side init
         *
         * @param env JNI environment
         */
        void Load(JNIEnv* env);

    protected:
        /**
         * @brief Initializes ART method hooking via LSPlant.
         *
         * Also disables profile-guided inlining and background verification
         * to prevent issues with hooked methods.
         *
         * @param env JNI environment
         * @param initInfo LSPlant hook configuration
         */
        void InitArtHooker(JNIEnv* env, const lsplant::InitInfo& initInfo) override;

        /**
         * @brief Registers JNI native methods for hooks.
         * Registers the signature bypass native methods.
         *
         * @param env JNI environment
         */
        void InitHooks(JNIEnv* env) override;

        /**
         * @brief Loads DEX bytes into an InMemoryDexClassLoader.
         *
         * Creates a classloader with the stub classloader as parent,
         * allowing the loaded DEX to access both LSPatch classes and
         * the app's original classes.
         *
         * @param env JNI environment
         * @param dex DEX file bytes to load
         */
        void LoadDex(JNIEnv* env, PreloadedDex&& dex) override;

        /**
         * @brief Locates and caches the LSPApplication entry class.
         *
         * Finds org.lsposed.lspatch.loader.LSPApplication from the
         * loaded DEX and stores a global reference for later use.
         *
         * @param env JNI environment
         */
        void SetupEntryClass(JNIEnv* env) override;
    };
} // namespace lspd
