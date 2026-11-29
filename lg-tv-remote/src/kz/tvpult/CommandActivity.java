package kz.tvpult;

import android.app.Activity;
import android.content.ComponentName;
import android.os.Bundle;

/**
 * Невидимая активность за ярлыками «Выключи телевизор», «Телевизор громче» и т.д.
 * «Окей Google, открой Выключи телевизор» запускает её, она шлёт команду и закрывается.
 */
public class CommandActivity extends Activity {

    static final String[][] ALIASES = {
            {"kz.tvpult.CmdOn", Commands.ON},
            {"kz.tvpult.CmdOff", Commands.OFF},
            {"kz.tvpult.CmdVolUp", Commands.VOL_UP},
            {"kz.tvpult.CmdVolDown", Commands.VOL_DOWN},
            {"kz.tvpult.CmdChUp", Commands.CH_UP},
            {"kz.tvpult.CmdChDown", Commands.CH_DOWN},
            {"kz.tvpult.CmdYoutube", Commands.YOUTUBE},
    };

    static String commandFor(ComponentName c) {
        if (c == null) return null;
        for (String[] a : ALIASES) if (a[0].equals(c.getClassName())) return a[1];
        return null;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String cmd = commandFor(getIntent().getComponent());
        if (cmd == null) {
            finish();
            return;
        }
        Runner.run(this, cmd, (ok, message) -> finish());
    }
}
