package kz.tvpult;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Настройки: IP телевизора, ключ сопряжения, MAC-адреса, шаг громкости. */
final class Prefs {
    private final SharedPreferences sp;

    Prefs(Context ctx) {
        sp = ctx.getApplicationContext().getSharedPreferences("tv", Context.MODE_PRIVATE);
    }

    String host() { return sp.getString("host", ""); }
    String key() { return sp.getString("key", ""); }
    int volumeStep() { return sp.getInt("vol_step", 3); }
    boolean autoListen() { return sp.getBoolean("auto_listen", false); }

    boolean isPaired() { return !host().isEmpty() && !key().isEmpty(); }

    String cloudCode() { return sp.getString("cloud_code", ""); }
    boolean cloudEnabled() { return sp.getBoolean("cloud_on", false); }
    long catalogSyncedAt() { return sp.getLong("catalog_at", 0); }
    String cloudStatus() { return sp.getString("cloud_status", ""); }

    void saveCloudCode(String code) { sp.edit().putString("cloud_code", code.trim()).putLong("catalog_at", 0).apply(); }
    void saveCloudEnabled(boolean on) { sp.edit().putBoolean("cloud_on", on).apply(); }
    void saveCatalogSyncedAt(long t) { sp.edit().putLong("catalog_at", t).apply(); }
    void saveCloudStatus(String s) { sp.edit().putString("cloud_status", s).apply(); }

    List<String> macs() {
        String s = sp.getString("macs", "");
        List<String> out = new ArrayList<>();
        for (String m : s.split(",")) {
            String n = Wol.normalize(m);
            if (n != null) out.add(n);
        }
        return out;
    }

    void saveHost(String host) { sp.edit().putString("host", host.trim()).apply(); }
    void saveKey(String key) { sp.edit().putString("key", key).apply(); }
    void saveVolumeStep(int step) { sp.edit().putInt("vol_step", Math.max(1, Math.min(10, step))).apply(); }
    void saveAutoListen(boolean on) { sp.edit().putBoolean("auto_listen", on).apply(); }

    void saveMacs(List<String> macs) {
        sp.edit().putString("macs", android.text.TextUtils.join(",", macs)).apply();
    }

    void saveMacsText(String text) {
        List<String> out = new ArrayList<>();
        for (String m : Arrays.asList(text.split("[,;\\s]+"))) {
            String n = Wol.normalize(m);
            if (n != null && !out.contains(n)) out.add(n);
        }
        saveMacs(out);
    }
}
