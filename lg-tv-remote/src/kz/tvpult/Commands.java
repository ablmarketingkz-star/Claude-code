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

    static final String PAUSE = "media:pause";
    static final String PLAY = "media:play";
    static final String YT_MUSIC = "yt:музыка";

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
                if (cmd.startsWith("chid:")) {
                    tv.request("tv/openChannel", obj("channelId", cmd.substring(5)));
                    return "Канал переключён";
                }
                if (cmd.startsWith("chrel:")) {
                    int n = clamp(parseInt(cmd.substring(6)), -10, 10);
                    for (int i = 0; i < Math.abs(n); i++) {
                        tv.request(n > 0 ? "tv/channelUp" : "tv/channelDown", null);
                        LgTv.sleep(300);
                    }
                    return "Канал переключён";
                }
                if (cmd.startsWith("vol:")) {
                    int v = clamp(parseInt(cmd.substring(4)), 0, 100);
                    tv.request("audio/setVolume", obj("volume", v));
                    return "Громкость " + v;
                }
                if (cmd.startsWith("volrel:")) {
                    int n = clamp(parseInt(cmd.substring(7)), -30, 30);
                    for (int i = 0; i < Math.abs(n); i++) {
                        tv.request(n > 0 ? "audio/volumeUp" : "audio/volumeDown", null);
                        LgTv.sleep(120);
                    }
                    return n >= 0 ? "Громче" : "Тише";
                }
                if (cmd.startsWith("app:")) {
                    tv.request("system.launcher/launch", obj("id", cmd.substring(4)));
                    return "Открываю приложение";
                }
                if (cmd.startsWith("appname:")) return appByName(tv, cmd.substring(8));
                if (cmd.startsWith("input:")) {
                    String id = cmd.substring(6);
                    tv.request("tv/switchInput", obj("inputId", id));
                    return "Вход " + id.replace('_', ' ');
                }
                if (cmd.startsWith("media:")) {
                    switch (cmd.substring(6)) {
                        case "pause": tv.request("media.controls/pause", null); return "Пауза";
                        case "play": tv.request("media.controls/play", null); return "Продолжаю";
                        case "stop": tv.request("media.controls/stop", null); return "Стоп";
                        case "rewind": tv.request("media.controls/rewind", null); return "Назад";
                        case "ff": tv.request("media.controls/fastForward", null); return "Вперёд";
                        default: throw new TvException("Неизвестная команда: " + cmd);
                    }
                }
                if (cmd.startsWith("yt:")) return youtubeSearch(tv, cmd.substring(3));
                throw new TvException("Неизвестная команда: " + cmd);
        }
    }

    private static int parseInt(String s) throws TvException {
        try {
            return (int) Math.round(Double.parseDouble(s.trim()));
        } catch (NumberFormatException e) {
            throw new TvException("Неверное число: " + s);
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Приложения на телевизоре: [{id, title}]. */
    static JSONArray launchPoints(LgTv tv) throws IOException {
        JSONArray out = new JSONArray();
        try {
            JSONArray list = tv.request("com.webos.applicationManager/listLaunchPoints", null)
                    .optJSONArray("launchPoints");
            if (list == null) return out;
            for (int i = 0; i < list.length(); i++) {
                JSONObject a = list.optJSONObject(i);
                if (a == null || a.optString("id").isEmpty()) continue;
                JSONObject o = new JSONObject();
                o.put("id", a.optString("id"));
                o.put("title", a.optString("title"));
                out.put(o);
            }
        } catch (TvException | JSONException ignored) {
            // телевизор не отдал список
        }
        return out;
    }

    /** Каналы для облака: [{id, number, name}]. */
    static JSONArray channelCatalog(LgTv tv) throws IOException {
        JSONArray out = new JSONArray();
        JSONArray list = channels(tv);
        for (int i = 0; i < list.length() && out.length() < 300; i++) {
            JSONObject ch = list.optJSONObject(i);
            if (ch == null || ch.optString("channelId").isEmpty()) continue;
            try {
                JSONObject o = new JSONObject();
                o.put("id", ch.optString("channelId"));
                o.put("number", ch.optString("channelNumber"));
                o.put("name", ch.optString("channelName"));
                out.put(o);
            } catch (JSONException ignored) { }
        }
        return out;
    }

    /** Открыть YouTube с поиском (например «музыка»). */
    static String youtubeSearch(LgTv tv, String query) throws IOException, TvException {
        String q = query.trim();
        JSONObject params = new JSONObject();
        JSONObject body = new JSONObject();
        try {
            params.put("contentTarget", "https://www.youtube.com/tv#/search?q="
                    + java.net.URLEncoder.encode(q, "UTF-8").replace("+", "%20"));
            body.put("id", YOUTUBE_APP);
            body.put("params", params);
        } catch (JSONException | java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
        tv.request("system.launcher/launch", body);
        return "YouTube: " + q;
    }

    /** Входы телевизора для облака: [{id, label}]. */
    static JSONArray inputCatalog(LgTv tv) throws IOException {
        JSONArray out = new JSONArray();
        try {
            JSONArray list = tv.request("tv/getExternalInputList", null).optJSONArray("devices");
            if (list == null) return out;
            for (int i = 0; i < list.length(); i++) {
                JSONObject d = list.optJSONObject(i);
                if (d == null || d.optString("id").isEmpty()) continue;
                JSONObject o = new JSONObject();
                o.put("id", d.optString("id"));
                o.put("label", d.optString("label", d.optString("id")));
                out.put(o);
            }
        } catch (TvException | JSONException ignored) {
            // телевизор не отдал список
        }
        return out;
    }

    static String appByName(LgTv tv, String name) throws IOException, TvException {
        String q = simplify(name);
        if (q.contains("youtube") || q.contains("ютуб")) {
            tv.request("system.launcher/launch", obj("id", YOUTUBE_APP));
            return "Открываю YouTube";
        }
        JSONArray apps = launchPoints(tv);
        JSONObject best = null;
        for (int i = 0; i < apps.length(); i++) {
            JSONObject a = apps.optJSONObject(i);
            String t = simplify(a.optString("title"));
            if (!t.isEmpty() && (t.contains(q) || q.contains(t))) {
                if (best == null || t.length() < simplify(best.optString("title")).length()) best = a;
            }
        }
        if (best == null) throw new TvException("Не нашёл приложение «" + name + "»");
        tv.request("system.launcher/launch", obj("id", best.optString("id")));
        return "Открываю " + best.optString("title");
    }

    /** Список каналов; пустой, если телевизор его не отдаёт (например, нет эфирного ТВ). */
    static JSONArray channels(LgTv tv) throws IOException {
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
        int bestScore = Integer.MIN_VALUE;
        for (int i = 0; i < list.length(); i++) {
            JSONObject ch = list.optJSONObject(i);
            if (ch == null) continue;
            String name = simplify(ch.optString("channelName"));
            if (name.isEmpty()) continue;
            int score;
            if (name.equals(q)) score = 100000;                       // точное совпадение
            else if (name.contains(q)) score = 50000 - name.length(); // «хабар» → «Хабар» раньше «Хабар 24»
            else if (q.contains(name)) score = name.length();         // «хабар 24 канал» → самое длинное
            else continue;
            if (score > bestScore) {
                bestScore = score;
                best = ch;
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
