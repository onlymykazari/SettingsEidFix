package de.robv.android.xposed.callbacks;

/** COMPILE-ONLY STUB — see XposedBridge.java. */
public abstract class XC_LoadPackage {
    public static class LoadPackageParam {
        public String packageName;
        public String processName;
        public ClassLoader classLoader;
        public boolean isFirstApplication;
    }
}
