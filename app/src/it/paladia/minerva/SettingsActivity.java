package it.paladia.minerva;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import it.paladia.minerva.ui.Ui;
import it.paladia.minerva.ui.Ui.Type;

/** Settings, filled once: the Argo credentials, as in the DidUp app. */
public class SettingsActivity extends Activity {
    private Ui ui;
    private EditText school, username, password;

    private EditText field(LinearLayout parent, String label, String value, int type) {
        TextView l = ui.text(label, Type.DETAIL, ui.theme.palette.onSurfaceVariant);
        l.setPadding(0, ui.dp(Ui.S4), 0, 0);
        parent.addView(l);
        EditText e = new EditText(this);
        e.setSingleLine(true);  // before setInputType: setSingleLine() replaces the password mask
        e.setInputType(type);
        if ((type & InputType.TYPE_TEXT_VARIATION_PASSWORD) == InputType.TYPE_TEXT_VARIATION_PASSWORD) {
            e.setTransformationMethod(PasswordTransformationMethod.getInstance());
        }
        e.setText(value);
        e.setTextColor(ui.theme.palette.onSurface);
        e.setMinHeight(ui.dp(Ui.TARGET));
        parent.addView(e);
        return e;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new Ui(this);
        Settings s = Settings.load(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.theme.palette.surface);
        Ui.padBySystemBars(scroll);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(ui.dp(Ui.S5), ui.dp(Ui.S4), ui.dp(Ui.S5), ui.dp(Ui.S6));
        scroll.addView(form);

        TextView title = ui.text("Collega Minerva a DidUp", Type.SCREEN, ui.theme.palette.onSurface);
        title.setAccessibilityHeading(true);
        form.addView(title);
        TextView note = ui.text("Le stesse credenziali dell'app DidUp Famiglia. La password resta cifrata su questo telefono.\n"
                + "Minerva può firmare le prese visione e prenotare o annullare i colloqui, sempre dopo la tua conferma.",
                Type.BODY, ui.theme.palette.onSurfaceVariant);
        note.setPadding(0, ui.dp(Ui.S2), 0, 0);
        form.addView(note);

        int text = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        int secret = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
        school = field(form, "Codice scuola (es. SC12345)", s.school, text | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        username = field(form, "Utente", s.username, text);
        password = field(form, "Password", s.password, secret);

        TextView save = ui.filled("Salva", ui.theme.accent(0), Ui.TARGET, v -> {
            read().save(this);
            finish();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.dp(Ui.S6);
        form.addView(save, lp);
        setContentView(scroll);
        ui.systemBarIcons(this);
    }

    private Settings read() {
        Settings s = new Settings();
        s.school = school.getText().toString().trim();
        s.username = username.getText().toString().trim();
        s.password = password.getText().toString();
        return s;
    }
}
