package com.xyqen.driveplay;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Rational;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

public class PlayerActivity extends Activity implements PlayerService.Listener, SurfaceHolder.Callback {
    private SurfaceView surfaceView;
    private LinearLayout controls;
    private TextView titleView, timeView, errorView;
    private SeekBar seekBar;
    private Button playBtn;
    private boolean seeking = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideControls = () -> controls.setVisibility(View.GONE);
    private final Runnable tick = new Runnable() {
        @Override public void run() { updateUi(); handler.postDelayed(this, 500); }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        startService(new Intent(this, PlayerService.class));

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        surfaceView = new SurfaceView(this);
        surfaceView.getHolder().addCallback(this);
        root.addView(surfaceView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));

        errorView = new TextView(this);
        errorView.setTextColor(Color.WHITE);
        errorView.setTextSize(16);
        errorView.setGravity(Gravity.CENTER);
        errorView.setPadding(48, 48, 48, 48);
        root.addView(errorView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setBackgroundColor(0xB3000000);
        controls.setPadding(MainActivity.dp(this, 20), MainActivity.dp(this, 16),
                MainActivity.dp(this, 20), MainActivity.dp(this, 20));

        titleView = new TextView(this);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(18);
        titleView.setSingleLine(true);
        controls.addView(titleView);

        TextView hint = new TextView(this);
        hint.setText("Parked: watch here or on the car screen. Driving: Android Auto keeps audio + controls, video pauses on the car display.");
        hint.setTextColor(0xFF9A9A9A);
        hint.setTextSize(12);
        hint.setPadding(0, MainActivity.dp(this, 4), 0, MainActivity.dp(this, 8));
        controls.addView(hint);

        seekBar = new SeekBar(this);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && PlayerService.instance != null) {
                    long dur = PlayerService.instance.duration();
                    timeView.setText(Playlist.fmtTime(dur * progress / 1000) + " / " + Playlist.fmtTime(dur));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { seeking = true; showControls(); }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                seeking = false;
                if (PlayerService.instance != null) {
                    long dur = PlayerService.instance.duration();
                    PlayerService.instance.seekTo(dur * sb.getProgress() / 1000);
                }
                scheduleHide();
            }
        });
        controls.addView(seekBar);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        timeView = new TextView(this);
        timeView.setTextColor(0xFFCCCCCC);
        timeView.setTextSize(13);
        row.addView(timeView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(ctrlButton("⏮", v -> svc(PlayerService.ACTION_PREV)));
        row.addView(ctrlButton("−10s", v -> seekBy(-10000)));
        playBtn = ctrlButton("Pause", v -> svc(PlayerService.ACTION_TOGGLE));
        row.addView(playBtn);
        row.addView(ctrlButton("+10s", v -> seekBy(10000)));
        row.addView(ctrlButton("⏭", v -> svc(PlayerService.ACTION_NEXT)));
        row.addView(ctrlButton("PiP", v -> enterPip()));
        controls.addView(row);

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        root.addView(controls, clp);

        root.setOnClickListener(v -> {
            if (controls.getVisibility() == View.VISIBLE) controls.setVisibility(View.GONE);
            else showControls();
        });

        setContentView(root);
        hideSystemUi();
        showControls();
    }

    private Button ctrlButton(String text, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setBackground(MainActivity.rounded(0xFF1C1C1C, MainActivity.dp(this, 999)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(MainActivity.dp(this, 4), 0, 0, 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        return b;
    }

    private void svc(String action) {
        startService(new Intent(this, PlayerService.class).setAction(action));
        showControls();
    }

    private void seekBy(long delta) {
        if (PlayerService.instance != null)
            PlayerService.instance.seekTo(Math.max(0, PlayerService.instance.position() + delta));
        showControls();
    }

    private void enterPip() {
        try {
            int w = PlayerService.instance != null ? PlayerService.instance.videoWidth() : 16;
            int h = PlayerService.instance != null ? PlayerService.instance.videoHeight() : 9;
            enterPictureInPictureMode(new PictureInPictureParams.Builder()
                    .setAspectRatio(new Rational(w, h)).build());
        } catch (Exception ignored) {}
    }

    private void showControls() {
        controls.setVisibility(View.VISIBLE);
        scheduleHide();
    }
    private void scheduleHide() {
        handler.removeCallbacks(hideControls);
        handler.postDelayed(hideControls, 4000);
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    private void updateUi() {
        PlayerService s = PlayerService.instance;
        if (s == null) return;
        Playlist.Item cur = s.currentItem();
        titleView.setText(cur != null ? cur.title : "DrivePlay");
        playBtn.setText(PlayerService.isPlaying ? "Pause" : "Play");
        errorView.setText(PlayerService.error != null ? PlayerService.error : "");
        errorView.setVisibility(PlayerService.error != null ? View.VISIBLE : View.GONE);
        long pos = s.position(), dur = s.duration();
        if (!seeking) {
            seekBar.setMax(1000);
            seekBar.setProgress(dur > 0 ? (int) (pos * 1000 / dur) : 0);
            timeView.setText(Playlist.fmtTime(pos) + " / " + Playlist.fmtTime(dur));
        }
        // Fit surface to video aspect
        int vw = s.videoWidth(), vh = s.videoHeight();
        View parent = (View) surfaceView.getParent();
        int pw = parent.getWidth(), ph = parent.getHeight();
        if (pw > 0 && ph > 0 && vw > 0 && vh > 0) {
            float videoAspect = (float) vw / vh;
            float parentAspect = (float) pw / ph;
            int w, h;
            if (videoAspect > parentAspect) { w = pw; h = (int) (pw / videoAspect); }
            else { h = ph; w = (int) (ph * videoAspect); }
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) surfaceView.getLayoutParams();
            if (lp.width != w || lp.height != h) {
                lp.width = w; lp.height = h; lp.gravity = Gravity.CENTER;
                surfaceView.setLayoutParams(lp);
            }
        }
    }

    @Override public void onState() { handler.post(this::updateUi); }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        if (PlayerService.instance != null) PlayerService.instance.attachSurface(holder);
        else handler.postDelayed(() -> {
            if (PlayerService.instance != null) PlayerService.instance.attachSurface(holder);
        }, 300);
    }
    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (PlayerService.instance != null) PlayerService.instance.attachSurface(holder);
    }
    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        if (PlayerService.instance != null) PlayerService.instance.detachSurface();
    }

    @Override protected void onResume() {
        super.onResume();
        PlayerService.addListener(this);
        handler.post(tick);
        hideSystemUi();
    }
    @Override protected void onPause() {
        PlayerService.removeListener(this);
        handler.removeCallbacks(tick);
        super.onPause();
    }
}
