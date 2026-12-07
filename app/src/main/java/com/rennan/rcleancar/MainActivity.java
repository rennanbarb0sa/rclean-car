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
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.view.KeyEvent;
import android.view.View;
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

    private static final int[] TILE_IDS = {R.id.tile1, R.id.tile2, R.id.tile3, R.id.tile4, R.id.tile5, R.id.tile6};
    private static final String[] TILE_SLOTS = {Shortcuts.AUTO, Shortcuts.MUSIC, Shortcuts.BLUETOOTH,
            Shortcuts.RADIO, Shortcuts.VIDEOS, Shortcuts.APPS};
    private static final Locale PT_BR = new Locale("pt", "BR");

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private Shortcuts shortcuts;

    private TextView clock, date, ramView, btView, musicTitle, musicArtist;
    private ImageView musicIcon, navIcon;
    private ImageButton playButton;
    private ProgressBar musicProgress;

    private String lastMediaKey = "";
    private boolean lastPlaying;
    private int tick;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateMedia();
            if (tick++ % 5 == 0) {
                updateRam();
                updateBluetooth();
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
        shortcuts = new Shortcuts(this);

        clock = findViewById(R.id.clock);
        date = findViewById(R.id.date);
        ramView = findViewById(R.id.ram);
        btView = findViewById(R.id.bt_status);
        musicTitle = findViewById(R.id.music_title);
        musicArtist = findViewById(R.id.music_artist);
        musicIcon = findViewById(R.id.music_icon);
        musicProgress = findViewById(R.id.music_progress);
        playButton = findViewById(R.id.btn_play);
        navIcon = findViewById(R.id.nav_icon);

        clock.setOnLongClickListener(v -> {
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

        UpdateJob.schedule(this);
        final Context app = getApplicationContext();
        bg.execute(() -> MediaListener.ensureEnabled(app));
    }

    @Override
    protected void onResume() {
        super.onResume();
        inForeground = true;
        updateClock();
        refreshTiles();
        refreshNavIcon();
        lastMediaKey = "";
        tick = 0;
        handler.removeCallbacks(ticker);
        handler.post(ticker);
        Cleaner.maybeClean(this, () -> handler.post(this::updateRam));
    }

    @Override
    protected void onPause() {
        super.onPause();
        inForeground = false;
        handler.removeCallbacks(ticker);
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

    // ---------- relógio, RAM, Bluetooth ----------

    private void updateClock() {
        Date now = new Date();
        String pattern = DateFormat.is24HourFormat(this) ? "HH:mm" : "h:mm";
        clock.setText(new SimpleDateFormat(pattern, PT_BR).format(now));
        date.setText(new SimpleDateFormat("EEE, d MMM", PT_BR).format(now));
    }

    private void updateRam() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        double gb = mi.availMem / 1024.0 / 1024.0 / 1024.0;
        ramView.setText(getString(R.string.ram_free, String.format(PT_BR, "%.1f", gb)));
    }

    private void updateBluetooth() {
        try {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            if (a == null) {
                btView.setText("");
            } else {
                btView.setText(a.isEnabled() ? R.string.bt_on : R.string.bt_off);
            }
        } catch (Exception e) {
            btView.setText("");
        }
    }

    // ---------- música ----------

    private void setupMusicCard() {
        findViewById(R.id.card_music).setOnClickListener(v -> {
            MediaController mc = currentController();
            if (mc != null) {
                Intent it = getPackageManager().getLaunchIntentForPackage(mc.getPackageName());
                if (it != null) {
                    startSafely(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return;
                }
            }
            open(Shortcuts.MUSIC);
        });
        findViewById(R.id.btn_prev).setOnClickListener(v -> mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS));
        findViewById(R.id.btn_next).setOnClickListener(v -> mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT));
        playButton.setOnClickListener(v -> {
            MediaController mc = currentController();
            if (mc != null) {
                if (isPlaying(mc)) mc.getTransportControls().pause();
                else mc.getTransportControls().play();
            } else {
                mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
            }
            handler.postDelayed(this::updateMedia, 300);
        });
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
            return null; // acesso às notificações ainda não liberado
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
        MediaController mc = currentController();
        if (mc == null) {
            if (!"none".equals(lastMediaKey)) {
                lastMediaKey = "none";
                musicTitle.setText(R.string.nothing_playing);
                musicArtist.setText(getString(R.string.tap_to_open, shortcuts.label(Shortcuts.MUSIC)));
                musicIcon.setImageDrawable(shortcuts.icon(Shortcuts.MUSIC));
                musicProgress.setProgress(0);
            }
            setPlayIcon(false);
            return;
        }

        MediaMetadata md = mc.getMetadata();
        String title = md != null ? md.getString(MediaMetadata.METADATA_KEY_TITLE) : null;
        String artist = md != null ? md.getString(MediaMetadata.METADATA_KEY_ARTIST) : null;
        String appLabel = AppList.labelOf(this, mc.getPackageName());
        String key = mc.getPackageName() + "|" + title + "|" + artist;

        if (!key.equals(lastMediaKey)) {
            lastMediaKey = key;
            musicTitle.setText(title != null ? title : appLabel);
            musicArtist.setText(artist != null ? artist + " · " + appLabel : appLabel);
            Bitmap art = null;
            if (md != null) {
                art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            }
            if (art != null) {
                musicIcon.setImageBitmap(art);
            } else {
                Drawable d = AppList.iconOf(this, mc.getPackageName());
                musicIcon.setImageDrawable(d != null ? d : shortcuts.icon(Shortcuts.MUSIC));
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
            musicProgress.setProgress((int) Math.max(0, Math.min(1000, pos * 1000 / duration)));
        } else {
            musicProgress.setProgress(0);
        }
    }

    private void setPlayIcon(boolean playing) {
        if (playing == lastPlaying && playButton.getDrawable() != null) return;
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

    private void refreshNavIcon() {
        Drawable d = AppList.iconOf(this, Shortcuts.PKG_WAZE);
        if (d == null) {
            d = getDrawable(android.R.drawable.ic_dialog_map).mutate();
            d.setTint(getColor(R.color.nav_text));
        }
        navIcon.setImageDrawable(d);
    }

    // ---------- grade de atalhos ----------

    private void setupTiles() {
        for (int i = 0; i < TILE_IDS.length; i++) {
            final String slot = TILE_SLOTS[i];
            View tile = findViewById(TILE_IDS[i]);
            if (Shortcuts.MUSIC.equals(slot)) tile.setBackgroundResource(R.drawable.bg_music);
            if (Shortcuts.BLUETOOTH.equals(slot)) tile.setBackgroundResource(R.drawable.bg_tile_bt);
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
            View tile = findViewById(TILE_IDS[i]);
            ((TextView) tile.findViewById(R.id.tile_label)).setText(shortcuts.label(TILE_SLOTS[i]));
            ((ImageView) tile.findViewById(R.id.tile_icon)).setImageDrawable(shortcuts.icon(TILE_SLOTS[i]));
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

    // ---------- sobre / atualizar / limpar ----------

    private void showAbout() {
        final Context app = getApplicationContext();
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME)
                .setMessage(R.string.about_msg)
                .setPositiveButton(R.string.update_now, (d, w) -> {
                    Toast.makeText(this, R.string.checking, Toast.LENGTH_SHORT).show();
                    bg.execute(() -> {
                        String msg = Updater.updateNow(app);
                        handler.post(() -> Toast.makeText(app, msg, Toast.LENGTH_LONG).show());
                    });
                })
                .setNeutralButton(R.string.clean_now, (d, w) -> bg.execute(() -> {
                    int n = Cleaner.clean(app);
                    handler.post(() -> {
                        updateRam();
                        Toast.makeText(app, getString(R.string.cleaned, n), Toast.LENGTH_SHORT).show();
                    });
                }))
                .setNegativeButton(R.string.close, null)
                .show();
    }
}
