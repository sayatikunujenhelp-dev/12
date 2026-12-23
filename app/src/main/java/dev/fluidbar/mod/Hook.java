package dev.fluidbar.mod;

import android.app.Application;
import android.app.Instrumentation;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewTreeObserver;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class Hook implements IXposedHookLoadPackage {
    private static final String SYSUI = "com.android.systemui";
    private boolean done;
    private Pill pill;
    private View chips;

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

    /** Убираем список чипов у часов, пока видна наша пилюля. */
    private void hookChip(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClass(
                    SYSUI + ".statusbar.phone.ongoingactivity.OngoingActivityController", cl);
            XC_MethodHook grab = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        View v = (View) XposedHelpers.getObjectField(p.thisObject, "mCapsuleRecyclerView");
                        if (v != null && v != chips) watch(v);
                    } catch (Throwable t) {
                        log("чип: " + t);
                    }
                }
            };
            for (String m : new String[]{"initCapsuleLayout", "updateParentViewVisibility",
                    "OaDataListChanged", "update", "updateAdapter", "updateMediaChipData"}) {
                XposedBridge.hookAllMethods(c, m, grab);
            }
        } catch (Throwable t) {
            log("чип: " + t);
        }
    }

    private void watch(View v) {
        chips = v;
        log("чип найден: " + v);
        final boolean[] hidden = {false};
        ViewTreeObserver.OnPreDrawListener l = () -> {
            boolean hide = pill != null && pill.hidesStock();
            if (hide && v.getVisibility() == View.VISIBLE) {
                v.setVisibility(View.INVISIBLE);
                hidden[0] = true;
            } else if (!hide && hidden[0]) {
                if (v.getVisibility() == View.INVISIBLE) v.setVisibility(View.VISIBLE);
                hidden[0] = false;
            }
            return true;
        };
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View x) {
                x.getViewTreeObserver().addOnPreDrawListener(l);
            }
            @Override public void onViewDetachedFromWindow(View x) {
                x.getViewTreeObserver().removeOnPreDrawListener(l);
            }
        });
        if (v.isAttachedToWindow()) v.getViewTreeObserver().addOnPreDrawListener(l);
    }

    static void log(String s) {
        XposedBridge.log("FluidBar: " + s);
    }
}
