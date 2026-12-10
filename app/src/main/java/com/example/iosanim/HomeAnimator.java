package com.example.iosanim;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.LinearInterpolator;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Рабочий стол. Разблокировка (по эталонному видео):
 *  1) при выключении экрана иконки прячутся «в заранее увеличенном» состоянии (alpha 0, масштаб ×S, поиск слева);
 *  2) при разблокировке: поиск выезжает слева, иконки проявляются крупными, затем пружинно сжимаются к центру.
 */
public class HomeAnimator {
    private static final String TAG = "IosAnim: ";
    private static volatile WeakReference<Activity> home;
    private static boolean registered = false, loggedHome = false, loggedIcons = false;
    private static ValueAnimator current;
    private static final Handler UI = new Handler(Looper.getMainLooper());

    // подготовленное состояние
    private static boolean prepared = false;
    private static long preparedAt = 0;
    private static final List<View> pIcons = new ArrayList<>(), pBars = new ArrayList<>();
    private static final Map<ViewGroup, boolean[]> clipSaved = new HashMap<>();
    private static float screenW = 1080f;
    private static float[] pDelay = new float[0];

    private static SpringInterpolator pressIn, pressOut;
    private static final ConcurrentHashMap<Class<?>, Integer> KIND = new ConcurrentHashMap<>(); // 0 нет, 1 иконка, 2 поиск

    private static synchronized void ensurePress() {
        if (pressIn == null) { pressIn = new SpringInterpolator(0.9, 20); pressOut = new SpringInterpolator(0.5, 16); }
    }

    public static void onActivityResumed(Activity a) {
        if (!isHome(a)) return;
        home = new WeakReference<>(a);
        if (!loggedHome) { loggedHome = true; MainModule.L("home activity = " + a.getClass().getName()); }
        register(a.getApplicationContext());
        maybeRelease(a);
    }

    private static boolean isHome(Activity a) {
        Intent i = a.getIntent();
        if (i != null && i.hasCategory(Intent.CATEGORY_HOME)) return true;
        String n = a.getClass().getName();
        return n.contains("Launcher") || n.contains("HomeActivity");
    }

