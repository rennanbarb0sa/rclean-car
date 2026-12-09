package com.rennan.rcleancar;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.MediaController;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.util.ArrayList;

/**
 * Player simples e leve: toca a pasta em sequência.
 * Arrastar para a esquerda = próximo; para a direita = anterior; toque = mostra controles.
 */
public class PlayerActivity extends Activity {
    static final String EXTRA_URIS = "uris";
    static final String EXTRA_TITLES = "titles";
    static final String EXTRA_START = "start";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ArrayList<String> uris;
    private ArrayList<String> titles;
    private int index;
    private VideoView video;
    private MediaController controls;
    private TextView titleView;
    private int resumePosition;

    private final Runnable hideTitle = () -> titleView.setVisibility(View.GONE);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        uris = getIntent().getStringArrayListExtra(EXTRA_URIS);
        titles = getIntent().getStringArrayListExtra(EXTRA_TITLES);
        index = getIntent().getIntExtra(EXTRA_START, 0);
        if (uris == null || uris.isEmpty()) {
            finish();
            return;
        }
        if (titles == null) titles = new ArrayList<>();
        if (savedInstanceState != null) {
            index = savedInstanceState.getInt("index", index);
            resumePosition = savedInstanceState.getInt("pos", 0);
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.black));

        video = new VideoView(this);
        FrameLayout.LayoutParams vp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER);
        root.addView(video, vp);

        titleView = new TextView(this);
        titleView.setTextColor(getColor(R.color.text));
        titleView.setTextSize(18);
        titleView.setBackgroundColor(0x99000000);
        int p = Math.round(14 * getResources().getDisplayMetrics().density);
        titleView.setPadding(p, p / 2, p, p / 2);
        root.addView(titleView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        setContentView(root);

        controls = new MediaController(this);
        controls.setAnchorView(root);
        controls.setPrevNextListeners(v -> next(), v -> previous());
        video.setMediaController(controls);

        video.setOnPreparedListener(mp -> {
            if (resumePosition > 0) {
                video.seekTo(resumePosition);
                resumePosition = 0;
            }
            video.start();
        });
        video.setOnCompletionListener(mp -> {
            if (index < uris.size() - 1) next();
            else {
                Toast.makeText(this, R.string.video_end, Toast.LENGTH_SHORT).show();
                finish();
            }
        });
        video.setOnErrorListener((mp, what, extra) -> {
            Toast.makeText(this, R.string.video_failed, Toast.LENGTH_LONG).show();
            handler.postDelayed(() -> {
                if (index < uris.size() - 1) next();
                else finish();
            }, 1500);
            return true;
        });

        final GestureDetector gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                if (controls.isShowing()) controls.hide();
                else controls.show(3000);
                showTitle();
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) > Math.abs(dy) && Math.abs(dx) > 120 && Math.abs(vx) > 300) {
                    if (dx < 0) next();
                    else previous();
                    return true;
                }
                return false;
            }
        });
        video.setOnTouchListener((v, ev) -> gestures.onTouchEvent(ev));

        play();
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        JarvisService.setVideoPlaying(true);
    }

    @Override
    protected void onPause() {
        super.onPause();
        JarvisService.setVideoPlaying(false);
        if (video != null) {
            resumePosition = video.getCurrentPosition();
            video.pause();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("index", index);
        out.putInt("pos", video != null ? video.getCurrentPosition() : 0);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (video != null) video.stopPlayback();
        super.onDestroy();
    }

    private void play() {
        handler.removeCallbacksAndMessages(null);
        video.setVideoURI(Uri.parse(uris.get(index)));
        showTitle();
    }

    private void next() {
        if (index < uris.size() - 1) {
            index++;
            resumePosition = 0;
            play();
        } else {
            Toast.makeText(this, R.string.video_end, Toast.LENGTH_SHORT).show();
        }
    }

    private void previous() {
        if (video.getCurrentPosition() > 5000 || index == 0) {
            video.seekTo(0);
            return;
        }
        index--;
        resumePosition = 0;
        play();
    }

    private void showTitle() {
        String t = index < titles.size() ? titles.get(index) : "";
        titleView.setText((index + 1) + "/" + uris.size() + "  ·  " + t);
        titleView.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideTitle);
        handler.postDelayed(hideTitle, 3000);
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }
}
