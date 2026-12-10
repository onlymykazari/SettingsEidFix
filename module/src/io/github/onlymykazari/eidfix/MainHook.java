package io.github.onlymykazari.eidfix;

import android.app.Application;
import android.content.Context;
import android.telephony.TelephonyManager;
import android.telephony.UiccCardInfo;
import android.telephony.euicc.EuiccManager;

import java.lang.reflect.Member;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Fixes Settings -> My device -> Status -> EID dialog ("Couldn't load") on Xiaomi HyperOS
 * devices whose SIM slot carries a REMOVABLE eUICC card (5ber / eSTK.me / 9eSIM / xiaobai
 * style cards) but no internal eUICC chip.
 *
 * Root cause (verified on POCO X8 Pro Max / Redmi Turbo 5 Max "dash", HyperOS 4.0.7 EEA,
 * Android 17): SimEidPreferenceController's getEid coroutine hardcodes
 *
 *     TelephonyManagerEx.getProductEid()
 *
 * which routes to the phone process -> MiuiEsimManager.getProductEid -> MIPC_GET_ESIM_EID,
 * i.e. the EID of the *internal* eUICC only. On chip-less hardware the modem answers
 * empty and the dialog shows "Couldn't get EID info". Meanwhile the very same row appears
 * via the UiccCardInfo path (which DOES know the removable card) — two inconsistent data
 * sources in one screen.
 *
 * Fix: hook TelephonyManagerEx.getProductEid() inside com.android.settings only.
 * If a UiccCardInfo / EuiccManager reports an eUICC EID (the removable card), return it
 * and skip the original method (which would otherwise block up to 500 ms on a doomed
 * MIPC round-trip). If no card EID is available, fall through to the original behavior
 * so devices WITH an internal chip keep showing the product EID.
 *
 * Scope is deliberately com.android.settings only: no other process is touched.
 *
 * Note: never use de.robv.android.xposed.AndroidAppHelper here — hardened/renamed
 * LSPosed forks remap the classic API package and its AndroidAppHelper does not exist,
 * which yields NoClassDefFoundError at hook time. ActivityThread.currentApplication()
 * (what AndroidAppHelper wraps anyway) always resolves.
 */
public class MainHook implements IXposedHookLoadPackage {
    private static final String TAG = "SettingsEidFix";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpp) {
        if (!"com.android.settings".equals(lpp.packageName)) {
            return;
        }
        try {
            Class<?> tmEx = Class.forName("miui.telephony.TelephonyManagerEx", false, lpp.classLoader);
            Member method = tmEx.getMethod("getProductEid");
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        String eid = resolveRemovableEuiccEid();
                        if (eid != null && !eid.isEmpty()) {
                            // skip original: no pointless MIPC_GET_ESIM_EID modem round-trip
                            param.setResult(eid);
                        }
                        // else: fall through to the original (internal-chip) implementation
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + ": fallback lookup failed, using original: " + t);
                    }
                }
            });
            XposedBridge.log(TAG + ": hook installed on TelephonyManagerEx.getProductEid (scope com.android.settings)");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": init failed: " + t);
        }
    }

    /**
     * The Settings Application, via pure framework reflection (see class note on
     * AndroidAppHelper and renamed-API LSPosed forks).
     */
    private static Application currentApplicationReflectively() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            return (Application) at.getMethod("currentApplication").invoke(null);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Cheapest-first EID lookup for the eUICC card (removable card sits on a euicc-flagged UiccCardInfo). */
    private static String resolveRemovableEuiccEid() {
        Application app = currentApplicationReflectively();
        if (app == null) {
            return null;
        }
        Context ctx = app;
        // 1) Telephony UiccCardInfo: telephony's own cache, one binder call, no LPA involved.
        try {
            TelephonyManager tm = ctx.getSystemService(TelephonyManager.class);
            if (tm != null) {
                for (UiccCardInfo info : tm.getUiccCardsInfo()) {
                    if (info != null && info.isEuicc()) {
                        String eid = info.getEid();
                        if (eid != null && !eid.isEmpty()) {
                            return eid;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": getUiccCardsInfo failed: " + t);
        }
        // 2) LPA path (framework -> com.miui.euicc). The removable card is the default eUICC
        //    card, so plain getEid() is right; connector binds the LPA on demand if cold.
        try {
            EuiccManager em = ctx.getSystemService(EuiccManager.class);
            if (em != null && em.isEnabled()) {
                String eid = em.getEid();
                if (eid != null && !eid.isEmpty()) {
                    return eid;
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": EuiccManager.getEid failed: " + t);
        }
        return null;
    }
}
