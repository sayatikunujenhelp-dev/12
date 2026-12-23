package dev.fluidbar.mod;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.*;

public final class SettingsActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        build();
    }

    private void build() {
        SharedPreferences prefs = getSharedPreferences("c", MODE_PRIVATE);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(pad, pad, pad, pad);
        for (Object[] item : Config.ITEMS) {
            String key = (String) item[0], name = (String) item[1];
            int min = (Integer) item[2], max = (Integer) item[3];
            TextView label = new TextView(this);
            SeekBar bar = new SeekBar(this);
            bar.setMin(min);
            bar.setMax(max);
            bar.setProgress(prefs.getInt(key, (Integer) item[4]));
            label.setText(name + ": " + bar.getProgress());
            label.setPadding(0, pad, 0, pad / 3);
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int value, boolean user) {
                    label.setText(name + ": " + value);
                    if (!user) return;
                    prefs.edit().putInt(key, value).apply();
                    notifyBar();
                }
                @Override public void onStartTrackingTouch(SeekBar s) { }
                @Override public void onStopTrackingTouch(SeekBar s) { }
            });
            list.addView(label);
            list.addView(bar);
        }
        Button reset = new Button(this);
        reset.setText("Сбросить");
        reset.setOnClickListener(v -> {
            prefs.edit().clear().apply();
            notifyBar();
            build();
        });
        list.addView(reset);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(list);
        setContentView(scroll);
    }

    private void notifyBar() {
        sendBroadcast(new Intent(Config.CHANGED).setPackage("com.android.systemui"));
    }
}
