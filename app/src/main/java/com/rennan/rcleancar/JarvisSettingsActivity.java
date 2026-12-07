package com.rennan.rcleancar;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** Configurações do Jarvis: ligar/desligar, baixar a voz, testar e contatos favoritos. */
public class JarvisSettingsActivity extends Activity {
    private static final int REQ_MIC = 11;

    private float d;
    private TextView modelStatus;
    private Button downloadButton;
    private LinearLayout contactsBox;
    private Switch enabledSwitch;
    private Button overlayButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        d = getResources().getDisplayMetrics().density;

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(24);
        col.setPadding(pad, pad, pad, pad);

        col.addView(title(getString(R.string.jarvis_settings_title), 26));

        enabledSwitch = new Switch(this);
        enabledSwitch.setText(R.string.jarvis_enabled);
        enabledSwitch.setTextColor(getColor(R.color.text));
        enabledSwitch.setTextSize(18);
        enabledSwitch.setChecked(Jarvis.isEnabled(this));
        enabledSwitch.setPadding(0, dp(16), 0, dp(8));
        enabledSwitch.setOnCheckedChangeListener((b, on) -> {
            Jarvis.setEnabled(this, on);
            if (on) Jarvis.startIfReady(this);
            else Jarvis.stop(this);
        });
        col.addView(enabledSwitch);

        col.addView(title(getString(R.string.jarvis_voice_section), 18));
        modelStatus = body("");
        col.addView(modelStatus);
        downloadButton = button(getString(R.string.jarvis_download), v -> downloadModel());
        col.addView(downloadButton);

        col.addView(button(getString(R.string.jarvis_permissions_button), v -> requestPermissions(
                new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.CALL_PHONE}, REQ_MIC)));
        overlayButton = button(getString(R.string.jarvis_overlay_button), v -> openOverlaySettings());
        col.addView(overlayButton);

        col.addView(button(getString(R.string.jarvis_test), v -> {
            if (!VoskModel.isInstalled(this)) {
                Toast.makeText(this, R.string.jarvis_need_model, Toast.LENGTH_LONG).show();
                return;
            }
            startActivity(new Intent(this, JarvisActivity.class));
        }));

        col.addView(title(getString(R.string.jarvis_contacts_section), 18));
        col.addView(body(getString(R.string.jarvis_contacts_hint)));
        contactsBox = new LinearLayout(this);
        contactsBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(contactsBox);
        col.addView(button(getString(R.string.jarvis_add_contact), v -> editContact(-1)));

        col.addView(title(getString(R.string.jarvis_examples_section), 18));
        col.addView(body(getString(R.string.jarvis_examples)));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(getColor(R.color.bg));
        scroll.addView(col);
        setContentView(scroll);

        final Context app = getApplicationContext();
        new Thread(() -> {
            Jarvis.grantWithRoot(app);
            runOnUiThread(() -> {
                if (!Jarvis.hasMic(this)) {
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.CALL_PHONE}, REQ_MIC);
                }
                refresh();
            });
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        refresh();
        Jarvis.startIfReady(this);
    }

    private void refresh() {
        boolean installed = VoskModel.isInstalled(this);
        modelStatus.setText(installed ? R.string.jarvis_model_ok : R.string.jarvis_model_missing);
        downloadButton.setVisibility(installed ? View.GONE : View.VISIBLE);
        boolean overlay = Jarvis.canDrawOverApps(this);
        if (!overlay) modelStatus.append("\n" + getString(R.string.jarvis_overlay_missing));
        overlayButton.setVisibility(overlay ? View.GONE : View.VISIBLE);
        renderContacts();
    }

    private void downloadModel() {
        downloadButton.setEnabled(false);
        final Context app = getApplicationContext();
        new Thread(() -> {
            try {
                VoskModel.download(app, p -> runOnUiThread(() ->
                        downloadButton.setText(getString(R.string.jarvis_downloading, p))));
                runOnUiThread(() -> {
                    Toast.makeText(app, R.string.jarvis_model_ok, Toast.LENGTH_LONG).show();
                    downloadButton.setText(R.string.jarvis_download);
                    downloadButton.setEnabled(true);
                    refresh();
                    Jarvis.startIfReady(app);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    Toast.makeText(app, getString(R.string.jarvis_download_fail, String.valueOf(e.getMessage())),
                            Toast.LENGTH_LONG).show();
                    downloadButton.setText(R.string.jarvis_download);
                    downloadButton.setEnabled(true);
                });
            }
        }).start();
    }

    // ---------- contatos ----------

    private void renderContacts() {
        contactsBox.removeAllViews();
        List<Jarvis.Contact> list = Jarvis.contacts(this);
        if (list.isEmpty()) {
            contactsBox.addView(body(getString(R.string.jarvis_no_contacts)));
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            final int idx = i;
            Jarvis.Contact ct = list.get(i);
            TextView row = body("• " + ct.name + "  —  " + ct.number);
            row.setTextSize(18);
            row.setPadding(0, dp(8), 0, dp(8));
            row.setOnClickListener(v -> editContact(idx));
            row.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this)
                        .setMessage(getString(R.string.jarvis_remove_contact, ct.name))
                        .setPositiveButton(R.string.jarvis_remove, (dd, w) -> {
                            List<Jarvis.Contact> l = Jarvis.contacts(this);
                            if (idx < l.size()) l.remove(idx);
                            Jarvis.saveContacts(this, l);
                            renderContacts();
                        })
                        .setNegativeButton(R.string.close, null)
                        .show();
                return true;
            });
            contactsBox.addView(row);
        }
    }

    private void editContact(final int index) {
        final List<Jarvis.Contact> list = Jarvis.contacts(this);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        final EditText name = new EditText(this);
        name.setHint(R.string.jarvis_contact_name);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        final EditText number = new EditText(this);
        number.setHint(R.string.jarvis_contact_number);
        number.setInputType(InputType.TYPE_CLASS_PHONE);
        if (index >= 0 && index < list.size()) {
            name.setText(list.get(index).name);
            number.setText(list.get(index).number);
        }
        form.addView(name);
        form.addView(number);
        new AlertDialog.Builder(this)
                .setTitle(index >= 0 ? R.string.jarvis_edit_contact : R.string.jarvis_add_contact)
                .setView(form)
                .setPositiveButton(R.string.jarvis_save, (dd, w) -> {
                    String n = name.getText().toString().trim();
                    String num = number.getText().toString().trim();
                    if (n.isEmpty() || num.replaceAll("[^0-9]", "").length() < 8) {
                        Toast.makeText(this, R.string.jarvis_contact_invalid, Toast.LENGTH_LONG).show();
                        return;
                    }
                    Jarvis.Contact ct = new Jarvis.Contact(n, num);
                    if (index >= 0 && index < list.size()) list.set(index, ct);
                    else list.add(ct);
                    Jarvis.saveContacts(this, list);
                    renderContacts();
                })
                .setNegativeButton(R.string.close, null)
                .show();
    }

    // ---------- helpers de layout ----------

    private TextView title(String s, float sp) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(getColor(R.color.text));
        t.setPadding(0, dp(22), 0, dp(6));
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        return t;
    }

    private TextView body(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(15);
        t.setTextColor(getColor(R.color.text_secondary));
        return t;
    }

    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        lp.gravity = Gravity.START;
        b.setLayoutParams(lp);
        return b;
    }

    private int dp(int v) {
        return Math.round(v * d);
    }

    private void openOverlaySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
        } catch (Exception ignored) { }
    }
}
