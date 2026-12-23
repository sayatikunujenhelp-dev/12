package dev.fluidbar.mod;

import android.app.Application;
import android.app.Instrumentation;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

public final class Hook implements IXposedHookLoadPackage {
    private static final String P = "com.android.systemui.";
    private static final String OA = P + "statusbar.phone.ongoingactivity.";
    private static final String[] CLASSES = {
        OA + "OngoingActivityDataHelper",
        OA + "OngoingActivityController",
        OA + "ongoingchip.OngoingChipAdapter",
        OA + "animation.VisibilityTransition",
        P + "statusbar.phone.TouchInterceptFrameLayout",
        P + "shade.NotificationPanelViewController",
        P + "statusbar.window.StatusBarWindowStateController",
    };
    private boolean done;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!"com.android.systemui".equals(lp.packageName)
                || !"com.android.systemui".equals(lp.processName)) return;
        log("загружен");
        XposedHelpers.findAndHookMethod(Instrumentation.class, "callApplicationOnCreate",
                Application.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (done) return;
                done = true;
                for (String name : CLASSES) probe(name, lp.classLoader);
                log("проверка окончена");
            }
        });
    }

    private static void probe(String name, ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists(name, cl);
            if (c == null) {
                log("НЕТ " + name);
                return;
            }
            log("ЕСТЬ " + name);
            for (Field f : c.getDeclaredFields()) log("  поле " + f.getName() + " : " + f.getType().getSimpleName());
            for (Method m : c.getDeclaredMethods()) log("  метод " + m.getName() + "/" + m.getParameterTypes().length);
        } catch (Throwable t) {
            log("ошибка " + name + ": " + t);
        }
    }

    private static void log(String s) {
        XposedBridge.log("FluidBar: " + s);
    }
}
