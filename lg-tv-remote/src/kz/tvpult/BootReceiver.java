package kz.tvpult;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Запускает связь с облаком после перезагрузки телефона и после обновления приложения. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Prefs p = new Prefs(context);
        if (!p.cloudEnabled() || CloudLink.wsUrl(p.cloudCode()) == null) return;
        try {
            CloudService.start(context);
        } catch (RuntimeException ignored) {
            // система не разрешила запуск в фоне — запустится при открытии приложения
        }
    }
}
