package com.rennan.rcleancar;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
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
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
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

    /** Barra lateral (v0.7): Waze, Música, Telefone, Mensagens, Vídeos + todos os apps. */
    private static final int[] TILE_IDS = {R.id.side1, R.id.side2, R.id.side3, R.id.side4, R.id.side5};
    private static final String[] TILE_SLOTS = {Shortcuts.NAV, Shortcuts.MUSIC, Shortcuts.PHONE,
            Shortcuts.MESSAGES, Shortcuts.VIDEOS};
    private static final Locale PT_BR = new Locale("pt", "BR");

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private Shortcuts shortcuts;
    private SharedPreferences mediaPrefs;

    private TextView clock, statusLine;
    private TextView weatherCity, weatherTemp, weatherDesc, speedValue, speedUnit;
    private OrbView orb;
    private View geminiDot;
    private android.location.LocationManager gps;
    private long lastFix;
    private TextView musicSource, musicTitle, musicArtist, musicPos, musicDur, allowButton;
    private ImageView musicIcon;
    private MapTileView map;
    private ImageButton playButton;
    private ProgressBar musicProgress;

    private String lastMediaKey = "";
    private Boolean lastPlaying;
    private int tick;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateMedia();
            if (SystemClock.elapsedRealtime() - lastFix > 6000) showSpeed(-1);
            if (tick++ % 5 == 0) {
                updateStatus();
                updateGeminiDot();
                maybeRefreshWeather();
            }
            handler.postDelayed(this, 1000);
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
        applyWallpaper();
        shortcuts = new Shortcuts(this);
        mediaPrefs = getSharedPreferences("media", MODE_PRIVATE);

        clock = findViewById(R.id.clock);
        statusLine = findViewById(R.id.status_line);
        weatherCity = findViewById(R.id.weather_city);
        weatherTemp = findViewById(R.id.weather_temp);
        weatherDesc = findViewById(R.id.weather_desc);
        speedValue = findViewById(R.id.speed_value);
        speedUnit = findViewById(R.id.speed_unit);
        orb = findViewById(R.id.jarvis_mini);
        geminiDot = findViewById(R.id.gemini_dot);
        musicSource = findViewById(R.id.music_source);
        musicTitle = findViewById(R.id.music_title);
        musicArtist = findViewById(R.id.music_artist);
        musicPos = findViewById(R.id.music_pos);
        musicDur = findViewById(R.id.music_dur);
        allowButton = findViewById(R.id.btn_allow);
        musicIcon = findViewById(R.id.music_icon);
        musicIcon.setClipToOutline(true);
        musicProgress = findViewById(R.id.music_progress);
        playButton = findViewById(R.id.btn_play);
        map = findViewById(R.id.map);

        // Segurar a hora (topo da barra lateral) abre o menu do RClean Car.
        View header = findViewById(R.id.header_left);
        header.setOnLongClickListener(v -> {
            showAbout();
            return true;
        });

        setupMusicCard();
        setupNavCard();
        setupTiles();

        IntentFilter tf = new IntentFilter(Intent.ACTION_TIME_TICK);
        tf.addAction(Intent.ACTION_TIME_CHANGED);
        tf.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(timeReceiver, tf);
        registerReceiver(screenOffReceiver, new IntentFilter(Intent.ACTION_SCREEN_OFF));

        // Aura: toque = chamar; segurar = configurações.
        View mic = findViewById(R.id.btn_jarvis);
        mic.setOnClickListener(v -> {
            if (VoskModel.isInstalled(this) || android.speech.SpeechRecognizer.isRecognitionAvailable(this)) {
                startSafely(new Intent(this, AuraActivity.class));
            } else {
                startSafely(new Intent(this, AuraSettingsActivity.class));
            }
        });
        mic.setOnLongClickListener(v -> startSafely(new Intent(this, AuraSettingsActivity.class)));

        // Início rápido: a tela aparece primeiro; o resto sobe uns segundos depois.
        final Context app = getApplicationContext();
        handler.postDelayed(() -> WifiKeeper.start(app), 1500);
        handler.postDelayed(() -> {
            UpdateJob.schedule(app);
            bg.execute(() -> {
                MediaListener.ensureEnabled(app);
                Aura.grantWithRoot(app);
                handler.post(() -> Aura.startIfReady(app));
            });
        }, 4000);
        handler.postDelayed(this::askLocationOnce, 2500);
        showWeather();
    }

    @Override
    protected void onResume() {
        super.onResume();
        inForeground = true;
        updateClock();
        refreshTiles();
        orb.setAnimating(true);
        map.refreshLocation();
        startGps();
        lastMediaKey = "";
        lastPlaying = null;
        tick = 0;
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
        orb.setAnimating(false);
        stopGps();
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

    // ---------- barra lateral: hora e status ----------

    private void updateClock() {
        String pattern = DateFormat.is24HourFormat(this) ? "HH:mm" : "h:mm";
        clock.setText(new SimpleDateFormat(pattern, PT_BR).format(new Date()));
    }

    private String freeRam() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return String.format(PT_BR, "%.1f", mi.availMem / 1024.0 / 1024.0 / 1024.0);
    }

    private void updateStatus() {
        boolean wifi = false;
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    wifi = true;
                    break;
                }
            }
        } catch (Exception ignored) { }
        boolean bt = false;
        try {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            bt = a != null && a.isEnabled();
        } catch (Exception ignored) { }
        String line = getString(wifi ? R.string.status_wifi : R.string.status_no_wifi);
        if (bt) line += " · " + getString(R.string.status_bt);
        statusLine.setText(line);
    }

    private boolean hasNetwork() {
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n != null ? cm.getNetworkCapabilities(n) : null;
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception e) {
            return false;
        }
    }

    /** Pontinho do orbe: azul = Gemini pronto; cinza = sem chave ou sem internet. */
    private void updateGeminiDot() {
        boolean on = Aura.hasOnline(this) && hasNetwork();
        ((android.graphics.drawable.GradientDrawable) geminiDot.getBackground().mutate())
                .setColor(getColor(on ? R.color.accent : R.color.dot_off));
        findViewById(R.id.btn_jarvis).setContentDescription(getString(on ? R.string.gemini_dot_on : R.string.gemini_dot_off));
    }

    // ---------- clima e velocidade ----------

    private void showWeather() {
        weatherCity.setText(Weather.city(this));
        if (Weather.has(this)) {
            weatherTemp.setText(Weather.temp(this));
            weatherDesc.setText(Weather.describe(this));
        }
    }

    /** No máximo a cada 30 minutos, com a última posição do mapa. */
    private void maybeRefreshWeather() {
        if (!Weather.isDue(this) || Double.isNaN(map.lat()) || !hasNetwork()) return;
        final double la = map.lat(), lo = map.lon();
        final Context app = getApplicationContext();
        bg.execute(() -> {
            if (Weather.refresh(app, la, lo)) handler.post(this::showWeather);
        });
    }

    private final android.location.LocationListener gpsListener = new android.location.LocationListener() {
        @Override
        public void onLocationChanged(android.location.Location l) {
            lastFix = SystemClock.elapsedRealtime();
            showSpeed(l.hasSpeed() ? l.getSpeed() * 3.6f : 0);
            map.moveTo(l); // só redesenha o mapa se o carro andou
        }

        @Override public void onStatusChanged(String p, int s, Bundle e) { }
        @Override public void onProviderEnabled(String p) { }
        @Override public void onProviderDisabled(String p) { showSpeed(-1); }
    };

    /** GPS só enquanto a tela inicial está aberta (1 leitura por segundo). */
    @SuppressWarnings("MissingPermission")
    private void startGps() {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        try {
            if (gps == null) gps = (android.location.LocationManager) getSystemService(LOCATION_SERVICE);
            if (gps.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)) {
                gps.requestLocationUpdates(android.location.LocationManager.GPS_PROVIDER, 1000, 0,
                        gpsListener, Looper.getMainLooper());
            }
        } catch (Exception ignored) { }
    }

    private void stopGps() {
        try {
            if (gps != null) gps.removeUpdates(gpsListener);
        } catch (Exception ignored) { }
    }

    private int shownSpeed = Integer.MIN_VALUE;

    private void showSpeed(float kmh) {
        int v = kmh < 0 ? -1 : (kmh < 3 ? 0 : Math.round(kmh));
        if (v == shownSpeed) return;
        shownSpeed = v;
        speedValue.setText(v < 0 ? "--" : String.valueOf(v));
        speedUnit.setText(v < 0 ? R.string.speed_no_gps : R.string.speed_unit);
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
        findViewById(R.id.btn_rew).setOnClickListener(v -> seekBy(-10000));
        findViewById(R.id.btn_ff).setOnClickListener(v -> seekBy(10000));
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
            musicSource.setText(getString(R.string.playing_now, appLabel));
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

        long duration = md != null ? md.getLong(MediaMetadata.METADATA_KEY_DURATION) : 0;
        PlaybackState st = mc.getPlaybackState();
        if (st != null && duration > 0) {
            long pos = st.getPosition();
            if (playing && st.getLastPositionUpdateTime() > 0) {
                pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime())
                        * st.getPlaybackSpeed());
            }
            pos = Math.max(0, Math.min(duration, pos));
            musicProgress.setProgress((int) (pos * 1000 / duration));
            musicPos.setText(formatTime(pos));
            musicDur.setText(formatTime(duration));
        } else {
            musicProgress.setProgress(0);
            musicPos.setText("");
            musicDur.setText("");
        }
    }

    /** Sem sessão ativa: mostra a última música tocada (ou o convite para tocar). */
    private void showIdleMedia(boolean allowed) {
        String key = "idle|" + allowed;
        if (key.equals(lastMediaKey)) return;
        lastMediaKey = key;
        musicProgress.setProgress(0);
        musicPos.setText("");
        musicDur.setText("");

        String title = mediaPrefs.getString("title", null);
        String pkg = mediaPrefs.getString("pkg", null);
        if (!allowed) {
            musicSource.setText(getString(R.string.playing_now, shortcuts.label(Shortcuts.MUSIC)));
            musicTitle.setText(R.string.nothing_playing);
            musicArtist.setText(R.string.allow_music_hint);
            setArtPlaceholder(shortcuts.icon(Shortcuts.MUSIC));
        } else if (title != null && pkg != null) {
            musicSource.setText(getString(R.string.last_played, shortLabel(pkg)));
            musicTitle.setText(title);
            String artist = mediaPrefs.getString("artist", null);
            musicArtist.setText(artist != null ? artist : "");
            setArtPlaceholder(appIconOr(pkg));
        } else {
            musicSource.setText(getString(R.string.playing_now, shortcuts.label(Shortcuts.MUSIC)));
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

    private static String formatTime(long ms) {
        long s = ms / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private void setPlayIcon(boolean playing) {
        if (lastPlaying != null && lastPlaying == playing) return;
        lastPlaying = playing;
        playButton.setImageResource(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
    }

    // ---------- navegação ----------

    private void setupNavCard() {
        View card = findViewById(R.id.card_nav);
        card.setOnClickListener(v -> {
            Intent it = new Intent(Intent.ACTION_VIEW, Uri.parse("waze://?favorite=home&navigate=yes"));
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (!startSafely(it)) Toast.makeText(this, R.string.waze_missing, Toast.LENGTH_SHORT).show();
        });
        card.setOnLongClickListener(v -> {
            Intent it = getPackageManager().getLaunchIntentForPackage(Shortcuts.PKG_WAZE);
            if (it == null || !startSafely(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
                Toast.makeText(this, R.string.waze_missing, Toast.LENGTH_SHORT).show();
            }
            return true;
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

    private void seekBy(long deltaMs) {
        MediaController mc = currentController();
        if (mc == null) return;
        PlaybackState st = mc.getPlaybackState();
        if (st == null) return;
        long pos = st.getPosition();
        if (st.getState() == PlaybackState.STATE_PLAYING && st.getLastPositionUpdateTime() > 0) {
            pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime()) * st.getPlaybackSpeed());
        }
        mc.getTransportControls().seekTo(Math.max(0, pos + deltaMs));
        handler.postDelayed(this::updateMedia, 300);
    }

    // ---------- atalhos ----------

    private void setupTiles() {
        findViewById(R.id.side_apps).setOnClickListener(v -> open(Shortcuts.APPS));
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
            tile.setImageDrawable(shortcuts.icon(TILE_SLOTS[i]));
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
                .setMessage(getString(R.string.about_ram, freeRam()) + "\n\n" + getString(R.string.about_msg))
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

    private void applyWallpaper() {
        View root = ((ViewGroup) findViewById(android.R.id.content)).getChildAt(0);
        if (root != null) root.setBackground(Wallpaper.make(this));
    }

    private void pickWallpaper() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.wall_title)
                .setSingleChoiceItems(Wallpaper.names(this), Wallpaper.index(this), (d, which) -> {
                    Wallpaper.set(this, Wallpaper.IDS[which]);
                    applyWallpaper();
                    d.dismiss();
                })
                .setNegativeButton(R.string.close, null)
                .show();
    }

    private void showMore() {
        final Context app = getApplicationContext();
        String[] items = {
                getString(R.string.debloat_title),
                getString(R.string.reenable),
                getString(R.string.allow_music),
                getString(R.string.label_jarvis),
                getString(WifiKeeper.isEnabled(app) ? R.string.wifi_keep_on : R.string.wifi_keep_off),
                getString(BluetoothAutoPlay.isEnabled(app) ? R.string.bt_autoplay_on : R.string.bt_autoplay_off),
                getString(BluetoothAutoPlay.isAutoOpen(app) ? R.string.aa_open_on : R.string.aa_open_off),
                getString(R.string.wall_title)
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
                        startSafely(new Intent(this, AuraSettingsActivity.class));
                    } else if (which == 4) {
                        boolean on = !WifiKeeper.isEnabled(app);
                        WifiKeeper.setEnabled(app, on);
                        Toast.makeText(app, on ? R.string.wifi_keep_on : R.string.wifi_keep_off, Toast.LENGTH_SHORT).show();
                    } else if (which == 5) {
                        boolean on = !BluetoothAutoPlay.isEnabled(app);
                        BluetoothAutoPlay.setEnabled(app, on);
                        Toast.makeText(app, on ? R.string.bt_autoplay_on : R.string.bt_autoplay_off, Toast.LENGTH_SHORT).show();
                    } else if (which == 6) {
                        boolean on = !BluetoothAutoPlay.isAutoOpen(app);
                        BluetoothAutoPlay.setAutoOpen(app, on);
                        Toast.makeText(app, on ? R.string.aa_open_on_hint : R.string.aa_open_off, Toast.LENGTH_LONG).show();
                    } else {
                        pickWallpaper();
                    }
                })
                .setNegativeButton(R.string.close, null)
                .show();
    }
}
