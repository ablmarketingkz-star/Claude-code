package kz.tvpult;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.List;

/**
 * Фоновая служба: держит связь с облаком, чтобы Google Home (Gemini) мог управлять
 * телевизором через телефон. Показывает постоянное уведомление — так требует Android.
 */
public class CloudService extends Service {
    private static final String CHANNEL = "cloud";
    private static final int NOTIFICATION_ID = 1;
    private static final long CATALOG_EVERY_MS = 12L * 3600 * 1000;

    private CloudLink link;
    private BroadcastReceiver screenReceiver;
    private ConnectivityManager.NetworkCallback networkCallback;
    private Prefs prefs;

    static void start(Context c) {
        Intent i = new Intent(c, CloudService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    static void stop(Context c) {
        c.stopService(new Intent(c, CloudService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = new Prefs(this);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Связь с облаком",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
        Notification n = notification("Запуск…");
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } else {
            startForeground(NOTIFICATION_ID, n);
        }

        String url = CloudLink.wsUrl(prefs.cloudCode());
        if (url == null) {
            prefs.saveCloudStatus("Неверный код облака");
            stopSelf();
            return;
        }
        link = new CloudLink(url, prefs.volumeStep(), new AndroidHandler());
        Thread t = new Thread(link::run, "cloud-link");
        t.setDaemon(true);
        t.start();

        screenReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (link != null) link.wakeUp();
            }
        };
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(screenReceiver, f);

        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        if (cm != null) {
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    if (link != null) link.wakeUp();
                }
            };
            try {
                cm.registerDefaultNetworkCallback(networkCallback);
            } catch (RuntimeException e) {
                networkCallback = null;
            }
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (link != null) link.stop();
        if (screenReceiver != null) unregisterReceiver(screenReceiver);
        if (networkCallback != null) {
            try {
                getSystemService(ConnectivityManager.class).unregisterNetworkCallback(networkCallback);
            } catch (RuntimeException ignored) { }
        }
        prefs.saveCloudStatus("Связь с облаком выключена");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @SuppressWarnings("deprecation")
    private Notification notification(String text) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        return b.setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Мой пульт · Google Home")
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(pi)
                .build();
    }

    private final class AndroidHandler implements CloudLink.Handler {
        @Override
        public JSONObject execute(List<String> commands) {
            PowerManager pm = getSystemService(PowerManager.class);
            PowerManager.WakeLock wl = pm != null
                    ? pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tvpult:exec") : null;
            if (wl != null) wl.acquire(20000);
            try {
                String last = null;
                for (String cmd : commands) last = Runner.runBlocking(getApplicationContext(), cmd, null);
                return CloudLink.result(true, null, last);
            } catch (TvException e) {
                return CloudLink.result(false, "tv", e.getMessage());
            } catch (IOException e) {
                return CloudLink.result(false, "unreachable", Runner.NOT_REACHABLE);
            } catch (RuntimeException e) {
                return CloudLink.result(false, "other", String.valueOf(e.getMessage()));
            } finally {
                if (wl != null && wl.isHeld()) wl.release();
            }
        }

        @Override
        public void onConnected(CloudLink l) {
            if (!prefs.isPaired()) return;
            if (System.currentTimeMillis() - prefs.catalogSyncedAt() < CATALOG_EVERY_MS) return;
            LgTv tv = new LgTv(prefs.host(), prefs.key());
            try {
                tv.connect(null);
                JSONArray channels = Commands.channelCatalog(tv);
                JSONArray apps = Commands.launchPoints(tv);
                JSONArray inputs = Commands.inputCatalog(tv);
                l.send(new JSONObject().put("type", "channels").put("list", channels));
                l.send(new JSONObject().put("type", "apps").put("list", apps));
                l.send(new JSONObject().put("type", "inputs").put("list", inputs));
                prefs.saveCatalogSyncedAt(System.currentTimeMillis());
            } catch (IOException | TvException | JSONException e) {
                // телевизор выключен — пришлём каналы при следующем подключении
            } finally {
                tv.close();
            }
        }

        @Override
        public void onStatus(String status, boolean connected) {
            prefs.saveCloudStatus(status);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.notify(NOTIFICATION_ID, notification(status));
        }
    }
}
