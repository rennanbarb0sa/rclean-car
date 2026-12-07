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
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Lista os vídeos da central e do pendrive, agrupados por pasta.
 * Tocar num vídeo toca a pasta inteira em sequência no PlayerActivity.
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
    private BaseAdapter adapter;
    private TextView emptyView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int pad = dp(18);

        ListView list = new ListView(this);
        list.setBackgroundColor(getColor(R.color.bg));
        list.setPadding(pad, pad, pad, pad);
        list.setClipToPadding(false);
        list.setDivider(null);
        list.setDividerHeight(dp(10));

        emptyView = new TextView(this);
        emptyView.setTextColor(getColor(R.color.text_secondary));
        emptyView.setTextSize(18);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setText(R.string.videos_loading);
        emptyView.setBackgroundColor(getColor(R.color.bg));

        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.addView(list);
        root.addView(emptyView, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        list.setEmptyView(emptyView);
        setContentView(root);

        adapter = new BaseAdapter() {
            @Override public int getCount() { return videos.size(); }
            @Override public Object getItem(int i) { return videos.get(i); }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int i, View convert, ViewGroup parent) {
                View v = convert != null ? convert
                        : LayoutInflater.from(VideosActivity.this).inflate(R.layout.item_video, parent, false);
                Video video = videos.get(i);
                ((TextView) v.findViewById(R.id.video_title)).setText(video.title);
                String sub = video.folder + "  ·  " + formatTime(video.durationMs);
                TextView subView = v.findViewById(R.id.video_sub);
                if (video.warning != null) {
                    subView.setText(sub + "\n" + video.warning);
                    subView.setTextColor(getColor(R.color.warning));
                } else {
                    subView.setText(sub);
                    subView.setTextColor(getColor(R.color.text_secondary));
                }
                return v;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> playFolderFrom(i));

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
                adapter.notifyDataSetChanged();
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

    private void playFolderFrom(int index) {
        Video clicked = videos.get(index);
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
