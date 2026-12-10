package com.example.iosanim;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.View;
import android.view.animation.Animation;
import android.view.animation.AnimationSet;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;

/** Входная точка модуля (modern libxposed API 101/102). */
public class MainModule extends XposedModule {
    static final String TAG = "IosAnim";
    private static final String HS = "com.honeyspace.transition.";
    private static volatile MainModule inst;
    private static boolean prefsReady = false, transitionHooked = false;
    private static SharedPreferences.OnSharedPreferenceChangeListener listener;
    private static SpringInterpolator sysInterp;
    private static int sysVer = -1;

    interface After { Object run(XposedInterface.Chain chain, Object result) throws Throwable; }
    private static final Object KEEP = new Object();

    public MainModule() { super(); }

    // ---------- вспомогательное ----------
    static void L(String msg) {
        Log.i(TAG, msg);
        MainModule m = inst;
        if (m != null) { try { m.log(Log.INFO, TAG, msg); } catch (Throwable ignored) { } }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> void sneak(Throwable t) throws T { throw (T) t; }

    /** Хук «после вызова»: оригинал выполняется, затем наш код может подменить результат. */
    private void hookAfter(Executable e, final After a) {
        try {
            e.setAccessible(true);
            hook(e).intercept(new XposedInterface.Hooker() {
                @Override public Object intercept(XposedInterface.Chain chain) {
                    Object r;
                    try { r = chain.proceed(); } catch (Throwable t) { MainModule.<RuntimeException>sneak(t); return null; }
                    try { Object nr = a.run(chain, r); return nr == KEEP ? r : nr; }
                    catch (Throwable t) { L("hook error: " + t); return r; }
                }
            });
        } catch (Throwable t) { L("hook failed " + e + ": " + t); }
    }

    private static synchronized void initPrefs(MainModule m) {
        inst = m;
        if (prefsReady) return;
        prefsReady = true;
        try {
            SharedPreferences p = m.getRemotePreferences(Settings.PREFS);
            Settings.setPrefs(p);
            listener = new SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override public void onSharedPreferenceChanged(SharedPreferences sp, String key) { Settings.changed(); }
            };
            p.registerOnSharedPreferenceChangeListener(listener);
        } catch (Throwable t) { L("prefs: " + t); }
    }

    // ---------- точки входа ----------
    @Override public void onSystemServerStarting(XposedModuleInterface.SystemServerStartingParam p) {
        initPrefs(this);
        hookTransition(p.getClassLoader(), "system_server");
    }

    @Override public void onPackageReady(XposedModuleInterface.PackageReadyParam p) {
        String n = p.getPackageName();
        ClassLoader cl = p.getClassLoader();
        if (n.equals("com.android.systemui")) {
            initPrefs(this);
            hookTransition(cl, n);
        } else if (n.equals("com.sec.android.app.launcher")) {
            initPrefs(this);
            L("loaded in launcher, api=" + getApiVersion() + " framework=" + getFrameworkName());
            hookTransition(cl, n);
            hookRectSpring(cl);
            hookHome();
            hookBackdrop(cl);
            if (Settings.b("debug_dump")) dumpClasses(cl);
        }
    }

    // ---------- системные переходы окон ----------
    private static synchronized SpringInterpolator sys() {
        int v = Settings.version();
        if (sysInterp == null || v != sysVer) {
            sysInterp = new SpringInterpolator(Settings.f("sys_damping"), Settings.f("sys_stiff"));
            sysVer = v;
        }
        return sysInterp;
    }

    private static void apply(Animation a) {
        if (a == null || a.getDuration() <= 0 || !Settings.b("sys_enabled")) return;
        SpringInterpolator si = sys();
        if (a instanceof AnimationSet)
            for (Animation c : ((AnimationSet) a).getAnimations()) c.setInterpolator(si);
        a.setInterpolator(si);
        a.setDuration((long) Settings.f("sys_duration"));
    }

    private void hookTransition(ClassLoader cl, String where) {
        if (transitionHooked) return;
        Class<?> c = Refl.cls(cl, "com.android.internal.policy.TransitionAnimation");
        if (c == null) { L("TransitionAnimation not found in " + where); return; }
        transitionHooked = true;
        int n = 0;
        for (Method m : c.getDeclaredMethods()) {
            if (!Animation.class.isAssignableFrom(m.getReturnType())) continue;
            hookAfter(m, new After() {
                @Override public Object run(XposedInterface.Chain chain, Object res) { apply((Animation) res); return KEEP; }
            });
            n++;
        }
        L("TransitionAnimation hooks=" + n + " in " + where);
    }

