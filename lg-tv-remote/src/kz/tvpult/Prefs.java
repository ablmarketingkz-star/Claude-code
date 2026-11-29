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
    boolean autoListen() { return sp.getBoolean("auto_listen", true); }

    boolean isPaired() { return !host().isEmpty() && !key().isEmpty(); }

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
