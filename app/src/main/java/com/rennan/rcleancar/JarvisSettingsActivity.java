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
    private Button importButton;
    private TextView aiKeyView, aiStatus;
    private Button voiceInstallButton;
    private android.speech.tts.TextToSpeech ttsCheck;
    private Boolean brVoiceOk;
    private static final int REQ_PICK = 12;
    private static final int REQ_STORAGE = 13;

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

        Switch ecoSwitch = new Switch(this);
        ecoSwitch.setText(R.string.jarvis_eco);
        ecoSwitch.setTextColor(getColor(R.color.text));
        ecoSwitch.setTextSize(17);
        ecoSwitch.setChecked(Jarvis.isEco(this));
        ecoSwitch.setPadding(0, dp(8), 0, dp(4));
        ecoSwitch.setOnCheckedChangeListener((b, on) -> Jarvis.setEco(this, on));
        col.addView(ecoSwitch);
        col.addView(body(getString(R.string.jarvis_eco_hint)));

        col.addView(title(getString(R.string.jarvis_voice_section), 18));
        modelStatus = body("");
        col.addView(modelStatus);
        importButton = button(getString(R.string.jarvis_import), v -> importModel());
        col.addView(importButton);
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

        // ---------- Inteligência (Gemini) ----------
        col.addView(title(getString(R.string.ai_section), 18));
        col.addView(body(getString(R.string.ai_hint)));
        Switch aiSwitch = new Switch(this);
        aiSwitch.setText(R.string.ai_switch);
        aiSwitch.setTextColor(getColor(R.color.text));
        aiSwitch.setTextSize(17);
        aiSwitch.setPadding(0, dp(10), 0, dp(4));
        aiSwitch.setChecked(GeminiClient.isSwitchOn(this));
        aiSwitch.setOnCheckedChangeListener((b, on) -> GeminiClient.setSwitch(this, on));
        col.addView(aiSwitch);
        aiKeyView = body("");
        aiKeyView.setTextSize(16);
        aiKeyView.setTypeface(android.graphics.Typeface.MONOSPACE);
        aiKeyView.setPadding(0, dp(8), 0, 0);
        col.addView(aiKeyView);
        col.addView(button(getString(R.string.ai_paste), v -> pasteKey()));
        col.addView(button(getString(R.string.ai_type), v -> typeKey()));
        col.addView(button(getString(R.string.ai_test), v -> testAi()));
        col.addView(button(getString(R.string.ai_remove), v -> {
            GeminiClient.setKey(this, "");
            GeminiClient.forget();
            refresh();
        }));
        aiStatus = body("");
        aiStatus.setPadding(0, dp(12), 0, 0);
        aiStatus.setLineSpacing(0, 1.3f);
        col.addView(aiStatus);
        voiceInstallButton = button(getString(R.string.voice_install), v -> {
            try {
                startActivity(new Intent(android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        });
        voiceInstallButton.setVisibility(View.GONE);
        col.addView(voiceInstallButton);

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

        ttsCheck = new android.speech.tts.TextToSpeech(this, st -> {
            brVoiceOk = st == android.speech.tts.TextToSpeech.SUCCESS && BrazilVoice.apply(ttsCheck);
            runOnUiThread(this::refresh);
        });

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
        if (requestCode == REQ_STORAGE && results.length > 0
                && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            importModel();
        }
    }

    /** Procura o vosk-model*.zip no pendrive; se não achar, abre o seletor de arquivos. */
    private void importModel() {
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_STORAGE);
            return;
        }
        Jarvis.stop(this); // libera o modelo antigo antes de trocar
        importButton.setEnabled(false);
        importButton.setText(R.string.jarvis_import_searching);
        final Context app = getApplicationContext();
        new Thread(() -> {
            java.io.File f = VoskModel.findOnStorage();
            if (f == null) {
                runOnUiThread(() -> {
                    importButton.setEnabled(true);
                    refresh();
                    Toast.makeText(app, R.string.jarvis_import_pick, Toast.LENGTH_LONG).show();
                    Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("*/*");
                    try {
                        startActivityForResult(pick, REQ_PICK);
                    } catch (Exception e) {
                        Toast.makeText(app, R.string.jarvis_import_not_found, Toast.LENGTH_LONG).show();
                    }
                });
                return;
            }
            try {
                runOnUiThread(() -> importButton.setText(R.string.jarvis_import_installing));
                VoskModel.importFrom(app, f);
                onImported(null);
            } catch (Exception e) {
                onImported(e);
            }
        }).start();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        final Context app = getApplicationContext();
        Jarvis.stop(this);
        importButton.setEnabled(false);
        importButton.setText(R.string.jarvis_import_installing);
        new Thread(() -> {
            try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new java.io.IOException("não consegui abrir o arquivo");
                VoskModel.importFrom(app, in);
                onImported(null);
            } catch (Exception e) {
                onImported(e);
            }
        }).start();
    }

    private void onImported(final Exception error) {
        final Context app = getApplicationContext();
        runOnUiThread(() -> {
            importButton.setEnabled(true);
            refresh();
            if (error == null) {
                Toast.makeText(app, R.string.jarvis_model_ok, Toast.LENGTH_LONG).show();
                Jarvis.stop(app);
                Jarvis.startIfReady(app);
            } else {
                Toast.makeText(app, getString(R.string.jarvis_import_fail, String.valueOf(error.getMessage())),
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    private void refresh() {
        boolean installed = VoskModel.isInstalled(this);
        modelStatus.setText(installed ? R.string.jarvis_model_ok : R.string.jarvis_model_missing);
        downloadButton.setVisibility(installed ? View.GONE : View.VISIBLE);
        importButton.setText(installed ? R.string.jarvis_import_again : R.string.jarvis_import);
        boolean overlay = Jarvis.canDrawOverApps(this);
        if (!overlay) modelStatus.append("\n" + getString(R.string.jarvis_overlay_missing));
        overlayButton.setVisibility(overlay ? View.GONE : View.VISIBLE);
        renderContacts();
        refreshAi();
    }

    @Override
    protected void onDestroy() {
        if (ttsCheck != null) ttsCheck.shutdown();
        super.onDestroy();
    }

    private void refreshAi() {
        if (aiKeyView == null) return;
        String k = GeminiClient.key(this);
        aiKeyView.setText(k.isEmpty() ? getString(R.string.ai_no_key) : getString(R.string.ai_key_label, GeminiClient.masked(k)));
        String voice = brVoiceOk == null ? getString(R.string.voice_checking)
                : brVoiceOk ? getString(R.string.voice_br_ok) : getString(R.string.voice_br_missing);
        String rec = android.speech.SpeechRecognizer.isRecognitionAvailable(this)
                ? getString(R.string.rec_google) : getString(R.string.rec_vosk);
        aiStatus.setText(getString(R.string.ai_status, voice, rec, GeminiClient.usedToday(this)));
        voiceInstallButton.setVisibility(Boolean.FALSE.equals(brVoiceOk) ? View.VISIBLE : View.GONE);
    }

    private void pasteKey() {
        android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
        CharSequence t = null;
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
            t = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
        }
        saveKey(t == null ? "" : t.toString());
    }

    private void typeKey() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        input.setHint("AIza…");
        input.setSingleLine(true);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(input, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle(R.string.ai_type)
                .setView(box)
                .setPositiveButton(R.string.jarvis_save, (d, w) -> saveKey(input.getText().toString()))
                .setNegativeButton(R.string.close, null)
                .show();
    }

    private void saveKey(String raw) {
        String k = raw == null ? "" : raw.replaceAll("\\s", "");
        if (!k.startsWith("AIza") || k.length() < 30) {
            Toast.makeText(this, R.string.ai_key_invalid, Toast.LENGTH_LONG).show();
            return;
        }
        GeminiClient.setKey(this, k);
        GeminiClient.forget();
        Toast.makeText(this, R.string.ai_key_saved, Toast.LENGTH_SHORT).show();
        refresh();
    }

    private void testAi() {
        if (GeminiClient.key(this).isEmpty()) {
            Toast.makeText(this, R.string.ai_no_key, Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, R.string.ai_testing, Toast.LENGTH_SHORT).show();
        final Context app = getApplicationContext();
        new Thread(() -> {
            String msg;
            try {
                msg = getString(R.string.ai_test_ok, GeminiClient.ask(app, "Diga olá ao Rennan em uma frase curta."));
            } catch (GeminiClient.AiException e) {
                msg = e.getMessage();
            }
            GeminiClient.forget();
            final String m = msg;
            runOnUiThread(() -> {
                Toast.makeText(app, m, Toast.LENGTH_LONG).show();
                refreshAi();
            });
        }).start();
    }

    private void downloadModel() {
        Jarvis.stop(this);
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
