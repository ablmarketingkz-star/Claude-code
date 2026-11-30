package kz.tvpult;

import java.util.Arrays;
import java.util.List;

/**
 * Проверка протокола и разбора голоса на компьютере против mock_tv.py.
 * Запуск: см. test/run_tests.sh
 */
public class DesktopTest {
    private static int failures = 0;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "  OK   " : "  FAIL ") + what);
        if (!ok) failures++;
    }

    private static void eq(Object actual, Object expected, String what) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        check(ok, what + " -> " + actual + (ok ? "" : " (ожидалось " + expected + ")"));
    }

    public static void main(String[] args) throws Exception {
        String mode = args.length > 0 ? args[0] : "full";

        System.out.println("== Протокол (" + mode + ") ==");
        final boolean[] prompted = {false};
        LgTv tv = new LgTv("127.0.0.1", null);
        tv.connect(() -> prompted[0] = true);
        check(prompted[0], "без ключа телевизор просит подтвердить подключение");
        eq(tv.clientKey(), "KEY123", "получен ключ");
        List<String> macs = tv.macAddresses();
        eq(macs, Arrays.asList("aa:bb:cc:dd:ee:ff", "11:22:33:44:55:66"), "MAC-адреса");
        tv.close();

        if (mode.equals("fallback")) {
            System.out.println(failures == 0 ? "ВСЕ ПРОВЕРКИ ПРОЙДЕНЫ" : "ОШИБОК: " + failures);
            System.exit(failures == 0 ? 0 : 1);
        }

        prompted[0] = false;
        tv = new LgTv("127.0.0.1", "KEY123");
        tv.connect(() -> prompted[0] = true);
        check(!prompted[0], "с ключом подключается без запроса");
        eq(Commands.execute(tv, Commands.OFF, 3), "Телевизор выключается", "выключить");
        eq(Commands.execute(tv, Commands.VOL_UP, 3), "Громче", "громче");
        eq(Commands.execute(tv, Commands.VOL_DOWN, 2), "Тише", "тише");
        eq(Commands.execute(tv, Commands.CH_UP, 3), "Следующий канал", "следующий канал");
        eq(Commands.execute(tv, Commands.CH_DOWN, 3), "Предыдущий канал", "предыдущий канал");
        eq(Commands.execute(tv, Commands.YOUTUBE, 3), "Открываю YouTube", "YouTube");
        eq(Commands.execute(tv, Commands.MUTE, 3), "Звук выключен", "без звука");
        eq(Commands.execute(tv, "ch:5", 3), "Канал 5 — Пятый канал", "канал 5 (из большого списка)");
        eq(Commands.execute(tv, "ch:05", 3), "Канал 5 — Пятый канал", "канал 05");
        eq(Commands.execute(tv, "ch:9999", 3), "Канал 9999", "канал вне списка — набор цифрами");
        eq(Commands.execute(tv, "chname:хабар", 3), "Канал 7 — Хабар", "канал по названию");
        eq(Commands.execute(tv, "input:HDMI_2", 3), "Вход HDMI 2", "вход HDMI 2");
        eq(Commands.execute(tv, Commands.PAUSE, 3), "Пауза", "пауза");
        eq(Commands.execute(tv, Commands.PLAY, 3), "Продолжаю", "продолжить");
        eq(Commands.execute(tv, Commands.YT_MUSIC, 3), "YouTube: музыка", "музыка на YouTube");
        eq(Commands.inputCatalog(tv).length(), 2, "список входов");
        try {
            Commands.execute(tv, "chname:несуществующий", 3);
            check(false, "неизвестный канал должен дать ошибку");
        } catch (TvException e) {
            check(e.getMessage().contains("Не нашёл"), "неизвестный канал: " + e.getMessage());
        }
        tv.close();

        System.out.println("== Голос ==");
        String[][] cases = {
                {"выключи телевизор", "off"}, {"Включи телевизор", "on"}, {"сделай погромче", "volup"},
                {"громче", "volup"}, {"потише", "voldown"}, {"тише", "voldown"},
                {"пятый канал", "ch:5"}, {"канал 12", "ch:12"}, {"включи первый канал", "ch:1"},
                {"переключи на двадцать пятый", "ch:25"}, {"Канал сто три", "ch:103"},
                {"следующий канал", "chup"}, {"переключи канал", "chup"}, {"предыдущий", "chdown"},
                {"открой YouTube", "youtube"}, {"открой ютуб", "youtube"}, {"без звука", "mute"},
                {"выключи звук", "mute"}, {"включи звук", "unmute"}, {"включи Хабар", "chname:хабар"},
                {"канал Казахстан", "chname:казахстан"}, {"3", "ch:3"}, {"", null},
                {"включи телевизор пожалуйста", "on"}, {"вруби телек", "on"}, {"включи", "on"},
                {"выключи через 10 минут", "off"},
                {"включи hdmi 2", "input:HDMI_2"}, {"переключи на HDMI 3", "input:HDMI_3"},
                {"поставь на паузу", "media:pause"}, {"пауза", "media:pause"}, {"продолжи", "media:play"},
                {"включи музыку на ютубе", "yt:музыку"}, {"найди котиков в ютубе", "yt:котиков"},
        };
        for (String[] c : cases) eq(VoiceParser.parse(c[0]), c[1], "«" + c[0] + "»");

        System.out.println("== Wake-on-LAN ==");
        byte[] p = Wol.magicPacket("AA-BB-CC-DD-EE-FF");
        eq(p.length, 102, "длина пакета");
        eq(p[0] & 0xff, 0xff, "заголовок");
        eq(p[101] & 0xff, 0xff, "последний байт MAC");
        eq(Wol.normalize("aabb.ccdd.eeff"), "aa:bb:cc:dd:ee:ff", "нормализация MAC");
        eq(Wol.normalize("не мак"), null, "мусор вместо MAC");

        System.out.println(failures == 0 ? "ВСЕ ПРОВЕРКИ ПРОЙДЕНЫ" : "ОШИБОК: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }
}