    // ---------- One UI Home: пружины открытия/закрытия ----------
    private void hookRectSpring(ClassLoader cl) {
        Class<?> c = Refl.cls(cl, HS + "anim.RectFSpringAnim");
        if (c == null) { L("RectFSpringAnim not found"); return; }
        for (final String name : new String[]{"xTuning", "yTuning", "scaleTuning"}) {
            for (Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(name)) continue;
                hookAfter(m, new After() {
                    private boolean logged = false;
                    @Override public Object run(XposedInterface.Chain chain, Object orig) throws Throwable {
                        if (!Settings.b("rect_enabled") || orig == null) return KEEP;
                        Object a = Refl.call(orig, "getFirst"), b = Refl.call(orig, "getSecond");
                        if (a instanceof Float && b instanceof Float) {
                            float s = (Float) a * Settings.f("rect_stiff_mult");
                            float d = Math.max(0.4f, (Float) b * Settings.f("rect_damp_mult"));
                            if (!logged) { logged = true; L("ORIG " + name + " = (" + a + ", " + b + ") -> (" + s + ", " + d + ")"); }
                            return orig.getClass().getConstructor(Object.class, Object.class).newInstance(s, d);
                        }
                        if (!logged) { logged = true; L("ORIG " + name + " types " + a + " / " + b); }
                        return KEEP;
                    }
                });
                L(name + " hooked");
            }
        }
    }

    // ---------- цвет иконки -> окно ----------
    private void hookBackdrop(ClassLoader cl) {
        Class<?> c = Refl.cls(cl, HS + "anim.floating.PlayerImpl");
        if (c == null) { L("PlayerImpl not found"); return; }
        int n = 0;
        for (Method m : c.getDeclaredMethods()) {
            final String name = m.getName();
            Class<?>[] pt = m.getParameterTypes();
            if (name.equals("setupForegroundView") && pt.length == 2 && Drawable.class.isAssignableFrom(pt[1])) {
                hookAfter(m, new After() {
                    @Override public Object run(XposedInterface.Chain chain, Object res) {
                        Object d = chain.getArg(1);
                        Backdrop.onForeground(chain.getThisObject(), d instanceof Drawable ? (Drawable) d : null);
                        return KEEP;
                    }
                });
                n++;
            } else if ((name.equals("setupBackgroundView") || name.equals("applyBackground")) ) {
                hookAfter(m, new After() {
                    @Override public Object run(XposedInterface.Chain chain, Object res) { Backdrop.apply(chain.getThisObject()); return KEEP; }
                });
                n++;
            } else if (name.equals("reset") && pt.length == 0) {
                hookAfter(m, new After() {
                    @Override public Object run(XposedInterface.Chain chain, Object res) { Backdrop.reset(chain.getThisObject()); return KEEP; }
                });
                n++;
            }
        }
        L("backdrop hooks=" + n);
    }

    // ---------- рабочий стол: разблокировка и нажатие ----------
    private void hookHome() {
        try {
            hookAfter(Activity.class.getDeclaredMethod("onResume"), new After() {
                @Override public Object run(XposedInterface.Chain chain, Object res) {
                    HomeAnimator.onActivityResumed((Activity) chain.getThisObject());
                    return KEEP;
                }
            });
            hookAfter(View.class.getDeclaredMethod("setPressed", boolean.class), new After() {
                @Override public Object run(XposedInterface.Chain chain, Object res) {
                    HomeAnimator.onPressed((View) chain.getThisObject(), (Boolean) chain.getArg(0));
                    return KEEP;
                }
            });
            L("home animations hooked");
        } catch (Throwable t) { L("home anim: " + t); }
    }

    // ---------- диагностика ----------
    private void dumpClasses(ClassLoader cl) {
        String[] names = {
            "anim.RectFSpringAnim", "anim.floating.PlayerImpl", "anim.floating.view.ContainerView",
            "anim.floating.calculator.SpringCalculator", "anim.floating.entity.FloatingOutputData"
        };
        for (String n : names) {
            Class<?> c = Refl.cls(cl, HS + n);
            if (c == null) { L("DUMP missing " + n); continue; }
            StringBuilder sb = new StringBuilder("DUMP " + n + "\n");
            for (Method m : c.getDeclaredMethods()) sb.append("  M ").append(m).append('\n');
            for (java.lang.reflect.Field f : c.getDeclaredFields()) sb.append("  F ").append(f).append('\n');
            L(sb.toString());
        }
    }
}
