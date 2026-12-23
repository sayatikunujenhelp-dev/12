package dev.fluidbar.mod;

import android.app.Application;
import android.app.Instrumentation;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class Hook implements IXposedHookLoadPackage {
    private static final String SYSUI = "com.android.systemui";
    private boolean done;
    private Pill pill;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!SYSUI.equals(lp.packageName) || !SYSUI.equals(lp.processName)) return;
        XposedHelpers.findAndHookMethod(Instrumentation.class, "callApplicationOnCreate",
                Application.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (done) return;
                done = true;
                final Application app = (Application) param.args[0];
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    try {
                        pill = new Pill(app);
                        pill.attach();
                        log("пилюля добавлена");
                    } catch (Throwable t) {
                        log("окно: " + t);
                    }
                }, 4000);
            }
        });
        hookPanel(lp.classLoader);
        hookChip(lp.classLoader);
    }

    /** Прячем пилюлю, пока открыта шторка. */
    private void hookPanel(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod(SYSUI + ".shade.NotificationPanelViewController", cl,
                    "setExpandedHeightInternal", float.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    if (pill != null) pill.setShade(
                            XposedHelpers.getFloatField(p.thisObject, "mExpandedFraction") > 0.02f);
                }
            });
        } catch (Throwable t) {
            log("шторка: " + t);
        }
    }

    /** Делаем штатный чип прозрачным, пока видна наша пилюля. */
    private void hookChip(ClassLoader cl) {
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(
                    SYSUI + ".statusbar.phone.ongoingactivity.ongoingchip.OngoingChipAdapter", cl),
                    "onBindViewHolder", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        View v = (View) XposedHelpers.getObjectField(p.args[0], "itemView");
                        v.setAlpha(pill != null && pill.hasMusic() ? 0f : 1f);
                    } catch (Throwable t) {
                        log("чип: " + t);
                    }
                }
            });
        } catch (Throwable t) {
            log("чип: " + t);
        }
    }

    static void log(String s) {
        XposedBridge.log("FluidBar: " + s);
    }
}
