package de.robv.android.xposed;

import java.lang.reflect.Member;

/**
 * COMPILE-ONLY STUB of the classic Xposed API (LSPosed provides the real implementation
 * on the boot classpath at runtime). Must NOT be dexed into the module APK — otherwise
 * the module classloader resolves these stubs instead of the real ones.
 * Signatures mirror the real API so the dex is binary-compatible.
 */
public final class XposedBridge {
    private XposedBridge() {}

    public static void log(String text) {}

    public static void log(Throwable throwable) {}

    public static XC_MethodHook.Unhook hookMethod(Member hookMe, XC_MethodHook callback) {
        return null;
    }
}
