package com.movtery.zalithlauncher.bridge;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * 按依赖顺序加载预编译原生桥库（源自 Pojav / Zalith Launcher 2，GPL-3.0）。
 * 只加载一次，避免重复触发 JNI_OnLoad。
 */
public final class NativeLibraryLoader {
    private static final Set<String> loaded = Collections.synchronizedSet(new HashSet<String>());

    private static void loadOnce(String name) {
        synchronized (loaded) {
            if (loaded.add(name)) {
                System.loadLibrary(name);
            }
        }
    }

    public static void loadPojavLib() {
        loadOnce("c++_shared");
        loadOnce("driver_helper");
        loadOnce("pojavexec");
    }

    public static void loadExitHookLib() {
        loadOnce("bytehook");
        loadPojavLib();
        loadOnce("exithook");
    }

    public static void loadPojavAWTLib() {
        loadPojavLib();
        loadOnce("pojavexec_awt");
    }

    public static void loadLinkerHookLib() {
        loadOnce("c++_shared");
        loadOnce("linkerhook");
    }
}
