package neel.nex.player;

import android.content.Context;
import android.os.Build;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

import java.util.Locale;

/** App interface language choice: System default, English or Russian.
 *  Uses AppCompatDelegate.setApplicationLocales (Android 13+ delegates
 *  to system LocaleManager; Android 7-12 applies via AppCompat and
 *  persists the tag in Prefs). */
final class AppLanguage {
    static final String SYSTEM = "system";
    static final String EN = "en";
    static final String RU = "ru";

    static final String[] VALUES = {SYSTEM, EN, RU};
    static final int[] LABELS = {
            R.string.settings_app_lang_system,
            R.string.settings_app_lang_en,
            R.string.settings_app_lang_ru
    };

    private AppLanguage() {}

    static String normalize(String value) {
        if (value == null) return SYSTEM;
        String v = value.trim().toLowerCase(Locale.ROOT);
        if (EN.equals(v) || v.startsWith("en-") || v.startsWith("en_")) return EN;
        if (RU.equals(v) || v.startsWith("ru-") || v.startsWith("ru_")) return RU;
        return SYSTEM;
    }

    static int labelRes(String value) {
        switch (normalize(value)) {
            case EN: return R.string.settings_app_lang_en;
            case RU: return R.string.settings_app_lang_ru;
            default: return R.string.settings_app_lang_system;
        }
    }

    static int indexOf(String value) {
        String norm = normalize(value);
        for (int i = 0; i < VALUES.length; i++) {
            if (VALUES[i].equals(norm)) return i;
        }
        return 0;
    }

    static LocaleListCompat toLocaleList(String value) {
        String norm = normalize(value);
        if (SYSTEM.equals(norm)) return LocaleListCompat.getEmptyLocaleList();
        return LocaleListCompat.forLanguageTags(norm);
    }

    static String fromLocaleList(LocaleListCompat locales) {
        if (locales == null || locales.isEmpty()) return SYSTEM;
        Locale first = locales.get(0);
        if (first == null) return SYSTEM;
        return normalize(first.getLanguage());
    }

    static String current(Context ctx) {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                return fromLocaleList(AppCompatDelegate.getApplicationLocales());
            } catch (Throwable ignored) {}
        }
        return ctx == null ? SYSTEM : new Prefs(ctx).appLanguage();
    }

    static void applySaved(Context ctx) {
        if (ctx == null || Build.VERSION.SDK_INT >= 33) return;
        try {
            String saved = new Prefs(ctx).appLanguage();
            LocaleListCompat target = toLocaleList(saved);
            if (!target.equals(AppCompatDelegate.getApplicationLocales())) {
                AppCompatDelegate.setApplicationLocales(target);
            }
        } catch (Throwable ignored) {}
    }

    static void set(Context ctx, String value) {
        if (ctx == null) return;
        String norm = normalize(value);
        new Prefs(ctx).setAppLanguage(norm);
        AppCompatDelegate.setApplicationLocales(toLocaleList(norm));
        try {
            RemoteWidgetProvider.updateAll(ctx);
        } catch (Throwable ignored) {}
    }
}
