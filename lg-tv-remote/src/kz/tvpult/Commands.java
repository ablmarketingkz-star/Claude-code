package kz.tvpult;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Locale;

/** Выполнение команд на уже подключённом телевизоре. Без зависимостей от Android. */
final class Commands {
    private Commands() { }

    static final String ON = "on";
    static final String OFF = "off";
    static final String VOL_UP = "volup";
    static final String VOL_DOWN = "voldown";
    static final String CH_UP = "chup";
    static final String CH_DOWN = "chdown";
    static final String YOUTUBE = "youtube";
    static final String MUTE = "mute";
    static final String UNMUTE = "unmute";

    static final String YOUTUBE_APP = "youtube.leanback.v4";
    static final String LIVE_TV_APP = "com.webos.app.livetv";

    /** Выполняет команду (кроме ON — она идёт через Wake-on-LAN) и возвращает текст для пользователя. */
    static String execute(LgTv tv, String cmd, int volumeStep) throws IOException, TvException {
        switch (cmd) {
            case OFF:
                tv.request("system/turnOff", null);
                return "Телевизор выключается";
            case VOL_UP:
            case VOL_DOWN: {
                String uri = VOL_UP.equals(cmd) ? "audio/volumeUp" : "audio/volumeDown";
                for (int i = 0; i < Math.max(1, volumeStep); i++) {
                    tv.request(uri, null);
                    LgTv.sleep(120);
                }
                return VOL_UP.equals(cmd) ? "Громче" : "Тише";
            }
            case CH_UP:
                tv.request("tv/channelUp", null);
                return "Следующий канал";
            case CH_DOWN:
                tv.request("tv/channelDown", null);
                return "Предыдущий канал";
            case YOUTUBE:
                tv.request("system.launcher/launch", obj("id", YOUTUBE_APP));
                return "Открываю YouTube";
            case MUTE:
                tv.request("audio/setMute", obj("mute", true));
                return "Звук выключен";
            case UNMUTE:
                tv.request("audio/setMute", obj("mute", false));
                return "Звук включён";
            default:
                if (cmd.startsWith("ch:")) return channelByNumber(tv, cmd.substring(3));
                if (cmd.startsWith("chname:")) return channelByName(tv, cmd.substring(7));
                throw new TvException("Неизвестная команда: " + cmd);
        }
    }

    /** Список каналов; пустой, если телевизор его не отдаёт (например, нет эфирного ТВ). */
    private static JSONArray channels(LgTv tv) throws IOException {
        try {
            JSONArray list = tv.request("tv/getChannelList", null).optJSONArray("channelList");
            return list != null ? list : new JSONArray();
        } catch (TvException e) {
            return new JSONArray();
        }
    }

    private static String stripZeros(String s) {
        String t = s.trim().replaceFirst("^0+(?=\\d)", "");
        return t;
    }

    static String channelByNumber(LgTv tv, String number) throws IOException, TvException {
        String target = stripZeros(number);
        JSONArray list = channels(tv);
        for (int i = 0; i < list.length(); i++) {
            JSONObject ch = list.optJSONObject(i);
            if (ch == null) continue;
            if (stripZeros(ch.optString("channelNumber")).equals(target)) {
                tv.request("tv/openChannel", obj("channelId", ch.optString("channelId")));
                String name = ch.optString("channelName");
                return "Канал " + target + (name.isEmpty() ? "" : " — " + name);
            }
        }
        // Список недоступен или канала в нём нет — набираем номер кнопками пульта.
        if (list.length() == 0) {
            try {
                tv.request("system.launcher/launch", obj("id", LIVE_TV_APP));
                LgTv.sleep(2500);
            } catch (TvException ignored) {
                // уже в эфирном ТВ или приложение называется иначе
            }
        }
        String[] keys = new String[target.length() + 1];
        for (int i = 0; i < target.length(); i++) keys[i] = String.valueOf(target.charAt(i));
        keys[target.length()] = "ENTER";
        tv.buttons(keys);
        return "Канал " + target;
    }

    static String simplify(String s) {
        return s.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[^a-zа-я0-9]", "");
    }

    static String channelByName(LgTv tv, String query) throws IOException, TvException {
        String q = simplify(query);
        if (q.isEmpty()) throw new TvException("Не понял, какой канал нужен");
        JSONArray list = channels(tv);
        JSONObject best = null;
        for (int i = 0; i < list.length(); i++) {
            JSONObject ch = list.optJSONObject(i);
            if (ch == null) continue;
            String name = simplify(ch.optString("channelName"));
            if (name.isEmpty()) continue;
            if (name.contains(q) || q.contains(name)) {
                if (best == null || name.length() < simplify(best.optString("channelName")).length()) best = ch;
            }
        }
        if (best == null) throw new TvException("Не нашёл канал «" + query + "»");
        tv.request("tv/openChannel", obj("channelId", best.optString("channelId")));
        return "Канал " + best.optString("channelNumber") + " — " + best.optString("channelName");
    }

    static JSONObject obj(String key, Object value) {
        try {
            return new JSONObject().put(key, value);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
