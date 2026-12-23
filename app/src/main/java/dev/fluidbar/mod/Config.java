package dev.fluidbar.mod;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/** Настройки живут в приложении; System UI читает их через call(). */
public final class Config extends ContentProvider {
    static final Uri URI = Uri.parse("content://dev.fluidbar.mod.config");
    static final String CHANGED = "dev.fluidbar.mod.CHANGED";
    // ключ, название, мин, макс, по умолчанию
    static final Object[][] ITEMS = {
        {"center", "По центру у камеры (0 или 1)", 0, 1, 0},
        {"x", "Отступ от левого края, dp", 0, 200, 62},
        {"w", "Ширина пилюли, dp", 60, 170, 108},
        {"h", "Высота пилюли, dp", 16, 32, 26},
        {"alpha", "Непрозрачность, %", 40, 100, 100},
        {"speed", "Скорость анимации, %", 50, 200, 100},
        {"bounce", "Отскок (больше = сильнее пружинит)", 0, 70, 35},
        {"camy", "Ореол камеры: ниже на, dp", 0, 20, 4},
        {"texty", "Текст погружения: ниже на, dp", 0, 40, 10},
        {"lyr", "Лирика (0 выкл, 1 вкл)", 0, 1, 1},
        {"hide", "Скрывать штатный чип Samsung (0 или 1)", 0, 1, 1},
    };

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle b = new Bundle();
        for (Object[] i : ITEMS) {
            b.putInt((String) i[0], getContext().getSharedPreferences("c", Context.MODE_PRIVATE)
                    .getInt((String) i[0], (Integer) i[4]));
        }
        return b;
    }

    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
