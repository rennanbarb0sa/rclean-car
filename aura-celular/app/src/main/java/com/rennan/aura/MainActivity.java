package com.rennan.aura;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Tela de ajustes da Aura do celular: ligar, chave do Gemini, Bluetooth do carro,
 * permissões e um botão para testar a conversa.
 */
public class MainActivity extends Activity {
    private static final int REQ_PERMS = 1;
    private static final int GOLD = 0xFFF5B841, CREAM = 0xFFFFF4DE, MUTED = 0xFFD8BF94, OK = 0xFF7BD88F, BAD = 0xFFFF8A7A;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout col;
    private TextView status, keyView, carsView, modelView, heardView;
    private final List<TextView> sensButtons = new ArrayList<>();
    private Switch enable;
    private final List<TextView> checks = new ArrayList<>();
    private boolean downloading;
    private final Runnable ticker = this::refresh;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF1C1207, 0xFF120B04, 0xFF0B0703}));
        scroll.setFitsSystemWindows(true);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(24), dp(20), dp(40));
        scroll.addView(col);
        setContentView(scroll);

        OrbView orb = new OrbView(this);
        orb.setMode(OrbView.IDLE);
        col.addView(orb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(180)));

        TextView title = text("Aura", 30, GOLD);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        col.addView(title);
        status = text("", 15, MUTED);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(4), 0, dp(12));
        col.addView(status);

        enable = new Switch(this);
        enable.setText("Aura ligada");
        enable.setTextColor(CREAM);
        enable.setTextSize(18);
        enable.setChecked(Ajustes.enabled(this) && AuraService.running);
        enable.setOnCheckedChangeListener((b, on) -> setEnabled(on));
        col.addView(enable);
        col.addView(button("Conversar agora (teste)", v -> talkNow()));

        // ---- chave ----
        section("Chave do Gemini");
        col.addView(body("Copie a chave no AI Studio (aistudio.google.com/apikey) e toque em Colar. Ela fica só neste celular."));
        keyView = text("", 15, CREAM);
        keyView.setTypeface(Typeface.MONOSPACE);
        col.addView(keyView);
        col.addView(button("Colar chave", v -> pasteKey()));
        col.addView(button("Digitar chave", v -> typeKey()));
        col.addView(button("Testar conexão", v -> testKey()));

        // ---- carro ----
        section("Carro");
        col.addView(body("A Aura só ouve o \"Aura\" quando o celular está no Bluetooth do carro ou com o Android Auto aberto. Fora do carro, o microfone fica desligado."));
        carsView = text("", 15, CREAM);
        col.addView(carsView);
        col.addView(button("Escolher o Bluetooth do carro", v -> pickCars()));
        Switch always = new Switch(this);
        always.setText("Ouvir sempre (para testar em casa)");
        always.setTextColor(CREAM);
        always.setTextSize(16);
        always.setChecked(Ajustes.alwaysListen(this));
        always.setOnCheckedChangeListener((b, on) -> {
            Ajustes.setAlwaysListen(this, on);
            poke();
        });
        col.addView(always);

        // ---- sensibilidade ----
        section("Sensibilidade do \"Aura\"");
        col.addView(body("Se ela não te ouvir, aumente. Se abrir sozinha, diminua."));
        LinearLayout sens = new LinearLayout(this);
        String[] labels = {"Baixa", "Média", "Alta"};
        for (int i = 0; i < 3; i++) {
            final int level = i;
            TextView b = button(labels[i], v -> {
                Ajustes.setSensitivity(this, level);
                refresh();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            lp.topMargin = dp(8);
            if (i > 0) lp.leftMargin = dp(8);
            sens.addView(b, lp);
            sensButtons.add(b);
        }
        col.addView(sens);
        heardView = body("");
        heardView.setPadding(0, dp(8), 0, 0);
        col.addView(heardView);

        // ---- escuta ----
        section("Escuta do nome (offline)");
        modelView = body("");
        col.addView(modelView);
        col.addView(button("Baixar escuta do nome (31 MB)", v -> downloadModel()));

        // ---- permissões ----
        section("Permissões");
        col.addView(body("Toque em cada item que estiver em vermelho."));
        addCheck("Microfone, contatos, ligações e Bluetooth", v -> askRuntime());
        addCheck("Ler notificações (mensagens do WhatsApp)", v -> startActivity(
                new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        addCheck("Aparecer sobre outros apps (abrir Waze e música)", v -> startActivity(
                new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        addCheck("Bateria sem restrição (o celular não fecha a Aura)", v -> askBattery());

        section("Como usar");
        col.addView(body("1. Ligue a Aura aqui uma vez e deixe ligada.\n"
                + "2. No carro, quando o Android Auto conectar, diga \"Aura\". Um toque avisa que ela está ouvindo.\n"
                + "3. Peça: \"me leva pra casa\", \"liga pra mãe\", \"lê minhas mensagens\", \"toca Bruno e Marrone\", \"vai chover hoje?\".\n"
                + "4. Ela responde pelas caixas do carro e fecha sozinha quando você para de falar."));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(ticker);
        super.onPause();
    }

    private void refresh() {
        String k = Ajustes.key(this);
        keyView.setText(k.isEmpty() ? "Nenhuma chave salva" : "Chave: " + Ajustes.masked(k));
        Set<String> cars = Ajustes.carDevices(this);
        carsView.setText(cars.isEmpty() ? "Nenhum carro escolhido (vai usar só o Android Auto)"
                : "Carro: " + carNames(cars));
        modelView.setText(VoskModel.isInstalled(this) ? "Instalada ✓" : downloading ? "Baixando…" : "Ainda não baixada");
        status.setText(AuraService.running ? AuraService.status : "Desligada");
        int sl = Ajustes.sensitivity(this);
        for (int i = 0; i < sensButtons.size(); i++) {
            TextView b = sensButtons.get(i);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(24));
            g.setColor(i == sl ? GOLD : 0x33F5B841);
            b.setBackground(g);
            b.setTextColor(i == sl ? 0xFF140C03 : CREAM);
        }
        String heard = AuraService.lastHeard;
        heardView.setText(heard.isEmpty() ? "Última vez que ouvi \"Aura\": ainda nada" : "Última vez que ouvi: " + heard);
        enable.setOnCheckedChangeListener(null);
        enable.setChecked(Ajustes.enabled(this) && AuraService.running);
        enable.setOnCheckedChangeListener((b, on) -> setEnabled(on));

        boolean[] ok = {runtimeOk(), MensagensListener.isEnabled(this), Settings.canDrawOverlays(this),
                getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())};
        for (int i = 0; i < checks.size(); i++) {
            TextView t = checks.get(i);
            String label = (String) t.getTag();
            t.setText((ok[i] ? "✓  " : "✗  ") + label);
            t.setTextColor(ok[i] ? OK : BAD);
        }
        handler.removeCallbacks(ticker);
        handler.postDelayed(ticker, 2000);
    }

    // ---------- ligar / desligar ----------

    private void setEnabled(boolean on) {
        if (on) {
            if (!runtimeOk()) {
                enable.setChecked(false);
                askRuntime();
                return;
            }
            Ajustes.setEnabled(this, true);
            startForegroundService(new Intent(this, AuraService.class));
        } else {
            Ajustes.setEnabled(this, false);
            stopService(new Intent(this, AuraService.class));
        }
        handler.postDelayed(this::refresh, 500);
    }

    private void poke() {
        if (AuraService.running) startForegroundService(new Intent(this, AuraService.class).setAction(AuraService.ACTION_REFRESH));
    }

    private void talkNow() {
        if (!runtimeOk()) {
            askRuntime();
            return;
        }
        if (Ajustes.key(this).isEmpty()) {
            Toast.makeText(this, "Coloque a chave do Gemini primeiro", Toast.LENGTH_LONG).show();
            return;
        }
        Ajustes.setEnabled(this, true);
        startForegroundService(new Intent(this, AuraService.class).setAction(AuraService.ACTION_TALK));
    }

    // ---------- chave ----------

    private void pasteKey() {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        CharSequence t = null;
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
            t = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
        }
        saveKey(t == null ? "" : t.toString());
    }

    private void typeKey() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        input.setHint("AQ.… ou AIza…");
        input.setSingleLine(true);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(input, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("Chave do Gemini")
                .setView(box)
                .setPositiveButton("Salvar", (d, w) -> saveKey(input.getText().toString()))
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void saveKey(String raw) {
        String k = raw == null ? "" : raw.replaceAll("\\s", "");
        if (!Ajustes.looksLikeKey(k)) {
            Toast.makeText(this, "Isso não parece uma chave do Gemini (começa com AQ. ou AIza)", Toast.LENGTH_LONG).show();
            return;
        }
        Ajustes.setKey(this, k);
        Toast.makeText(this, "Chave salva", Toast.LENGTH_SHORT).show();
        refresh();
    }

    private void testKey() {
        if (Ajustes.key(this).isEmpty()) {
            Toast.makeText(this, "Nenhuma chave salva", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "Conectando ao Gemini Live…", Toast.LENGTH_SHORT).show();
        final AuraLive[] h = new AuraLive[1];
        h[0] = new AuraLive(new AuraLive.Listener() {
            @Override public void onReady() {
                Toast.makeText(MainActivity.this, "Gemini Live funcionando", Toast.LENGTH_LONG).show();
                h[0].close();
            }
            @Override public void onAudio(byte[] pcm) { }
            @Override public void onInterrupted() { }
            @Override public void onUserText(String t) { }
            @Override public void onModelText(String t) { }
            @Override public void onTurnComplete() { }
            @Override public void onToolCall(String id, String name, JSONObject args) { }
            @Override public void onClosed(String reason, boolean beforeReady) {
                if (beforeReady) Toast.makeText(MainActivity.this, "Não conectou: " + reason, Toast.LENGTH_LONG).show();
            }
        });
        try {
            JSONObject setup = new JSONObject()
                    .put("model", "models/" + Ajustes.model(this))
                    .put("generationConfig", new JSONObject().put("responseModalities", new org.json.JSONArray().put("AUDIO")));
            h[0].connect(Ajustes.key(this), setup);
        } catch (Exception e) {
            Toast.makeText(this, "Erro: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // ---------- carro ----------

    private List<BluetoothDevice> bonded() {
        List<BluetoothDevice> out = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return out;
        try {
            out.addAll(getSystemService(BluetoothManager.class).getAdapter().getBondedDevices());
        } catch (Exception ignored) { }
        return out;
    }

    private String carNames(Set<String> addrs) {
        StringBuilder sb = new StringBuilder();
        for (BluetoothDevice d : bonded()) {
            if (!addrs.contains(d.getAddress())) continue;
            if (sb.length() > 0) sb.append(", ");
            String n = null;
            try {
                n = d.getName();
            } catch (SecurityException ignored) { }
            sb.append(n != null ? n : d.getAddress());
        }
        return sb.length() > 0 ? sb.toString() : addrs.size() + " aparelho(s)";
    }

    private void pickCars() {
        final List<BluetoothDevice> list = bonded();
        if (list.isEmpty()) {
            Toast.makeText(this, "Libere o Bluetooth nas permissões e pareie o celular com o carro primeiro", Toast.LENGTH_LONG).show();
            askRuntime();
            return;
        }
        final Set<String> chosen = Ajustes.carDevices(this);
        String[] names = new String[list.size()];
        boolean[] checked = new boolean[list.size()];
        for (int i = 0; i < list.size(); i++) {
            String n = null;
            try {
                n = list.get(i).getName();
            } catch (SecurityException ignored) { }
            names[i] = n != null ? n : list.get(i).getAddress();
            checked[i] = chosen.contains(list.get(i).getAddress());
        }
        final Set<String> result = new HashSet<>(chosen);
        new AlertDialog.Builder(this)
                .setTitle("Qual é o Bluetooth do carro?")
                .setMultiChoiceItems(names, checked, (d, which, on) -> {
                    if (on) result.add(list.get(which).getAddress());
                    else result.remove(list.get(which).getAddress());
                })
                .setPositiveButton("Salvar", (d, w) -> {
                    Ajustes.setCarDevices(this, result);
                    poke();
                    refresh();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ---------- escuta offline ----------

    private void downloadModel() {
        if (downloading || VoskModel.isInstalled(this)) return;
        downloading = true;
        refresh();
        new Thread(() -> {
            String err = null;
            try {
                VoskModel.download(getApplicationContext(), p -> runOnUiThread(() -> modelView.setText("Baixando… " + p + "%")));
            } catch (Exception e) {
                err = e.getMessage();
            }
            final String e2 = err;
            runOnUiThread(() -> {
                downloading = false;
                Toast.makeText(this, e2 == null ? "Escuta instalada" : "Falhou: " + e2, Toast.LENGTH_LONG).show();
                poke();
                refresh();
            });
        }).start();
    }

    // ---------- permissões ----------

    private static final String[] RUNTIME = {Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS};

    private boolean runtimeOk() {
        for (String p : RUNTIME) {
            if (p.equals(Manifest.permission.POST_NOTIFICATIONS) && android.os.Build.VERSION.SDK_INT < 33) continue;
            if (p.equals(Manifest.permission.BLUETOOTH_CONNECT) && android.os.Build.VERSION.SDK_INT < 31) continue;
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    private void askRuntime() {
        requestPermissions(RUNTIME, REQ_PERMS);
    }

    private void askBattery() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        refresh();
    }

    // ---------- visual ----------

    private void section(String s) {
        TextView t = text(s, 19, GOLD);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(24), 0, dp(4));
        col.addView(t);
    }

    private TextView body(String s) {
        TextView t = text(s, 14, MUTED);
        t.setLineSpacing(0, 1.25f);
        t.setPadding(0, 0, 0, dp(6));
        return t;
    }

    private void addCheck(String label, View.OnClickListener l) {
        TextView t = text(label, 16, BAD);
        t.setTag(label);
        t.setPadding(0, dp(10), 0, dp(10));
        t.setOnClickListener(l);
        checks.add(t);
        col.addView(t);
    }

    private TextView text(String s, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private TextView button(String s, View.OnClickListener l) {
        TextView t = text(s, 16, 0xFF140C03);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(24));
        g.setColor(GOLD);
        t.setBackground(g);
        t.setPadding(dp(16), dp(12), dp(16), dp(12));
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
