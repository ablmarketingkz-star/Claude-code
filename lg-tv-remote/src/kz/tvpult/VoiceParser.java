package kz.tvpult;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Разбор голосовой команды на русском: «громче», «пятый канал», «канал Хабар», «открой ютуб». */
final class VoiceParser {
    private VoiceParser() { }

    private static final Map<String, Integer> NUMBERS = new HashMap<>();
    private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(
            "включи", "включить", "открой", "поставь", "переключи", "переключить", "покажи",
            "давай", "канал", "канале", "каналу", "на", "по", "телевизор", "телевизоре",
            "телевизору", "тв", "телек", "телик", "пожалуйста", "мне", "хочу", "смотреть", "ка"));

    private static final Set<String> YT_WORDS = new HashSet<>(Arrays.asList(
            "ютуб", "ютубе", "ютуба", "youtube", "you", "tube", "ю", "туб", "в", "найди", "запусти",
            "поставь", "открой", "включи"));

    static {
        String[][] cardinal = {
                {"1", "один", "одна"}, {"2", "два", "две"}, {"3", "три"}, {"4", "четыре"},
                {"5", "пять"}, {"6", "шесть"}, {"7", "семь"}, {"8", "восемь"}, {"9", "девять"},
                {"10", "десять"}, {"11", "одиннадцать"}, {"12", "двенадцать"},
                {"13", "тринадцать"}, {"14", "четырнадцать"}, {"15", "пятнадцать"},
                {"16", "шестнадцать"}, {"17", "семнадцать"}, {"18", "восемнадцать"},
                {"19", "девятнадцать"}, {"20", "двадцать"}, {"30", "тридцать"}, {"40", "сорок"},
                {"50", "пятьдесят"}, {"60", "шестьдесят"}, {"70", "семьдесят"},
                {"80", "восемьдесят"}, {"90", "девяносто"}, {"100", "сто"},
        };
        for (String[] row : cardinal) {
            for (int i = 1; i < row.length; i++) NUMBERS.put(row[i], Integer.parseInt(row[0]));
        }
        String[][] ordinalStems = {
                {"1", "перв"}, {"2", "втор"}, {"4", "четверт"}, {"5", "пят"}, {"6", "шест"},
                {"7", "седьм"}, {"8", "восьм"}, {"9", "девят"}, {"10", "десят"},
                {"11", "одиннадцат"}, {"12", "двенадцат"}, {"13", "тринадцат"},
                {"14", "четырнадцат"}, {"15", "пятнадцат"}, {"16", "шестнадцат"},
                {"17", "семнадцат"}, {"18", "восемнадцат"}, {"19", "девятнадцат"},
                {"20", "двадцат"}, {"30", "тридцат"}, {"40", "сороков"}, {"50", "пятидесят"},
                {"60", "шестидесят"}, {"70", "семидесят"}, {"80", "восьмидесят"},
                {"90", "девяност"}, {"100", "сот"},
        };
        String[] endings = {"ый", "ой", "ий", "ая", "ое", "ом", "ого", "ую"};
        for (String[] row : ordinalStems) {
            for (String e : endings) NUMBERS.put(row[1] + e, Integer.parseInt(row[0]));
        }
        for (String w : new String[]{"третий", "третья", "третье", "третьем", "третьего", "третью"}) {
            NUMBERS.put(w, 3);
        }
    }

    static String normalize(String text) {
        String t = text.toLowerCase(Locale.ROOT).replace('ё', 'е');
        t = t.replaceAll("[^a-zа-я0-9]+", " ").trim();
        return " " + t + " ";
    }

    private static boolean has(String t, String... parts) {
        for (String p : parts) if (t.contains(p)) return true;
        return false;
    }

    /** Номер канала из цифр или слов («двадцать пятый»), иначе null. */
    static Integer number(String normalized) {
        Matcher m = Pattern.compile("\\b(\\d{1,4})\\b").matcher(normalized);
        if (m.find()) return Integer.parseInt(m.group(1));
        Integer total = null;
        for (String tok : normalized.trim().split(" ")) {
            Integer v = NUMBERS.get(tok);
            if (v == null) {
                if (total != null) break;
                continue;
            }
            if (total == null) {
                total = v;
            } else if (total >= 20 && total % 10 == 0 && total < 100 && v < 10) {
                total += v;
            } else if (total == 100 && v < 100) {
                total += v;
            } else {
                break;
            }
        }
        return total;
    }

    /**
     * Возвращает команду: on, off, volup, voldown, chup, chdown, youtube, mute, unmute,
     * ch:N (канал по номеру), chname:текст (канал по названию) или null.
     */
    static String parse(String text) {
        if (text == null) return null;
        String t = normalize(text);
        if (t.trim().isEmpty()) return null;

        if (has(t, "без звука", "выключи звук", "отключи звук", "убери звук", "заглуши", " мьют"))
            return Commands.MUTE;
        if (has(t, "включи звук", "верни звук", "со звуком")) return Commands.UNMUTE;

        // HDMI до номеров каналов: «включи hdmi 2» — вход, а не второй канал
        if (has(t, "hdmi", "эйчдиэмай", "ашдиэмай", "аш ди эм ай", "эйч ди эм ай", "хдми")) {
            Integer h = number(t);
            return "input:HDMI_" + (h != null ? h : 1);
        }
        if (has(t, "пауз", "останови", "стоп ")) return Commands.PAUSE;
        if (has(t, "продолж", "воспроизв", "играй", "сними с паузы")) return Commands.PLAY;
        if (has(t, "ютуб", "youtube", "you tube", "ю туб")) {
            StringBuilder q = new StringBuilder();
            for (String tok : t.trim().split(" ")) {
                if (tok.isEmpty() || STOP_WORDS.contains(tok) || YT_WORDS.contains(tok)) continue;
                if (q.length() > 0) q.append(' ');
                q.append(tok);
            }
            if (q.length() > 0) return "yt:" + q;   // «включи музыку на ютубе» → поиск
        }

        boolean volume = has(t, "громк", "громче", "тише", "прибав", "убав");
        Integer n = number(t);
        if (n != null && !volume && !has(t, "минут", " час", "секунд")) return "ch:" + n;

        if (has(t, "ютуб", "youtube", "you tube", "ю туб")) return Commands.YOUTUBE;
        if (has(t, "громче", "прибав", "увелич")) return Commands.VOL_UP;
        if (has(t, "тише", "убав", "уменьш")) return Commands.VOL_DOWN;
        if (has(t, "предыдущ", "назад", "обратно")) return Commands.CH_DOWN;
        if (has(t, "следующ", "дальше", "вперед", "переключ", "другой канал")) return Commands.CH_UP;
        if (has(t, "выключ", "отключ", "выруби")) return Commands.OFF;

        StringBuilder name = new StringBuilder();
        for (String tok : t.trim().split(" ")) {
            if (tok.isEmpty() || STOP_WORDS.contains(tok) || tok.equals("вруби")) continue;
            if (name.length() > 0) name.append(' ');
            name.append(tok);
        }
        // «включи телевизор» — включить; «включи Хабар» — канал по названию
        if (name.length() > 0) return "chname:" + name;
        if (has(t, " включ", "вруби")) return Commands.ON;
        return null;
    }
}
