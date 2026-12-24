package com.rennan.rcleancar;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    /** Usado pelo Updater para não reinstalar com a tela inicial aberta. */
    static volatile boolean inForeground;

    /** Barra lateral (v0.9): Início + Google Maps, Android Auto, YT Music, VLC e Ajustes. */
    private static final int[] TILE_IDS = {R.id.side1, R.id.side2, R.id.side3, R.id.side4, R.id.side5};
    private static final String[] TILE_SLOTS = {Shortcuts.NAV, Shortcuts.AUTO, Shortcuts.MUSIC,
            Shortcuts.VIDEOS, Shortcuts.SETTINGS};
    /** Buscas rápidas no Google Maps (lugares perto de você). */
    private static final int[] PLACE_IDS = {R.id.q_gas, R.id.q_pizza, R.id.q_grill, R.id.q_burger};
    private static final String[] PLACE_QUERIES = {"posto de combustível", "pizzaria", "churrascaria", "hamburgueria"};
    private static final Locale PT_BR = new Locale("pt", "BR");

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private Shortcuts shortcuts;
    private SharedPreferences mediaPrefs;

    private TextView clock, dateView, navText, navEta;
    private ImageView qWifi, qBt, qDnd;
    private EqualizerView equalizer;
    private View navStep;
    private ImageView navIcon;
    private ImageButton likeButton, shuffleButton;
    private long shownNav = -1;
    private android.location.LocationManager gps;
    private TextView musicTitle, musicArtist, allowButton;
    private ImageView musicIcon;
    private MapTileView map;
    private ImageButton playButton;

    private String lastMediaKey = "";
    private Boolean lastPlaying;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            // Sem barra de progresso: basta conferir música, navegação e botões a cada 2 segundos.
            updateMedia();
            updateNav();
            updateQuick();
            handler.postDelayed(this, 2000);
        }
    };

    private final BroadcastReceiver timeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            updateClock();
        }
    };

    private final BroadcastReceiver screenOffReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            // Tela apagada (carro desligando): bom momento para instalar atualização baixada.
            final Context app = getApplicationContext();
            bg.execute(() -> Updater.installPending(app, true));
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        shortcuts = new Shortcuts(this);
        mediaPrefs = getSharedPreferences("media", MODE_PRIVATE);

        clock = findViewById(R.id.clock);
        dateView = findViewById(R.id.date);
        navStep = findViewById(R.id.nav_step);
        navText = findViewById(R.id.nav_text);
        navEta = findViewById(R.id.nav_eta);
        navIcon = findViewById(R.id.nav_icon);
        likeButton = findViewById(R.id.btn_like);
        shuffleButton = findViewById(R.id.btn_shuffle);
        qWifi = findViewById(R.id.q_wifi);
        qBt = findViewById(R.id.q_bt);
        qDnd = findViewById(R.id.q_dnd);
        equalizer = findViewById(R.id.equalizer);
        musicTitle = findViewById(R.id.music_title);
        musicArtist = findViewById(R.id.music_artist);
        allowButton = findViewById(R.id.btn_allow);
        musicIcon = findViewById(R.id.music_icon);
        musicIcon.setClipToOutline(true);
        playButton = findViewById(R.id.btn_play);
        map = findViewById(R.id.map);

        // Segurar o relógio abre o menu do RClean Car.
        findViewById(R.id.card_clock).setOnLongClickListener(v -> {
            showAbout();
            return true;
        });

        setupMusicCard();
        setupNavCard();
        setupTiles();
        setupPlaces();
        setupQuick();

        IntentFilter tf = new IntentFilter(Intent.ACTION_TIME_TICK);
        tf.addAction(Intent.ACTION_TIME_CHANGED);
        tf.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(timeReceiver, tf);
        registerReceiver(screenOffReceiver, new IntentFilter(Intent.ACTION_SCREEN_OFF));

        // Início rápido: a tela aparece primeiro; o resto sobe uns segundos depois.
        final Context app = getApplicationContext();
        handler.postDelayed(() -> WifiKeeper.start(app), 1500);
        handler.postDelayed(() -> {
            UpdateJob.schedule(app);
            bg.execute(() -> MediaListener.ensureEnabled(app));
        }, 4000);
        handler.postDelayed(this::askLocationOnce, 2500);
        Legacy.cleanup(app);
    }

    @Override
    protected void onResume() {
        super.onResume();
        inForeground = true;
        updateClock();
        refreshTiles();
        shownNav = -1;
        map.refreshLocation();
        startGps();
        equalizer.setAnimating(true);
        lastMediaKey = "";
        lastPlaying = null;
        handler.removeCallbacks(ticker);
        handler.post(ticker);
        handler.postDelayed(() -> {
            if (inForeground) Cleaner.maybeClean(this, null);
        }, 8000);
        if (!Debloat.wasPrompted(this)) handler.postDelayed(this::offerDebloat, 2500);
        handler.postDelayed(this::offerPendingUpdate, 1500);
    }

    private String offeredUpdate;

    /** Sem root: quando já tem versão baixada, pergunta se quer instalar (com a tela do Android). */
    private void offerPendingUpdate() {
        if (!inForeground || !Updater.hasPending(this)) return;
        final String name = Updater.pendingName(this);
        if (name.equals(offeredUpdate)) return;
        final Context app = getApplicationContext();
        bg.execute(() -> {
            if (Root.isAvailable()) return; // com root ela instala sozinha
            handler.post(() -> {
                if (!inForeground || isFinishing()) return;
                offeredUpdate = name;
                new AlertDialog.Builder(this)
                        .setTitle(R.string.update_ready_title)
                        .setMessage(getString(R.string.update_ready_msg, name))
                        .setPositiveButton(R.string.update_install, (d, w) ->
                                bg.execute(() -> Updater.installWithSystem(app)))
                        .setNegativeButton(R.string.update_later, null)
                        .show();
            });
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        inForeground = false;
        handler.removeCallbacks(ticker);
        stopGps();
        equalizer.setAnimating(false);
    }

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(timeReceiver);
            unregisterReceiver(screenOffReceiver);
        } catch (Exception ignored) { }
        bg.shutdown();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        // É a tela inicial: "voltar" não faz nada.
    }

    // ---------- relógio ----------

    private void updateClock() {
        Date now = new Date();
        String pattern = DateFormat.is24HourFormat(this) ? "HH:mm" : "h:mm";
        clock.setText(new SimpleDateFormat(pattern, PT_BR).format(now));
        String d = new SimpleDateFormat("EEEE, d 'de' MMMM", PT_BR).format(now);
        dateView.setText(Character.toUpperCase(d.charAt(0)) + d.substring(1));
    }

    private String freeRam() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return String.format(PT_BR, "%.1f", mi.availMem / 1024.0 / 1024.0 / 1024.0);
    }

    private final android.location.LocationListener gpsListener = new android.location.LocationListener() {
        @Override
        public void onLocationChanged(android.location.Location l) {
            map.moveTo(l); // só redesenha o mapa se o carro andou
        }

        @Override public void onStatusChanged(String p, int s, Bundle e) { }
        @Override public void onProviderEnabled(String p) { }
        @Override public void onProviderDisabled(String p) { }
    };

    /** GPS só para o pontinho do mapa: a cada 5 s ou 30 m, e só com a tela inicial aberta. */
    @SuppressWarnings("MissingPermission")
    private void startGps() {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        try {
            if (gps == null) gps = (android.location.LocationManager) getSystemService(LOCATION_SERVICE);
            if (gps.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)) {
                gps.requestLocationUpdates(android.location.LocationManager.GPS_PROVIDER, 5000, 30,
                        gpsListener, Looper.getMainLooper());
            }
        } catch (Exception ignored) { }
    }

    private void stopGps() {
        try {
            if (gps != null) gps.removeUpdates(gpsListener);
        } catch (Exception ignored) { }
    }

    // ---------- buscas rápidas no mapa ----------

    private void setupPlaces() {
        for (int i = 0; i < PLACE_IDS.length; i++) {
            final String q = PLACE_QUERIES[i];
            findViewById(PLACE_IDS[i]).setOnClickListener(v -> searchNearby(q));
        }
    }

    /** Abre o Google Maps já com a lista do que tem perto (avaliação, horário e rota). */
    private void searchNearby(String query) {
        double la = map.lat(), lo = map.lon();
        String where = Double.isNaN(la) ? "0,0" : String.format(Locale.US, "%.5f,%.5f", la, lo);
        Intent it = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:" + where + "?q=" + Uri.encode(query)));
        it.setPackage(Shortcuts.PKG_MAPS);
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (!startSafely(it)) Toast.makeText(this, R.string.maps_missing, Toast.LENGTH_LONG).show();
    }

    // ---------- navegação do Google Maps no card do mapa ----------

    private void updateNav() {
        long v = NavInfo.version;
        if (v == shownNav) return;
        shownNav = v;
        if (!NavInfo.active()) {
            navStep.setVisibility(View.GONE);
            navEta.setVisibility(View.GONE);
            return;
        }
        navText.setText(NavInfo.step);
        Drawable d = NavInfo.iconDrawable(this);
        navIcon.setImageDrawable(d);
        navIcon.setVisibility(d != null ? View.VISIBLE : View.GONE);
        navStep.setVisibility(View.VISIBLE);
        String eta = NavInfo.eta;
        if (eta != null) {
            navEta.setText(eta);
            navEta.setVisibility(View.VISIBLE);
        } else {
            navEta.setVisibility(View.GONE);
        }
    }

    // ---------- botões rápidos: Wi-Fi, Bluetooth, Não Perturbe ----------

    private void setupQuick() {
        qWifi.setOnClickListener(v -> {
            // Android 10 não deixa apps ligarem o Wi-Fi: abre o painel rápido do sistema.
            if (!startSafely(new Intent(Settings.Panel.ACTION_WIFI))) {
                startSafely(new Intent(Settings.ACTION_WIFI_SETTINGS));
            }
        });
        qWifi.setOnLongClickListener(v -> startSafely(new Intent(Settings.ACTION_WIFI_SETTINGS)));
        qBt.setOnClickListener(v -> {
            try {
                android.bluetooth.BluetoothAdapter a = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
                if (a == null) return;
                if (a.isEnabled()) a.disable();
                else a.enable();
                handler.postDelayed(this::updateQuick, 1500);
            } catch (Exception e) {
                startSafely(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
            }
        });
        qBt.setOnLongClickListener(v -> startSafely(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
        qDnd.setOnClickListener(v -> {
            android.app.NotificationManager nm = getSystemService(android.app.NotificationManager.class);
            if (!nm.isNotificationPolicyAccessGranted()) {
                Toast.makeText(this, R.string.dnd_permission, Toast.LENGTH_LONG).show();
                startSafely(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
                return;
            }
            boolean on = nm.getCurrentInterruptionFilter() != android.app.NotificationManager.INTERRUPTION_FILTER_ALL;
            try {
                nm.setInterruptionFilter(on ? android.app.NotificationManager.INTERRUPTION_FILTER_ALL
                        : android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY);
            } catch (Exception ignored) { }
            updateQuick();
        });
    }

    private void updateQuick() {
        boolean wifi = false, bt = false, dnd = false;
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) getApplicationContext()
                    .getSystemService(WIFI_SERVICE);
            wifi = wm != null && wm.isWifiEnabled();
        } catch (Exception ignored) { }
        try {
            android.bluetooth.BluetoothAdapter a = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            bt = a != null && a.isEnabled();
        } catch (Exception ignored) { }
        try {
            android.app.NotificationManager nm = getSystemService(android.app.NotificationManager.class);
            dnd = nm.getCurrentInterruptionFilter() != android.app.NotificationManager.INTERRUPTION_FILTER_ALL;
        } catch (Exception ignored) { }
        tintToggle(qWifi, wifi);
        tintToggle(qBt, bt);
        tintToggle(qDnd, dnd);
    }

    private void tintToggle(ImageView t, boolean on) {
        t.setImageTintList(android.content.res.ColorStateList.valueOf(getColor(on ? R.color.accent : R.color.text_off)));
    }

    // ---------- música ----------

    private void setupMusicCard() {
        findViewById(R.id.card_music).setOnClickListener(v -> openMusicApp());
        allowButton.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            } catch (Exception e) {
                startSafely(new Intent(Settings.ACTION_SETTINGS));
            }
        });
        findViewById(R.id.btn_prev).setOnClickListener(v -> mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS));
        findViewById(R.id.btn_next).setOnClickListener(v -> mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT));
        likeButton.setOnClickListener(v -> sendCustom(LIKE_WORDS));
        shuffleButton.setOnClickListener(v -> sendCustom(SHUFFLE_WORDS));
        playButton.setOnClickListener(v -> {
            MediaController mc = currentController();
            if (mc != null) {
                if (isPlaying(mc)) mc.getTransportControls().pause();
                else mc.getTransportControls().play();
                handler.postDelayed(this::updateMedia, 300);
                return;
            }
            // Nada tocando: tenta retomar a última música; se não der, abre o app.
            mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY);
            handler.postDelayed(() -> {
                MediaController after = currentController();
                if (after == null || !isPlaying(after)) openMusicApp();
                updateMedia();
            }, 1500);
        });
    }

    // Curtir e aleatório: botões extras que o próprio app (YT Music) oferece ao sistema.
    private static final String[] LIKE_WORDS = {"like", "thumb", "gost", "curt", "favorit"};
    private static final String[] SHUFFLE_WORDS = {"shuffle", "aleat"};

    private static PlaybackState.CustomAction findCustom(MediaController mc, String[] words) {
        PlaybackState st = mc != null ? mc.getPlaybackState() : null;
        if (st == null || st.getCustomActions() == null) return null;
        for (PlaybackState.CustomAction a : st.getCustomActions()) {
            String key = (a.getAction() + " " + a.getName()).toLowerCase(Locale.ROOT);
            if (key.contains("dislike") || key.contains("down") || key.contains("não gost")) continue;
            for (String w : words) if (key.contains(w)) return a;
        }
        return null;
    }

    private void sendCustom(String[] words) {
        MediaController mc = currentController();
        PlaybackState.CustomAction a = findCustom(mc, words);
        if (a == null) return;
        mc.getTransportControls().sendCustomAction(a.getAction(), a.getExtras());
        handler.postDelayed(this::updateMedia, 400);
    }

    private void updateExtras(MediaController mc) {
        likeButton.setVisibility(findCustom(mc, LIKE_WORDS) != null ? View.VISIBLE : View.INVISIBLE);
        shuffleButton.setVisibility(findCustom(mc, SHUFFLE_WORDS) != null ? View.VISIBLE : View.INVISIBLE);
    }

    private void openMusicApp() {
        MediaController mc = currentController();
        String pkg = mc != null ? mc.getPackageName() : mediaPrefs.getString("pkg", null);
        if (pkg != null) {
            Intent it = getPackageManager().getLaunchIntentForPackage(pkg);
            if (it != null && startSafely(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) return;
        }
        open(Shortcuts.MUSIC);
    }

    private MediaController currentController() {
        try {
            MediaSessionManager msm = getSystemService(MediaSessionManager.class);
            List<MediaController> list = msm.getActiveSessions(new ComponentName(this, MediaListener.class));
            MediaController first = null;
            for (MediaController mc : list) {
                if (first == null) first = mc;
                if (isPlaying(mc)) return mc;
            }
            return first;
        } catch (SecurityException e) {
            return null; // acesso ainda não liberado
        }
    }

    private static boolean isPlaying(MediaController mc) {
        PlaybackState st = mc.getPlaybackState();
        return st != null && st.getState() == PlaybackState.STATE_PLAYING;
    }

    private void mediaKey(int keyCode) {
        MediaController mc = currentController();
        if (mc != null) {
            if (keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) {
                mc.getTransportControls().skipToNext();
                return;
            }
            if (keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
                mc.getTransportControls().skipToPrevious();
                return;
            }
        }
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
    }

    private void updateMedia() {
        boolean allowed = MediaListener.isEnabled(this);
        allowButton.setVisibility(allowed ? View.GONE : View.VISIBLE);
        MediaController mc = allowed ? currentController() : null;

        updateExtras(mc);
        if (mc == null) {
            showIdleMedia(allowed);
            setPlayIcon(false);
            return;
        }

        MediaMetadata md = mc.getMetadata();
        String title = md != null ? md.getString(MediaMetadata.METADATA_KEY_TITLE) : null;
        String artist = md != null ? md.getString(MediaMetadata.METADATA_KEY_ARTIST) : null;
        String pkg = mc.getPackageName();
        String appLabel = shortLabel(pkg);
        String key = pkg + "|" + title + "|" + artist;

        if (!key.equals(lastMediaKey)) {
            lastMediaKey = key;
            musicTitle.setText(title != null ? title : appLabel);
            String album = md != null ? md.getString(MediaMetadata.METADATA_KEY_ALBUM) : null;
            String sub = artist != null ? artist : "";
            if (album != null && !album.isEmpty() && !album.equals(title)) sub = sub.isEmpty() ? album : sub + " · " + album;
            musicArtist.setText(sub);
            Bitmap art = null;
            if (md != null) {
                art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            }
            if (art != null) setArt(art);
            else setArtPlaceholder(appIconOr(pkg));
            if (title != null) {
                mediaPrefs.edit().putString("title", title).putString("artist", artist)
                        .putString("pkg", pkg).apply();
            }
        }

        boolean playing = isPlaying(mc);
        setPlayIcon(playing);
    }

    /** Sem sessão ativa: mostra a última música tocada (ou o convite para tocar). */
    private void showIdleMedia(boolean allowed) {
        String key = "idle|" + allowed;
        if (key.equals(lastMediaKey)) return;
        lastMediaKey = key;
        String title = mediaPrefs.getString("title", null);
        String pkg = mediaPrefs.getString("pkg", null);
        if (!allowed) {
            musicTitle.setText(R.string.nothing_playing);
            musicArtist.setText(R.string.allow_music_hint);
            setArtPlaceholder(shortcuts.icon(Shortcuts.MUSIC));
        } else if (title != null && pkg != null) {
            musicTitle.setText(title);
            String artist = mediaPrefs.getString("artist", null);
            musicArtist.setText(artist != null ? artist : "");
            setArtPlaceholder(appIconOr(pkg));
        } else {
            musicTitle.setText(R.string.nothing_playing);
            musicArtist.setText(R.string.tap_to_open);
            setArtPlaceholder(shortcuts.icon(Shortcuts.MUSIC));
        }
    }

    /** Capa de verdade: preenche o quadro todo. */
    private void setArt(Bitmap art) {
        musicIcon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        musicIcon.setPadding(0, 0, 0, 0);
        musicIcon.setImageBitmap(art);
    }

    /** Sem capa: ícone do app centralizado, menor. */
    private void setArtPlaceholder(Drawable d) {
        int pad = Math.round(Math.min(musicIcon.getWidth(), musicIcon.getHeight()) * 0.28f);
        if (pad <= 0) pad = Math.round(40 * getResources().getDisplayMetrics().density);
        musicIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        musicIcon.setPadding(pad, pad, pad, pad);
        musicIcon.setImageDrawable(d);
    }

    private String shortLabel(String pkg) {
        if (Shortcuts.PKG_YT_MUSIC.equals(pkg)) return getString(R.string.label_music);
        return AppList.labelOf(this, pkg);
    }

    private Drawable appIconOr(String pkg) {
        Drawable d = pkg != null ? AppList.iconOf(this, pkg) : null;
        return d != null ? d : shortcuts.icon(Shortcuts.MUSIC);
    }

    private void setPlayIcon(boolean playing) {
        equalizer.setPlaying(playing);
        if (lastPlaying != null && lastPlaying == playing) return;
        lastPlaying = playing;
        playButton.setImageResource(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
    }

    // ---------- navegação ----------

    private void setupNavCard() {
        View card = findViewById(R.id.card_nav);
        // Toque = abrir o Google Maps (se estiver navegando, volta para a navegação).
        card.setOnClickListener(v -> {
            Intent it = getPackageManager().getLaunchIntentForPackage(Shortcuts.PKG_MAPS);
            if (it == null || !startSafely(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
                Toast.makeText(this, R.string.maps_missing, Toast.LENGTH_LONG).show();
            }
        });
    }

    /** Pede a localização uma vez (para o mapa). */
    private void askLocationOnce() {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        SharedPreferences p = getSharedPreferences("map", MODE_PRIVATE);
        if (p.getBoolean("asked", false)) return;
        p.edit().putBoolean("asked", true).apply();
        requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,
                android.Manifest.permission.ACCESS_COARSE_LOCATION}, 21);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        if (requestCode == 21) {
            map.refreshLocation();
            startGps();
        }
    }

    // ---------- atalhos ----------

    private void setupTiles() {
        // Início: já está na tela inicial; segurar abre todos os apps.
        findViewById(R.id.side_home).setOnClickListener(v -> { });
        findViewById(R.id.side_home).setOnLongClickListener(v -> {
            open(Shortcuts.APPS);
            return true;
        });
        for (int i = 0; i < TILE_IDS.length; i++) {
            final String slot = TILE_SLOTS[i];
            View tile = findViewById(TILE_IDS[i]);
            tile.setOnClickListener(v -> open(slot));
            if (!Shortcuts.APPS.equals(slot)) {
                tile.setOnLongClickListener(v -> {
                    pickApp(slot);
                    return true;
                });
            }
        }
    }

    private void refreshTiles() {
        for (int i = 0; i < TILE_IDS.length; i++) {
            ImageView tile = findViewById(TILE_IDS[i]);
            String slot = TILE_SLOTS[i];
            Drawable d = null;
            if (shortcuts.isCustom(slot)) d = AppList.iconOf(this, shortcuts.packageFor(slot));
            tile.setImageDrawable(d != null ? d : shortcuts.sideIcon(slot));
            tile.setContentDescription(shortcuts.label(TILE_SLOTS[i]));
        }
    }

    private void open(String slot) {
        Intent it = shortcuts.intentFor(slot);
        if (it == null || !startSafely(it)) {
            Toast.makeText(this, R.string.open_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void pickApp(final String slot) {
        final List<AppList.Entry> apps = AppList.load(this, false);
        String[] names = new String[apps.size() + 1];
        names[0] = getString(R.string.default_choice);
        for (int i = 0; i < apps.size(); i++) names[i + 1] = apps.get(i).label;
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.pick_for, shortcuts.label(slot)))
                .setItems(names, (d, which) -> {
                    if (which == 0) shortcuts.reset(slot);
                    else shortcuts.set(slot, apps.get(which - 1).pkg);
                    refreshTiles();
                    lastMediaKey = "";
                })
                .show();
    }

    private boolean startSafely(Intent it) {
        try {
            startActivity(it);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- desativar apps pesados ----------

    private void offerDebloat() {
        if (!inForeground || Debloat.wasPrompted(this)) return;
        final Context app = getApplicationContext();
        bg.execute(() -> {
            if (!Root.isAvailable()) {
                Debloat.setPrompted(app); // sem root: fica no menu Mais… com os comandos do ADB
                return;
            }
            final List<AppList.Entry> targets = Debloat.findTargets(app);
            handler.post(() -> {
                if (targets.isEmpty()) {
                    Debloat.setPrompted(app);
                    return;
                }
                if (isFinishing() || !inForeground) return;
                StringBuilder sb = new StringBuilder();
                for (AppList.Entry e : targets) sb.append("• ").append(e.label).append('\n');
                new AlertDialog.Builder(this)
                        .setTitle(R.string.debloat_title)
                        .setMessage(getString(R.string.debloat_msg, sb.toString().trim()))
                        .setPositiveButton(R.string.debloat_do, (d, w) -> {
                            Debloat.setPrompted(app);
                            bg.execute(() -> {
                                int n = Debloat.disable(app, targets);
                                handler.post(() -> Toast.makeText(app,
                                        n > 0 ? getString(R.string.debloat_done, n) : getString(R.string.debloat_fail),
                                        Toast.LENGTH_LONG).show());
                            });
                        })
                        .setNegativeButton(R.string.debloat_later, (d, w) -> Debloat.setPrompted(app))
                        .setCancelable(false)
                        .show();
            });
        });
    }

    private void forceDebloatDialog() {
        final Context app = getApplicationContext();
        bg.execute(() -> {
            final List<AppList.Entry> targets = Debloat.findTargets(app);
            final boolean root = Root.isAvailable();
            handler.post(() -> {
                if (targets.isEmpty()) {
                    Toast.makeText(app, R.string.debloat_none, Toast.LENGTH_LONG).show();
                    return;
                }
                if (root) {
                    getSharedPreferences("debloat", MODE_PRIVATE).edit().putBoolean("prompted", false).apply();
                    offerDebloat();
                    return;
                }
                final String cmds = Debloat.adbCommands(targets);
                new AlertDialog.Builder(this)
                        .setTitle(R.string.debloat_adb_title)
                        .setMessage(getString(R.string.debloat_adb_msg, cmds))
                        .setPositiveButton(R.string.copy, (d, w) -> {
                            android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("adb", cmds));
                            Toast.makeText(app, R.string.copied, Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton(R.string.close, null)
                        .show();
            });
        });
    }

    // ---------- menu (segurar o relógio) ----------

    private void showAbout() {
        final Context app = getApplicationContext();
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME)
                .setMessage(getString(R.string.about_ram, freeRam()) + "\n\n" + getString(R.string.about_msg_09))
                .setPositiveButton(R.string.update_now, (d, w) -> {
                    Toast.makeText(this, R.string.checking, Toast.LENGTH_SHORT).show();
                    bg.execute(() -> {
                        String msg = Updater.updateNow(app);
                        handler.post(() -> Toast.makeText(app, msg, Toast.LENGTH_LONG).show());
                    });
                })
                .setNeutralButton(R.string.clean_now, (d, w) -> bg.execute(() -> {
                    int n = Cleaner.clean(app);
                    handler.post(() -> Toast.makeText(app, getString(R.string.cleaned, n), Toast.LENGTH_SHORT).show());
                }))
                .setNegativeButton(R.string.more, (d, w) -> showMore())
                .show();
    }

    private void showMore() {
        final Context app = getApplicationContext();
        String[] items = {
                getString(R.string.debloat_title),
                getString(R.string.reenable),
                getString(R.string.allow_music),
                getString(R.string.label_apps),
                getString(WifiKeeper.isEnabled(app) ? R.string.wifi_keep_on : R.string.wifi_keep_off),
                getString(BluetoothAutoPlay.isEnabled(app) ? R.string.bt_autoplay_on : R.string.bt_autoplay_off),
                getString(BluetoothAutoPlay.isAutoOpen(app) ? R.string.aa_open_on : R.string.aa_open_off)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.more)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        forceDebloatDialog();
                    } else if (which == 1) {
                        bg.execute(() -> {
                            int n = Debloat.reenableAll(app);
                            handler.post(() -> Toast.makeText(app,
                                    n > 0 ? getString(R.string.reenable_done, n) : getString(R.string.reenable_none),
                                    Toast.LENGTH_LONG).show());
                        });
                    } else if (which == 2) {
                        allowButton.performClick();
                    } else if (which == 3) {
                        open(Shortcuts.APPS);
                    } else if (which == 4) {
                        boolean on = !WifiKeeper.isEnabled(app);
                        WifiKeeper.setEnabled(app, on);
                        Toast.makeText(app, on ? R.string.wifi_keep_on : R.string.wifi_keep_off, Toast.LENGTH_SHORT).show();
                    } else if (which == 5) {
                        boolean on = !BluetoothAutoPlay.isEnabled(app);
                        BluetoothAutoPlay.setEnabled(app, on);
                        Toast.makeText(app, on ? R.string.bt_autoplay_on : R.string.bt_autoplay_off, Toast.LENGTH_SHORT).show();
                    } else {
                        boolean on = !BluetoothAutoPlay.isAutoOpen(app);
                        BluetoothAutoPlay.setAutoOpen(app, on);
                        Toast.makeText(app, on ? R.string.aa_open_on_hint : R.string.aa_open_off, Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton(R.string.close, null)
                .show();
    }
}
