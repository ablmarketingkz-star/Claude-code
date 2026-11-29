package kz.tvpult;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.wifi.WifiManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.widget.CompoundButton;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Главное окно: настройка, кнопки пульта и голосовые команды. */
public class MainActivity extends Activity {
    private static final int REQ_VOICE = 1;

    private Prefs prefs;
    private TextView status;
    private EditText ipField;
    private EditText macField;
    private EditText channelField;
    private EditText stepField;
    private EditText cloudField;
    private TextView cloudStatus;
    private boolean closeAfterVoice;
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        setContentView(buildUi());
        refreshStatus();
        boolean fromLauncher = Intent.ACTION_MAIN.equals(getIntent().getAction());
        if (savedInstanceState == null && fromLauncher && prefs.isPaired() && prefs.autoListen()) {
            closeAfterVoice = true;
            main.postDelayed(this::listen, 800);  // даём Gemini освободить микрофон
        }
    }

    // ---------- интерфейс ----------

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private TextView header(LinearLayout root, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(18), 0, dp(6));
        root.addView(t);
        return t;
    }

    private TextView note(LinearLayout root, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setPadding(0, dp(2), 0, dp(6));
        root.addView(t);
        return t;
    }

    private EditText field(LinearLayout root, String hint, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(inputType);
        e.setSingleLine(true);
        root.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return e;
    }

    private Button button(ViewGroup row, String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        row.addView(b, lp);
        return b;
    }

    private LinearLayout row(LinearLayout root) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(r, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return r;
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), dp(32));
        scroll.addView(root);

        status = note(root, "");
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);

        Button voice = new Button(this);
        voice.setText("🎤  Сказать команду");
        voice.setAllCaps(false);
        voice.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        voice.setOnClickListener(v -> { closeAfterVoice = false; listen(); });
        root.addView(voice, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(72)));

        header(root, "Пульт");
        LinearLayout r1 = row(root);
        button(r1, "Включить", v -> run(Commands.ON));
        button(r1, "Выключить", v -> run(Commands.OFF));
        LinearLayout r2 = row(root);
        button(r2, "Громче", v -> run(Commands.VOL_UP));
        button(r2, "Тише", v -> run(Commands.VOL_DOWN));
        button(r2, "Без звука", v -> run(Commands.MUTE));
        LinearLayout r3 = row(root);
        button(r3, "◀ Канал", v -> run(Commands.CH_DOWN));
        button(r3, "Канал ▶", v -> run(Commands.CH_UP));
        button(r3, "YouTube", v -> run(Commands.YOUTUBE));
        LinearLayout r4 = row(root);
        channelField = new EditText(this);
        channelField.setHint("Номер канала");
        channelField.setInputType(InputType.TYPE_CLASS_NUMBER);
        r4.addView(channelField, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        button(r4, "Переключить", v -> {
            String n = channelField.getText().toString().trim();
            if (!n.isEmpty()) run("ch:" + n);
        });

        header(root, "Голосом через Google");
        note(root, "Скажите телефону «Окей Google, открой приложение …»:\n"
                + "• «… Мой пульт» (или «… Джарвис») — после сигнала любая команда: «выключи», "
                + "«включи», «громче», «пятый канал», «канал Хабар», «ютуб», «без звука»\n"
                + "• «… Пульт стоп» — выключить\n"
                + "• «… Пульт старт» — включить\n"
                + "• «… Пульт плюс» / «… Пульт минус» — громкость\n"
                + "• «… Пульт вперёд» / «… Пульт назад» — канал\n"
                + "• «… Пульт видео» — YouTube\n\n"
                + "Не говорите Google слова «телевизор», «включи», «выключи» — Gemini принимает их "
                + "за команду умного дома и просит подключить Google Home. Их говорите уже пульту, "
                + "после сигнала.");
        final CheckBox auto = new CheckBox(this);
        auto.setText("Сразу слушать команду при открытии пульта");
        auto.setChecked(prefs.autoListen());
        auto.setOnCheckedChangeListener((b, on) -> prefs.saveAutoListen(on));
        root.addView(auto);
        final CheckBox icons = new CheckBox(this);
        icons.setText("Показывать ярлыки команд в списке приложений (нужны для «Окей Google, открой …»)");
        icons.setChecked(aliasesEnabled());
        icons.setOnCheckedChangeListener((b, on) -> setAliasesEnabled(on));
        root.addView(icons);

        header(root, "Gemini: «Окей Google, включи телевизор»");
        note(root, "Чтобы говорить Gemini просто «включи телевизор», «сделай тише на телевизоре», "
                + "«переключи на пятый канал», телефон держит связь с облаком, а телевизор "
                + "добавляется в Google Home. Код облака пришлёт Claude.");
        cloudField = field(root, "Код облака: https://…workers.dev#ключ", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI);
        cloudField.setText(prefs.cloudCode());
        final CheckBox cloud = new CheckBox(this);
        cloud.setText("Держать связь с облаком (нужно для Gemini)");
        cloud.setChecked(prefs.cloudEnabled());
        cloud.setOnCheckedChangeListener((b, on) -> setCloud(on, b));
        root.addView(cloud);
        cloudStatus = note(root, "");
        LinearLayout rc = row(root);
        button(rc, "Разрешить работу в фоне", v -> askBackground());
        note(root, "На Xiaomi ещё: Настройки → Приложения → Мой пульт → Автозапуск — включить, "
                + "Контроль активности (Батарея) — «Нет ограничений».");

        header(root, "Настройка");
        note(root, "Телефон и телевизор должны быть в одной Wi‑Fi сети. На телевизоре включите "
                + "«LG Connect Apps» (Сеть) и «Включение через Wi‑Fi» / «Mobile TV On» (Общие) — "
                + "без него телевизор нельзя будет включить с телефона.");
        ipField = field(root, "IP телевизора, например 192.168.1.50", InputType.TYPE_CLASS_TEXT);
        ipField.setText(prefs.host());
        LinearLayout r5 = row(root);
        button(r5, "Найти телевизор", v -> discover());
        button(r5, "Подключить", v -> pair());
        macField = field(root, "MAC телевизора (заполнится сам)", InputType.TYPE_CLASS_TEXT);
        macField.setText(android.text.TextUtils.join(", ", prefs.macs()));
        stepField = field(root, "Шаг громкости (1–10)", InputType.TYPE_CLASS_NUMBER);
        stepField.setText(String.valueOf(prefs.volumeStep()));
        LinearLayout r6 = row(root);
        button(r6, "Сохранить", v -> {
            saveFields();
            Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show();
        });
        return scroll;
    }

    private final Runnable cloudTicker = new Runnable() {
        @Override
        public void run() {
            if (cloudStatus != null) {
                String st = prefs.cloudStatus();
                cloudStatus.setText(prefs.cloudEnabled() ? "Облако: " + (st.isEmpty() ? "…" : st) : "Облако выключено");
            }
            main.postDelayed(this, 2000);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        main.post(cloudTicker);
        if (prefs.cloudEnabled() && CloudLink.wsUrl(prefs.cloudCode()) != null) {
            try {
                CloudService.start(this);
            } catch (RuntimeException ignored) { }
        }
    }

    @Override
    protected void onPause() {
        main.removeCallbacks(cloudTicker);
        super.onPause();
    }

    private void setCloud(boolean on, CompoundButton box) {
        if (on) {
            String code = cloudField.getText().toString().trim();
            if (CloudLink.wsUrl(code) == null) {
                Toast.makeText(this, "Вставьте код облака вида https://…workers.dev#ключ", Toast.LENGTH_LONG).show();
                box.setChecked(false);
                return;
            }
            if (!code.equals(prefs.cloudCode())) {
                CloudService.stop(this);
                prefs.saveCloudCode(code);
            }
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 2);
            }
            prefs.saveCloudEnabled(true);
            CloudService.start(this);
        } else {
            prefs.saveCloudEnabled(false);
            CloudService.stop(this);
        }
    }

    private void askBackground() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
                Toast.makeText(this, "Уже разрешено", Toast.LENGTH_SHORT).show();
                return;
            }
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException e) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    private void refreshStatus() {
        if (prefs.isPaired()) {
            status.setText("Телевизор: " + prefs.host() + (prefs.macs().isEmpty()
                    ? "\nMAC неизвестен — включение с телефона не сработает" : ""));
        } else {
            status.setText("Телевизор не подключён. Заполните «Настройку» внизу.");
        }
    }

    private void saveFields() {
        String ip = ipField.getText().toString().trim();
        if (!ip.equals(prefs.host())) {
            prefs.saveHost(ip);
            prefs.saveKey("");
        }
        prefs.saveMacsText(macField.getText().toString());
        try {
            prefs.saveVolumeStep(Integer.parseInt(stepField.getText().toString().trim()));
        } catch (NumberFormatException ignored) { }
        refreshStatus();
    }

    // ---------- действия ----------

    private void run(String cmd) {
        saveFields();
        Runner.run(this, cmd, null);
    }

    private void discover() {
        Toast.makeText(this, "Ищу телевизор в сети…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiManager.MulticastLock lock = wm != null ? wm.createMulticastLock("tvpult") : null;
            List<String> found = new ArrayList<>();
            String error = null;
            try {
                if (lock != null) lock.acquire();
                found = Discovery.scan(4000);
            } catch (IOException | RuntimeException e) {
                error = e.getMessage();
            } finally {
                if (lock != null && lock.isHeld()) lock.release();
            }
            final List<String> f = found;
            final String err = error;
            main.post(() -> {
                if (!f.isEmpty()) {
                    ipField.setText(f.get(0));
                    Toast.makeText(this, "Найден: " + android.text.TextUtils.join(", ", f)
                            + ". Нажмите «Подключить».", Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, "Не нашёл" + (err != null ? " (" + err + ")" : "")
                            + ". Введите IP вручную: Настройки ТВ → Сеть → состояние.", Toast.LENGTH_LONG).show();
                }
            });
        }, "tv-discovery").start();
    }

    private void pair() {
        final String ip = ipField.getText().toString().trim();
        if (ip.isEmpty()) {
            Toast.makeText(this, "Введите IP телевизора или нажмите «Найти телевизор»", Toast.LENGTH_LONG).show();
            return;
        }
        prefs.saveHost(ip);
        prefs.saveKey("");
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Подключение")
                .setMessage("Соединяюсь с " + ip + "…")
                .setCancelable(false)
                .show();
        new Thread(() -> {
            String result;
            boolean ok = false;
            LgTv tv = new LgTv(ip, null);
            try {
                tv.connect(() -> main.post(() -> dialog.setMessage(
                        "На экране телевизора появился запрос — нажмите «Принять» пультом.")));
                prefs.saveKey(tv.clientKey());
                List<String> macs = tv.macAddresses();
                if (!macs.isEmpty()) prefs.saveMacs(macs);
                try {
                    tv.request("system.notifications/createToast",
                            Commands.obj("message", "Пульт на телефоне подключён"));
                } catch (TvException | IOException ignored) { }
                result = "Готово! Телевизор подключён." + (macs.isEmpty()
                        ? "\n\nMAC-адрес не получен — впишите его вручную, чтобы работало включение."
                        : "");
                ok = true;
            } catch (TvException e) {
                result = e.getMessage();
            } catch (IOException e) {
                result = "Не удалось подключиться к " + ip + ". Проверьте IP, что телевизор включён "
                        + "и в нём включено «LG Connect Apps».";
            } finally {
                tv.close();
            }
            final String r = result;
            main.post(() -> {
                dialog.dismiss();
                macField.setText(android.text.TextUtils.join(", ", prefs.macs()));
                refreshStatus();
                new AlertDialog.Builder(this).setMessage(r).setPositiveButton("OK", null).show();
            });
        }, "tv-pair").start();
    }

    // ---------- голос ----------

    private void listen() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU");
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Что сделать с телевизором?");
        try {
            startActivityForResult(i, REQ_VOICE);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "На телефоне нет распознавания речи Google", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_VOICE) return;
        if (resultCode != RESULT_OK || data == null) {
            closeAfterVoice = false;
            return;
        }
        ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (results == null || results.isEmpty()) return;
        String cmd = null;
        for (String r : results) {          // сначала ищем явную команду среди вариантов
            String c = VoiceParser.parse(r);
            if (c != null && !c.startsWith("chname:")) { cmd = c; break; }
        }
        if (cmd == null) cmd = VoiceParser.parse(results.get(0));
        if (cmd == null) {
            Toast.makeText(this, "Не понял: «" + results.get(0) + "»", Toast.LENGTH_LONG).show();
            closeAfterVoice = false;
            return;
        }
        final boolean close = closeAfterVoice;
        closeAfterVoice = false;
        Runner.run(this, cmd, (ok, message) -> {
            if (ok && close) finish();
        });
    }

    // ---------- ярлыки команд ----------

    private boolean aliasesEnabled() {
        PackageManager pm = getPackageManager();
        int s = pm.getComponentEnabledSetting(new ComponentName(this, CommandActivity.ALIASES[0][0]));
        return s != PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
    }

    private void setAliasesEnabled(boolean on) {
        PackageManager pm = getPackageManager();
        for (String[] a : CommandActivity.ALIASES) {
            pm.setComponentEnabledSetting(new ComponentName(this, a[0]),
                    on ? PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                            : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
        }
    }
}
