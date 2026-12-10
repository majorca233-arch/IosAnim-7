package com.example.iosanim;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

public class MainActivity extends Activity implements XposedServiceHelper.OnServiceListener {
    private LinearLayout box;
    private volatile SharedPreferences prefs;
    private volatile boolean connected = false;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(18);
        box.setPadding(pad, dp(40), pad, dp(40));
        sv.addView(box);
        setContentView(sv);
        build();
        XposedServiceHelper.registerListener(this);
    }

    @Override public void onServiceBind(XposedService service) {
        try {
            prefs = service.getRemotePreferences(Settings.PREFS);
            Settings.setPrefs(prefs);
            connected = true;
        } catch (Throwable t) { connected = false; }
        runOnUiThread(new Runnable() { @Override public void run() { build(); } });
    }

    @Override public void onServiceDied(XposedService service) {
        connected = false;
        runOnUiThread(new Runnable() { @Override public void run() { build(); } });
    }

    private void build() {
        box.removeAllViews();
        title("iOS Animations");
        note(connected
                ? "✓ Модуль подключён к LSPosed. Изменения применяются сразу, к следующей анимации."
                : "⚠ Нет связи с LSPosed. Включите модуль в LSPosed (область: Система, System UI, One UI Home), перезагрузитесь и откройте приложение снова.");

        header("Переходы окон (система)");
        sw("sys_enabled", "Включить");
        sl("sys_duration", "Длительность, мс", 200, 900, 10, 0);
        sl("sys_damping", "Демпфирование (меньше = пружинистее)", 0.4f, 1.0f, 0.01f, 2);
        sl("sys_stiff", "Жёсткость (меньше = тянется дольше)", 6, 20, 0.5f, 1);

        header("Открытие/закрытие приложений (лаунчер)");
        sw("rect_enabled", "Включить");
        sl("rect_stiff_mult", "Жёсткость ×оригинал (меньше = мягче)", 0.2f, 1.5f, 0.05f, 2);
        sl("rect_damp_mult", "Демпфирование ×оригинал (меньше = отскок)", 0.5f, 1.2f, 0.01f, 2);
        sw("backdrop_enabled", "Цвет иконки перетекает в окно");

        header("Разблокировка");
        sw("unlock_enabled", "Включить");
        sl("unlock_scale", "Стартовый масштаб иконок", 1.0f, 3.5f, 0.1f, 1);
        sl("unlock_pivot_y", "Центр сжатия по высоте", 0.3f, 0.9f, 0.01f, 2);
        sl("unlock_hold_ms", "Пауза перед сжатием, мс", 0, 1000, 10, 0);
        sl("unlock_ms", "Длительность сжатия, мс", 300, 2000, 20, 0);
        sl("unlock_stagger", "Задержка от центра к краям, мс", 0, 500, 10, 0);
        sl("unlock_damp", "Демпфирование", 0.4f, 1.0f, 0.01f, 2);
        sl("unlock_stiff", "Жёсткость (меньше = плавнее)", 3, 20, 0.5f, 1);
        sw("unlock_search", "Поиск выезжает слева");

        header("Нажатие на иконку");
        sw("press_enabled", "Включить");
        sl("press_scale", "Масштаб при нажатии", 0.8f, 1.0f, 0.01f, 2);

        header("Отладка");
        sw("debug_dump", "Писать в лог методы классов лаунчера (после перезапуска)");

        Button restart = new Button(this);
        restart.setText("Перезапустить лаунчер (нужен root)");
        restart.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { restartLauncher(); }
        });
        box.addView(restart);

        Button reset = new Button(this);
        reset.setText("Сбросить настройки");
        reset.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                SharedPreferences p = prefs;
                if (p != null) { p.edit().clear().apply(); Settings.changed(); build(); }
            }
        });
        box.addView(reset);
    }

    private void restartLauncher() {
        new Thread(new Runnable() {
            @Override public void run() {
                String msg;
                try {
                    Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", "am force-stop com.sec.android.app.launcher"});
                    msg = p.waitFor() == 0 ? "Лаунчер перезапущен" : "Не удалось (нет root?)";
                } catch (Throwable t) { msg = "Не удалось: " + t.getMessage(); }
                final String m = msg;
                runOnUiThread(new Runnable() { @Override public void run() { Toast.makeText(MainActivity.this, m, Toast.LENGTH_SHORT).show(); } });
            }
        }).start();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void title(String t) {
        TextView v = new TextView(this);
        v.setText(t); v.setTextSize(26); v.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(v);
    }

    private void header(String t) {
        TextView v = new TextView(this);
        v.setText(t); v.setTextSize(17); v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(0, dp(24), 0, dp(6));
        box.addView(v);
    }

    private void note(String t) {
        TextView v = new TextView(this);
        v.setText(t); v.setTextSize(13); v.setPadding(0, dp(8), 0, 0);
        box.addView(v);
    }

    private void sw(final String key, String label) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setChecked(Settings.b(key));
        s.setPadding(0, dp(8), 0, dp(8));
        s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean on) {
                SharedPreferences p = prefs;
                if (p != null) p.edit().putBoolean(key, on).apply();
            }
        });
        box.addView(s, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void sl(final String key, final String label, final float min, float max, final float step, final int dec) {
        final TextView t = new TextView(this);
        t.setTextSize(14);
        t.setPadding(0, dp(10), 0, 0);
        final SeekBar sb = new SeekBar(this);
        sb.setMax(Math.round((max - min) / step));
        float cur = Settings.f(key);
        sb.setProgress(Math.round((cur - min) / step));
        t.setText(label + ": " + fmt(cur, dec));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                float v = min + p * step;
                t.setText(label + ": " + fmt(v, dec));
                SharedPreferences sp = prefs;
                if (fromUser && sp != null) sp.edit().putFloat(key, v).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        box.addView(t);
        box.addView(sb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private static String fmt(float v, int dec) { return String.format(java.util.Locale.US, "%." + dec + "f", v); }
}
