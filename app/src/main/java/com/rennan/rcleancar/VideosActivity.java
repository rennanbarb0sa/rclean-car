package com.rennan.rcleancar;

import android.Manifest;
import android.app.Activity;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.util.Size;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Vídeos da central e do pendrive em grade grande com miniaturas (v0.7), com filtros
 * por pasta no topo. Tocar num vídeo toca a pasta inteira em sequência no PlayerActivity.
 */
public class VideosActivity extends Activity {

    static final class Video {
        final Uri uri;
        final String title;
        final String folder;
        final long durationMs;
        String warning; // preenchido depois, se o formato for pesado

        Video(Uri uri, String title, String folder, long durationMs) {
            this.uri = uri;
            this.title = title;
            this.folder = folder;
            this.durationMs = durationMs;
        }
    }

    private static final int REQ_PERM = 7;

    private final List<Video> videos = new ArrayList<>();
    /** Vídeos mostrados (todos ou só de uma pasta). */
    private final List<Video> shown = new ArrayList<>();
    private String folderFilter; // null = todas
    private BaseAdapter adapter;
    private TextView emptyView;
    private LinearLayout chips;
    private final android.util.LruCache<Uri, Bitmap> thumbs = new android.util.LruCache<Uri, Bitmap>(24 * 1024 * 1024) {
        @Override
        protected int sizeOf(Uri key, Bitmap b) {
            return b.getByteCount();
        }
    };
    private final ExecutorService thumbLoader = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int pad = dp(14);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Wallpaper.make(this));
        root.setPadding(pad, pad, pad, 0);

        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chipScroll.addView(chips);
        root.addView(chipScroll);

        GridView grid = new GridView(this);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(210));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(dp(12));
        grid.setVerticalSpacing(dp(12));
        grid.setClipToPadding(false);
        grid.setPadding(0, dp(12), 0, pad);

        emptyView = new TextView(this);
        emptyView.setTextColor(getColor(R.color.text_secondary));
        emptyView.setTextSize(18);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setText(R.string.videos_loading);

        FrameLayout body = new FrameLayout(this);
        body.addView(grid);
        body.addView(emptyView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        grid.setEmptyView(emptyView);
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);

        adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int i, View convert, ViewGroup parent) {
                View v = convert != null ? convert
                        : LayoutInflater.from(VideosActivity.this).inflate(R.layout.item_video, parent, false);
                Video video = shown.get(i);
                ((TextView) v.findViewById(R.id.video_title)).setText(video.title);
                ((TextView) v.findViewById(R.id.video_dur)).setText(formatTime(video.durationMs));
                TextView subView = v.findViewById(R.id.video_sub);
                if (video.warning != null) {
                    subView.setText(video.folder + "\n" + video.warning);
                    subView.setTextColor(getColor(R.color.warning));
                } else {
                    subView.setText(video.folder);
                    subView.setTextColor(getColor(R.color.text_secondary));
                }
                ImageView thumb = v.findViewById(R.id.video_thumb);
                thumb.setClipToOutline(true);
                thumb.setTag(video.uri);
                Bitmap b = thumbs.get(video.uri);
                thumb.setImageBitmap(b);
                if (b == null) loadThumb(video.uri, thumb);
                return v;
            }
        };
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, i, id) -> playFolderFrom(shown.get(i)));

        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) {
            loadVideos();
        } else {
            // Com root, libera sozinho; se não der, pede ao usuário.
            final Context app = getApplicationContext();
            new Thread(() -> {
                Root.run("pm grant " + app.getPackageName() + " " + Manifest.permission.READ_EXTERNAL_STORAGE, 20);
                runOnUiThread(() -> {
                    if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) {
                        loadVideos();
                    } else {
                        requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_PERM);
                    }
                });
            }).start();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        if (requestCode != REQ_PERM) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) loadVideos();
        else emptyView.setText(R.string.videos_permission);
    }

    private void loadVideos() {
        emptyView.setText(R.string.videos_loading);
        final Context app = getApplicationContext();
        new Thread(() -> {
            final List<Video> found = query(app);
            runOnUiThread(() -> {
                videos.clear();
                videos.addAll(found);
                buildChips();
                applyFilter();
                emptyView.setText(R.string.videos_empty);
            });
            checkFormats(app, found);
        }).start();
    }

    private static List<Video> query(Context c) {
        List<Video> out = new ArrayList<>();
        List<Uri> collections = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Set<String> volumes = MediaStore.getExternalVolumeNames(c);
            for (String v : volumes) collections.add(MediaStore.Video.Media.getContentUri(v));
        } else {
            collections.add(MediaStore.Video.Media.EXTERNAL_CONTENT_URI);
        }
        String[] cols = {
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
                MediaStore.Video.Media.DURATION
        };
        for (Uri base : collections) {
            try (Cursor cur = c.getContentResolver().query(base, cols, null, null,
                    MediaStore.Video.Media.BUCKET_DISPLAY_NAME + " COLLATE NOCASE ASC, "
                            + MediaStore.Video.Media.DISPLAY_NAME + " COLLATE NOCASE ASC")) {
                if (cur == null) continue;
                while (cur.moveToNext()) {
                    long id = cur.getLong(0);
                    String name = cur.getString(1);
                    String folder = cur.getString(2);
                    long dur = cur.isNull(3) ? 0 : cur.getLong(3);
                    out.add(new Video(ContentUris.withAppendedId(base, id),
                            cleanTitle(name), folder != null ? folder : "", dur));
                }
            } catch (Exception ignored) { }
        }
        return out;
    }

    /** Marca os vídeos em formato que esse chip não aguenta bem. */
    private void checkFormats(Context c, List<Video> list) {
        int checked = 0;
        for (Video v : list) {
            if (checked++ >= 300) break;
            MediaExtractor ex = new MediaExtractor();
            try {
                ex.setDataSource(c, v.uri, null);
                for (int t = 0; t < ex.getTrackCount(); t++) {
                    String mime = ex.getTrackFormat(t).getString(MediaFormat.KEY_MIME);
                    if (mime == null || !mime.startsWith("video/")) continue;
                    String heavy = heavyName(mime);
                    if (heavy != null) v.warning = getString(R.string.video_heavy, heavy);
                    break;
                }
            } catch (Exception ignored) {
            } finally {
                ex.release();
            }
        }
        runOnUiThread(adapter::notifyDataSetChanged);
    }

    private static String heavyName(String mime) {
        switch (mime) {
            case "video/hevc": return "HEVC";
            case "video/x-vnd.on2.vp9": return "VP9";
            case "video/av01": return "AV1";
            default: return null;
        }
    }

    // ---------- filtros por pasta ----------

    private void buildChips() {
        chips.removeAllViews();
        LinkedHashSet<String> folders = new LinkedHashSet<>();
        for (Video v : videos) folders.add(v.folder);
        addChip(getString(R.string.videos_all), null);
        for (String f : folders) addChip(f.isEmpty() ? "?" : f, f);
    }

    private void addChip(String label, final String folder) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(14);
        t.setPadding(dp(16), dp(8), dp(16), dp(8));
        t.setTag(folder);
        t.setOnClickListener(v -> {
            folderFilter = folder;
            applyFilter();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(dp(8));
        chips.addView(t, lp);
    }

    private void applyFilter() {
        shown.clear();
        for (Video v : videos) if (folderFilter == null || folderFilter.equals(v.folder)) shown.add(v);
        for (int i = 0; i < chips.getChildCount(); i++) {
            TextView t = (TextView) chips.getChildAt(i);
            Object tag = t.getTag();
            boolean on = folderFilter == null ? tag == null : folderFilter.equals(tag);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(18));
            g.setColor(on ? getColor(R.color.accent) : 0x22FFFFFF);
            t.setBackground(g);
            t.setTextColor(on ? getColor(R.color.bg) : getColor(R.color.text));
        }
        adapter.notifyDataSetChanged();
    }

    // ---------- miniaturas ----------

    private void loadThumb(final Uri uri, final ImageView target) {
        final Context app = getApplicationContext();
        final int w = dp(240), h = dp(135);
        thumbLoader.execute(() -> {
            Bitmap b = null;
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    b = app.getContentResolver().loadThumbnail(uri, new Size(w, h), null);
                } else {
                    b = MediaStore.Video.Thumbnails.getThumbnail(app.getContentResolver(),
                            ContentUris.parseId(uri), MediaStore.Video.Thumbnails.MINI_KIND, null);
                }
            } catch (Exception ignored) { }
            if (b == null) return;
            thumbs.put(uri, b);
            final Bitmap fb = b;
            runOnUiThread(() -> {
                if (uri.equals(target.getTag())) target.setImageBitmap(fb);
            });
        });
    }

    @Override
    protected void onDestroy() {
        thumbLoader.shutdownNow();
        super.onDestroy();
    }

    private void playFolderFrom(Video clicked) {
        ArrayList<String> uris = new ArrayList<>();
        ArrayList<String> titles = new ArrayList<>();
        int start = 0;
        for (Video v : videos) {
            if (!v.folder.equals(clicked.folder)) continue;
            if (v == clicked) start = uris.size();
            uris.add(v.uri.toString());
            titles.add(v.title);
        }
        Intent it = new Intent(this, PlayerActivity.class)
                .putStringArrayListExtra(PlayerActivity.EXTRA_URIS, uris)
                .putStringArrayListExtra(PlayerActivity.EXTRA_TITLES, titles)
                .putExtra(PlayerActivity.EXTRA_START, start);
        startActivity(it);
    }

    /** Tira extensão, o [id] do yt-dlp e os "_" do nome do arquivo. */
    static String cleanTitle(String name) {
        if (name == null) return "";
        String s = name.replaceAll("\\.[A-Za-z0-9]{2,4}$", "");
        s = s.replaceAll("\\s*\\[[A-Za-z0-9_-]{6,}\\]$", "");
        s = s.replace('_', ' ').trim();
        return s;
    }

    static String formatTime(long ms) {
        if (ms <= 0) return "";
        long s = ms / 1000;
        if (s >= 3600) return String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