    private static void register(final Context ctx) {
        if (registered || ctx == null) return;
        registered = true;
        try {
            BroadcastReceiver r = new BroadcastReceiver() {
                @Override public void onReceive(final Context c, Intent i) {
                    String act = i.getAction();
                    if (Intent.ACTION_SCREEN_OFF.equals(act)) prepare();
                    else if (Intent.ACTION_USER_PRESENT.equals(act)) play();
                    else if (Intent.ACTION_SCREEN_ON.equals(act))
                        UI.postDelayed(new Runnable() { @Override public void run() { maybeRelease(c); } }, 1500);
                }
            };
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_SCREEN_OFF);
            f.addAction(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_USER_PRESENT);
            if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED);
            else ctx.registerReceiver(r, f);
            MainModule.L("unlock receiver registered");
        } catch (Throwable t) { registered = false; MainModule.L("receiver: " + t); }
    }

    /** Если экран включился без блокировки (USER_PRESENT может не прийти) — не оставляем иконки спрятанными. */
    private static void maybeRelease(Context ctx) {
        try {
            if (!prepared || current != null) return;
            if (SystemClock.uptimeMillis() - preparedAt < 1200) return;
            KeyguardManager km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null && !km.isKeyguardLocked()) play();
        } catch (Throwable t) { MainModule.L("release: " + t); }
    }

    // ---------- подготовка (экран выключается) ----------
    private static void prepare() {
        try {
            Settings.refresh();
            if (!Settings.b("unlock_enabled")) return;
            if (prepared) { restoreAll(); }
            Activity a = home == null ? null : home.get();
            if (a == null || a.isFinishing() || a.isDestroyed()) return;
            View root = a.getWindow().getDecorView();
            if (!root.isShown()) return;
            DisplayMetrics dm = root.getResources().getDisplayMetrics();
            screenW = dm.widthPixels;
            pIcons.clear(); pBars.clear();
            collect(root, pIcons, pBars, dm.density);
            if (!loggedIcons) {
                loggedIcons = true;
                Set<String> names = new HashSet<>();
                for (View v : pIcons) names.add(v.getClass().getName());
                MainModule.L("unlock icons=" + pIcons.size() + " bars=" + pBars.size() + " classes=" + names);
            }
            if (pIcons.isEmpty() && pBars.isEmpty()) return;

            float S = Settings.f("unlock_scale");
            float cx = dm.widthPixels / 2f, cy = dm.heightPixels * Settings.f("unlock_pivot_y");
            boolean search = Settings.b("unlock_search");
            int[] loc = new int[2];
            float stag = Settings.f("unlock_stagger");
            float[] dist = new float[pIcons.size()];
            float maxD = 1f;
            int idx = 0;
            for (View v : pIcons) {
                disableClip(v);
                v.getLocationOnScreen(loc);
                dist[idx] = (float) Math.hypot(cx - (loc[0] + v.getWidth() / 2f), cy - (loc[1] + v.getHeight() / 2f));
                maxD = Math.max(maxD, dist[idx]);
                idx++;
                v.setPivotX(cx - loc[0]);
                v.setPivotY(cy - loc[1]);
                v.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                v.setAlpha(0f);
                v.setScaleX(S); v.setScaleY(S);
            }
            pDelay = new float[dist.length];
            for (int i = 0; i < dist.length; i++) pDelay[i] = stag * dist[i] / maxD;
            if (search) {
                for (View v : pBars) {
                    v.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                    v.setAlpha(0f);
                    v.setTranslationX(-0.55f * screenW);
                }
            } else pBars.clear();
            prepared = true;
            preparedAt = SystemClock.uptimeMillis();
        } catch (Throwable t) { MainModule.L("prepare: " + t); restoreAll(); }
    }

    // ---------- воспроизведение (разблокировка) ----------
    private static void play() {
        try {
            Settings.refresh();
            if (!Settings.b("unlock_enabled")) { if (prepared) restoreAll(); return; }
            if (current != null) current.cancel();
            if (!prepared) prepare();
            if (!prepared) return;
            Activity a = home == null ? null : home.get();
            if (a == null || a.isFinishing() || a.isDestroyed()) { restoreAll(); return; }

            final List<View> icons = new ArrayList<>(pIcons), bars = new ArrayList<>(pBars);
            final float S = Settings.f("unlock_scale"), hold = Settings.f("unlock_hold_ms"), zoom = Settings.f("unlock_ms");
            final float searchMs = 550f, fadeMs = 200f, W = screenW;
            final float fadeStart = Math.max(0f, hold - fadeMs * 0.5f);
            final SpringInterpolator zoomSp = new SpringInterpolator(Settings.f("unlock_damp"), Settings.f("unlock_stiff"));
            final SpringInterpolator searchSp = new SpringInterpolator(0.8, 11);
            final float maxDelay = Settings.f("unlock_stagger");
            final float[] delays = pDelay;
            final float total = Math.max(hold + zoom + maxDelay, searchMs);

            final ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
            va.setDuration((long) total);
            va.setInterpolator(new LinearInterpolator());
            va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator anim) {
                    float t = (Float) anim.getAnimatedValue() * total;
                    float al = Math.max(0f, Math.min(1f, (t - fadeStart) / fadeMs));
                    for (int i = 0, n = icons.size(); i < n; i++) {
                        float dl = i < delays.length ? delays[i] : 0f;
                        float zp = Math.max(0f, Math.min(1f, (t - hold - dl) / zoom));
                        float sc = S + (1f - S) * zoomSp.getInterpolation(zp);
                        View v = icons.get(i);
                        v.setAlpha(al); v.setScaleX(sc); v.setScaleY(sc);
                    }
                    float sp = Math.max(0f, Math.min(1f, t / searchMs));
                    float ss = searchSp.getInterpolation(sp);
                    for (int i = 0, n = bars.size(); i < n; i++) {
                        View v = bars.get(i);
                        v.setAlpha(Math.min(1f, sp * 4f));
                        v.setTranslationX(-0.55f * W * (1f - ss));
                    }
                }
            });
            va.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator an) { restoreAll(); current = null; }
                @Override public void onAnimationCancel(Animator an) { restoreAll(); }
            });
            current = va;
            va.start();
        } catch (Throwable t) { MainModule.L("unlock: " + t); restoreAll(); }
    }

    private static void restoreAll() {
        try {
            for (View v : pIcons) reset(v);
            for (View v : pBars) reset(v);
            for (Map.Entry<ViewGroup, boolean[]> e : clipSaved.entrySet()) {
                e.getKey().setClipChildren(e.getValue()[0]);
                e.getKey().setClipToPadding(e.getValue()[1]);
            }
        } catch (Throwable t) { MainModule.L("restore: " + t); }
        clipSaved.clear(); pIcons.clear(); pBars.clear();
        prepared = false;
    }

    private static void reset(View v) {
        v.setAlpha(1f); v.setScaleX(1f); v.setScaleY(1f);
        v.setTranslationX(0f); v.setTranslationY(0f);
        v.setLayerType(View.LAYER_TYPE_NONE, null);
        v.resetPivot();
    }

    /** Иконки увеличены сильно — отключаем обрезку по границам родителей, пока идёт анимация. */
    private static void disableClip(View v) {
        ViewParent p = v.getParent();
        while (p instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) p;
            if (!clipSaved.containsKey(g)) {
                clipSaved.put(g, new boolean[]{g.getClipChildren(), g.getClipToPadding()});
                g.setClipChildren(false);
                g.setClipToPadding(false);
            }
            p = g.getParent();
        }
    }

    private static void collect(View v, List<View> icons, List<View> bars, float d) {
        if (icons.size() >= 120 || v.getVisibility() != View.VISIBLE) return;
        int kind = kindOf(v, d);
        if (kind == 1) { if (v.isShown()) icons.add(v); return; }
        if (kind == 2) { if (v.isShown()) bars.add(v); return; }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), icons, bars, d);
        }
    }

    // ---------- нажатие ----------
    public static void onPressed(View v, boolean pressed) {
        if (!Settings.b("press_enabled")) return;
        if (prepared) return;
        if (kindOf(v, v.getResources().getDisplayMetrics().density) != 1) return;
        ensurePress();
        float s = pressed ? Settings.f("press_scale") : 1f;
        v.animate().scaleX(s).scaleY(s).setDuration(pressed ? 140 : 420)
                .setInterpolator(pressed ? pressIn : pressOut).start();
    }

    /** 1 — иконка приложения, 2 — строка поиска, 0 — остальное. */
    private static int kindOf(View v, float d) {
        Integer cls = KIND.get(v.getClass());
        if (cls == null) {
            String n = v.getClass().getName().toLowerCase();
            boolean bad = n.contains("badge") || n.contains("indicator") || n.contains("page")
                    || n.contains("setting") || n.contains("edit");
            int c = 0;
            if (!bad && n.contains("icon")) c = 1;
            else if (!bad && n.contains("search")) c = 2;
            cls = c;
            KIND.put(v.getClass(), cls);
        }
        float w = v.getWidth() / d, h = v.getHeight() / d;
        if (cls == 1) return (w >= 36 && w <= 140 && h >= 36 && h <= 170) ? 1 : 0;
        if (cls == 2) return (w >= 200 && h >= 30 && h <= 120) ? 2 : 0;
        return 0;
    }
}
