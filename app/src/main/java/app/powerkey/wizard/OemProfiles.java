package app.powerkey.wizard;

import android.os.Build;

import java.util.Locale;

/**
 * OEM branching for the wizard.
 *
 * The core mechanism is AOSP: default-assistant role + long-press-power
 * behaviour + the (often hidden) gesture/button settings page. Each OEM
 * skins or relocates those pages, so every deep link is a candidate list
 * tried in order with fallbacks.
 *
 * Verification status:
 *  - Xiaomi/Redmi (HyperOS): steps verified on a real device; the exact
 *    hidden-page component is still confirmed via the probe screen.
 *  - Everything else: best-effort candidates, NOT verified on hardware.
 *    The probe screen exists so users can report what actually exists.
 */
final class OemProfiles {

    enum Oem { XIAOMI, SAMSUNG, COLOROS, ORIGINOS, HONOR, GENERIC }

    static Oem detect() {
        String m = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(Locale.ROOT);
        if (m.contains("xiaomi") || m.contains("redmi") || m.contains("poco")) return Oem.XIAOMI;
        if (m.contains("samsung")) return Oem.SAMSUNG;
        if (m.contains("oppo") || m.contains("oneplus") || m.contains("realme")) return Oem.COLOROS;
        if (m.contains("vivo") || m.contains("iqoo")) return Oem.ORIGINOS;
        if (m.contains("honor") || m.contains("huawei")) return Oem.HONOR;
        return Oem.GENERIC;
    }

    static String displayName(Oem oem) {
        switch (oem) {
            case XIAOMI: return "小米 / Redmi / POCO（HyperOS / MIUI）";
            case SAMSUNG: return "三星（One UI）";
            case COLOROS: return "OPPO / 一加 / realme（ColorOS）";
            case ORIGINOS: return "vivo / iQOO（OriginOS）";
            case HONOR: return "荣耀 / 华为（MagicOS / HarmonyOS）";
            default: return "通用 Android（AOSP / Pixel 类）";
        }
    }

    /** Components for the standard Android long-press-power page. */
    static String[] step2Components(Oem oem) {
        // AOSP gesture/button pages first: HyperOS keeps several of these.
        String[] aosp = {
                "com.android.settings/com.android.settings.Settings$GestureSettingsActivity",
                "com.android.settings/com.android.settings.gestures.GestureSettingsActivity",
                "com.android.settings/com.android.settings.Settings$ButtonSettingsActivity",
                "com.android.settings/com.android.settings.Settings$PowerMenuSettingsActivity",
                "com.android.settings/com.android.settings.gestures.LongPressPowerButtonSettingsActivity",
                "com.android.settings/com.android.settings.Settings$SystemSettingsActivity",
        };
        switch (oem) {
            case XIAOMI:
                return concat(new String[]{
                        "com.android.settings/com.android.settings.Settings$MiuiGestureSettingsActivity",
                        "com.android.settings/com.miui.settings.gesture.GestureSettingsActivity",
                        "com.android.settings/com.android.settings.Settings$KeySettingsActivity",
                }, aosp);
            case SAMSUNG:
                return concat(new String[]{
                        "com.android.settings/com.samsung.android.settings.advanced.sidekey.SideKeySettingsActivity",
                        "com.android.settings/com.samsung.android.settings.sidekey.SideKeySettingsActivity",
                }, aosp);
            case COLOROS:
                return concat(new String[]{
                        "com.coloros.settings/com.coloros.settings.Settings$GestureSettingsActivity",
                        "com.android.settings/com.coloros.settings.gesture.GestureSettingsActivity",
                }, aosp);
            case ORIGINOS:
                return concat(new String[]{
                        "com.vivo.settings/com.vivo.settings.Settings$GestureSettingsActivity",
                        "com.android.settings/com.vivo.settings.gesture.GestureSettingsActivity",
                }, aosp);
            case HONOR:
                return concat(new String[]{
                        "com.hihonor.settings/com.hihonor.settings.Settings$GestureSettingsActivity",
                        "com.android.settings/com.hihonor.settings.gesture.GestureSettingsActivity",
                }, aosp);
            default:
                return aosp;
        }
    }

    /** Every candidate the probe screen checks, across all steps. */
    static String[] allProbeComponents() {
        String[][] groups = {
                step2Components(Oem.XIAOMI), step2Components(Oem.SAMSUNG),
                step2Components(Oem.COLOROS), step2Components(Oem.ORIGINOS),
                step2Components(Oem.HONOR), step2Components(Oem.GENERIC),
        };
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        for (String[] g : groups) java.util.Collections.addAll(set, g);
        return set.toArray(new String[0]);
    }

    private static String[] concat(String[] a, String[] b) {
        String[] out = new String[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}
