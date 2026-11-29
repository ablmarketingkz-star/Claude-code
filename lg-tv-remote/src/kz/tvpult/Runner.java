package kz.tvpult;

import android.content.Context;
import android.net.DhcpInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.io.IOException;
import java.util.List;

/** Запуск команды в фоне с всплывающим сообщением о результате. */
final class Runner {
    private Runner() { }

    interface Done {
        void done(boolean ok, String message);
    }

    static final String NOT_REACHABLE =
            "Телевизор не отвечает. Он включён? Телефон подключён к домашнему Wi‑Fi?";

    static void run(Context context, final String cmd, final Done done) {
        final Context app = context.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String msg;
            boolean ok = false;
            try {
                msg = runBlocking(app, cmd, () -> main.post(() -> Toast.makeText(app,
                        "Примите запрос на подключение на экране телевизора", Toast.LENGTH_LONG).show()));
                ok = true;
            } catch (TvException e) {
                msg = e.getMessage();
            } catch (IOException e) {
                msg = NOT_REACHABLE;
            } catch (RuntimeException e) {
                msg = "Ошибка: " + e.getMessage();
            }
            final String m = msg;
            final boolean o = ok;
            main.post(() -> {
                Toast.makeText(app, m, o ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG).show();
                if (done != null) done.done(o, m);
            });
        }, "tv-command").start();
    }

    static String runBlocking(Context app, String cmd, LgTv.PairingListener listener)
            throws IOException, TvException {
        Prefs p = new Prefs(app);
        if (!p.isPaired()) {
            throw new TvException("Сначала откройте «Пульт телевизора» и подключите телевизор");
        }
        if (Commands.ON.equals(cmd)) {
            List<String> macs = p.macs();
            if (macs.isEmpty()) {
                throw new TvException("MAC-адрес телевизора неизвестен. Откройте «Пульт телевизора» "
                        + "и подключите телевизор заново, пока он включён, или впишите MAC вручную.");
            }
            Wol.send(macs, p.host(), phoneBroadcast(app));
            return "Включаю телевизор";
        }
        LgTv tv = new LgTv(p.host(), p.key());
        try {
            tv.connect(listener);
            if (!tv.clientKey().equals(p.key())) p.saveKey(tv.clientKey());
            return Commands.execute(tv, cmd, p.volumeStep());
        } finally {
            tv.close();
        }
    }

    /** Широковещательный адрес Wi‑Fi сети телефона. */
    @SuppressWarnings("deprecation")
    static String phoneBroadcast(Context app) {
        try {
            WifiManager wm = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
            if (wm == null) return null;
            DhcpInfo d = wm.getDhcpInfo();
            if (d == null || d.ipAddress == 0 || d.netmask == 0) return null;
            int b = (d.ipAddress & d.netmask) | ~d.netmask;
            return (b & 0xff) + "." + ((b >> 8) & 0xff) + "." + ((b >> 16) & 0xff) + "." + ((b >> 24) & 0xff);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
