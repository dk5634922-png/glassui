package com.glassui;

import android.view.MotionEvent;
import android.view.View;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

public class Entry implements IXposedHookLoadPackage {
    private static final String SHADE = "com.android.systemui.shade.NotificationShadeWindowView";

    @Override
    public void handleLoadPackage(LoadPackageParam lpp) {
        if ("com.google.android.apps.nexuslauncher".equals(lpp.packageName)
                || "com.android.launcher3".equals(lpp.packageName)) {
            LauncherGlass.hook(lpp);
            return;
        }
        if (!"com.android.systemui".equals(lpp.packageName)) return;
        try {
            Class<?> cls = lpp.classLoader.loadClass(SHADE);
            int n = XposedBridge.hookAllMethods(cls, "dispatchTouchEvent", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        Lens.onTouch((View) p.thisObject, (MotionEvent) p.args[0]);
                    } catch (Throwable t) {
                        XposedBridge.log("GlassUI: touch error: " + t);
                    }
                }
            }).size();
            XposedBridge.log("GlassUI 0.3: hooked dispatchTouchEvent x" + n + (n == 0 ? " (NOT FOUND)" : ""));
        } catch (Throwable t) {
            XposedBridge.log("GlassUI: setup failed: " + t);
        }
    }
}
