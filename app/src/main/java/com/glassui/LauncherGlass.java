package com.glassui;

import android.app.Activity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

/** v0.3 scout for the Pixel Launcher: finds the search pill under the dock and applies the glass edge. */
final class LauncherGlass {
    private static boolean applied;

    static void hook(LoadPackageParam lpp) {
        try {
            XposedHelpers.findAndHookMethod("android.app.Activity", lpp.classLoader, "onResume",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        try { onResume((Activity) p.thisObject); }
                        catch (Throwable t) { XposedBridge.log("GlassUI: launcher resume error: " + t); }
                    }
                });
            XposedHelpers.findAndHookMethod("android.app.Activity", lpp.classLoader, "dispatchTouchEvent",
                MotionEvent.class, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            MotionEvent e = (MotionEvent) p.args[0];
                            if (e.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN) {
                                Activity a = (Activity) p.thisObject;
                                if (isLauncher(a)) Lens.dump(a.getWindow().getDecorView());
                            }
                        } catch (Throwable t) {
                            XposedBridge.log("GlassUI: launcher touch error: " + t);
                        }
                    }
                });
            XposedBridge.log("GlassUI 0.3: launcher hooks set in " + lpp.packageName);
        } catch (Throwable t) {
            XposedBridge.log("GlassUI: launcher hook failed: " + t);
        }
    }

    private static boolean isLauncher(Activity a) {
        return a.getClass().getName().toLowerCase().contains("launcher");
    }

    private static void onResume(Activity a) {
        if (applied || !isLauncher(a)) return;
        final View root = a.getWindow().getDecorView();
        root.postDelayed(new Runnable() {
            @Override
            public void run() { find(root); }
        }, 800);
    }

    private static void find(View root) {
        if (applied) return;
        try {
            View best = search(root, root.getResources().getDisplayMetrics().density);
            if (best == null) {
                XposedBridge.log("GlassUI: launcher search pill not found (two-finger tap to dump the tree)");
                return;
            }
            applied = true;
            Lens.applyGlassEdge(best);
            XposedBridge.log("GlassUI: glass edge applied to launcher view " + describe(best));
        } catch (Throwable t) {
            XposedBridge.log("GlassUI: launcher find failed: " + t);
        }
    }

    private static String idName(View v) {
        if (v.getId() == View.NO_ID) return "";
        try { return v.getResources().getResourceEntryName(v.getId()); }
        catch (Throwable ignored) { return ""; }
    }

    private static String describe(View v) {
        return v.getClass().getName() + " #" + idName(v) + " " + v.getWidth() + "x" + v.getHeight();
    }

    private static View search(View v, float d) {
        String n = (idName(v) + " " + v.getClass().getName()).toLowerCase();
        boolean nameOk = n.contains("qsb") || n.contains("search_container");
        if (nameOk && v.getVisibility() == View.VISIBLE
                && v.getWidth() > 200 * d && v.getHeight() > 40 * d && v.getHeight() < 120 * d) {
            return v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = search(g.getChildAt(i), d);
                if (r != null) return r;
            }
        }
        return null;
    }
}
