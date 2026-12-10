package com.example.iosanim;

import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.Map;

/** Настройки: значения по умолчанию + чтение из Remote Preferences (их выдаёт фреймворк). */
public class Settings {
    public static final String PREFS = "iosanim_prefs";
    private static final Map<String, Object> DEF = new HashMap<>();
    private static volatile SharedPreferences sp;
    private static volatile int version = 0;

    static {
        // Системные переходы окон
        DEF.put("sys_enabled", true);
        DEF.put("sys_duration", 480f);
        DEF.put("sys_damping", 0.72f);
        DEF.put("sys_stiff", 11f);
        // Лаунчер: открытие/закрытие приложений
        DEF.put("rect_enabled", true);
        DEF.put("rect_stiff_mult", 0.55f);
        DEF.put("rect_damp_mult", 0.85f);
        // Цвет иконки «перетекает» в окно
        DEF.put("backdrop_enabled", true);
        // Разблокировка
        DEF.put("unlock_enabled", true);
        DEF.put("unlock_scale", 2.2f);
        DEF.put("unlock_pivot_y", 0.6f);
        DEF.put("unlock_hold_ms", 450f);
        DEF.put("unlock_ms", 1000f);
        DEF.put("unlock_stagger", 120f);
        DEF.put("unlock_damp", 0.95f);
        DEF.put("unlock_stiff", 6f);
        DEF.put("unlock_search", true);
        // Нажатие на иконку
        DEF.put("press_enabled", true);
        DEF.put("press_scale", 0.92f);
        // Отладка
        DEF.put("debug_dump", false);
    }

    public static void setPrefs(SharedPreferences p) { sp = p; version++; }
    public static void changed() { version++; }
    public static int version() { return version; }
    /** Оставлено для совместимости: Remote Preferences обновляются сами. */
    public static void refresh() { }

    public static float f(String k) {
        Object d = DEF.get(k);
        float def = d instanceof Float ? (Float) d : 0f;
        try { SharedPreferences s = sp; return s == null ? def : s.getFloat(k, def); }
        catch (Throwable t) { return def; }
    }

    public static boolean b(String k) {
        Object d = DEF.get(k);
        boolean def = d instanceof Boolean && (Boolean) d;
        try { SharedPreferences s = sp; return s == null ? def : s.getBoolean(k, def); }
        catch (Throwable t) { return def; }
    }
}
