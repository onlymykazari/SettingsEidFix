package de.robv.android.xposed;

import java.lang.reflect.Member;

/** COMPILE-ONLY STUB — see XposedBridge.java. */
public abstract class XC_MethodHook {
    public XC_MethodHook() {}

    public XC_MethodHook(int priority) {}

    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {}

    protected void afterHookedMethod(MethodHookParam param) throws Throwable {}

    public void callBeforeHookedMethod(MethodHookParam param) throws Throwable {
        beforeHookedMethod(param);
    }

    public void callAfterHookedMethod(MethodHookParam param) throws Throwable {
        afterHookedMethod(param);
    }

    public static final class Unhook {
        public Unhook() {}

        public void unhook() {}

        public Member getHookedMethod() {
            return null;
        }
    }

    public static class MethodHookParam<T> {
        public T thisObject;
        public Object[] args;
        public Member method;

        public Object getResult() {
            return null;
        }

        public void setResult(Object result) {}

        public Throwable getThrowable() {
            return null;
        }

        public boolean hasThrowable() {
            return false;
        }

        public void setThrowable(Throwable throwable) {}

        public Object getResultOrThrowable() throws Throwable {
            return null;
        }
    }
}
