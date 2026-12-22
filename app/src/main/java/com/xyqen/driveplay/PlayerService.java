package com.xyqen.driveplay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.browse.MediaBrowser;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.media.MediaBrowserService;
import android.view.Surface;
import android.view.SurfaceHolder;

import java.util.ArrayList;
import java.util.List;

public class PlayerService extends MediaBrowserService {
    public static final String ACTION_PLAY_INDEX = "com.xyqen.driveplay.PLAY_INDEX";
    public static final String ACTION_TOGGLE = "com.xyqen.driveplay.TOGGLE";
    public static final String ACTION_NEXT = "com.xyqen.driveplay.NEXT";
    public static final String ACTION_PREV = "com.xyqen.driveplay.PREV";
    public static final String ACTION_STOP = "com.xyqen.driveplay.STOP";
    public static final String EXTRA_INDEX = "index";
    private static final String CHANNEL = "driveplay_playback";
    private static final int NOTIF_ID = 42;

    public static PlayerService instance;
    public static int currentIndex = -1;
    public static boolean isPlaying = false;
    public static boolean isPrepared = false;
    public static String error = null;
    public static Bitmap artwork = null;

    private MediaPlayer player;
    private MediaSession session;
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private Surface surface;
    private boolean surfaceReady = false;
    private int videoWidth = 16, videoHeight = 9;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable ticker;

    public interface Listener { void onState(); }
    private static final List<Listener> listeners = new ArrayList<>();
    public static void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    public static void removeListener(Listener l) { listeners.remove(l); }
    private void notifyListeners() { for (Listener l : new ArrayList<>(listeners)) l.onState(); }

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        Playlist.load(this);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Playback", NotificationManager.IMPORTANCE_LOW));

        session = new MediaSession(this, "DrivePlay");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { resume(); }
            @Override public void onPause() { pause(); }
            @Override public void onStop() { stopPlayback(); }
            @Override public void onSkipToNext() { next(); }
            @Override public void onSkipToPrevious() { prev(); }
            @Override public void onSeekTo(long pos) { seekTo(pos); }
            @Override public void onPlayFromMediaId(String mediaId, Bundle extras) {
                try { playIndex(Integer.parseInt(mediaId)); } catch (Exception ignored) {}
            }
            @Override public void onPlayFromSearch(String query, Bundle extras) {
                List<Playlist.Item> list = Playlist.load(PlayerService.this);
                if (query != null) {
                    for (int i = 0; i < list.size(); i++)
                        if (list.get(i).title.toLowerCase().contains(query.toLowerCase())) { playIndex(i); return; }
                }
                if (!list.isEmpty()) playIndex(0);
            }
        });
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        setSessionToken(session.getSessionToken());
        session.setActive(true);
        updateState(PlaybackState.STATE_STOPPED);

        ticker = new Runnable() {
            @Override public void run() {
                if (player != null && isPrepared) {
                    saveResume();
                    updateState(isPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED);
                    notifyListeners();
                }
                handler.postDelayed(this, 1000);
            }
        };
        handler.post(ticker);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            switch (intent.getAction()) {
                case ACTION_PLAY_INDEX: playIndex(intent.getIntExtra(EXTRA_INDEX, 0)); break;
                case ACTION_TOGGLE: if (isPlaying) pause(); else resume(); break;
                case ACTION_NEXT: next(); break;
                case ACTION_PREV: prev(); break;
                case ACTION_STOP: stopPlayback(); break;
            }
        }
        return START_STICKY;
    }

    // ---- MediaBrowserService (Android Auto browse) ----
    @Override public BrowserRoot onGetRoot(String clientPackageName, int clientUid, Bundle rootHints) {
        return new BrowserRoot("root", null);
    }

    @Override public void onLoadChildren(String parentId, Result<List<MediaBrowser.MediaItem>> result) {
        List<MediaBrowser.MediaItem> items = new ArrayList<>();
        List<Playlist.Item> list = Playlist.load(this);
        for (int i = 0; i < list.size(); i++) {
            Playlist.Item it = list.get(i);
            MediaDescription.Builder b = new MediaDescription.Builder()
                    .setMediaId(String.valueOf(i))
                    .setTitle(it.title)
                    .setSubtitle(it.durationMs > 0 ? Playlist.fmtTime(it.durationMs) : "Video")
                    .setDescription("DrivePlay");
            if (i == currentIndex && artwork != null) b.setIconBitmap(artwork);
            items.add(new MediaBrowser.MediaItem(b.build(), MediaBrowser.MediaItem.FLAG_PLAYABLE));
        }
        if (items.isEmpty()) {
            MediaDescription d = new MediaDescription.Builder()
                    .setMediaId("empty").setTitle("No videos yet")
                    .setSubtitle("Add videos in the DrivePlay app on your phone").build();
            items.add(new MediaBrowser.MediaItem(d, 0));
        }
        result.sendResult(items);
    }

    // ---- Playback ----
    public void playIndex(int index) {
        List<Playlist.Item> list = Playlist.load(this);
        if (index < 0 || index >= list.size()) return;
        saveResume();
        currentIndex = index;
        error = null;
        isPrepared = false;
        artwork = null;
        Playlist.Item item = list.get(index);
        releasePlayer();
        player = new MediaPlayer();
        player.setWakeMode(getApplicationContext(), android.os.PowerManager.PARTIAL_WAKE_LOCK);
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());
        if (surfaceReady && surface != null) player.setSurface(surface);
        player.setOnVideoSizeChangedListener((mp, w, h) -> {
            if (w > 0 && h > 0) { videoWidth = w; videoHeight = h; notifyListeners(); }
        });
        player.setOnPreparedListener(mp -> {
            isPrepared = true;
            item.durationMs = mp.getDuration();
            Playlist.save(this);
            if (item.resumeMs > 3000 && item.resumeMs < item.durationMs - 5000)
                mp.seekTo((int) item.resumeMs);
            requestFocus();
            mp.start();
            isPlaying = true;
            updateMetadata(item);
            updateState(PlaybackState.STATE_PLAYING);
            showNotification(item);
            notifyListeners();
        });
        player.setOnCompletionListener(mp -> {
            item.resumeMs = 0;
            Playlist.save(this);
            next();
        });
        player.setOnErrorListener((mp, what, extra) -> {
            error = "Could not play this file (codec may not be supported)";
            isPlaying = false;
            updateState(PlaybackState.STATE_ERROR);
            notifyListeners();
            return true;
        });
        try {
            player.setDataSource(this, Uri.parse(item.uri));
            player.prepareAsync();
            updateMetadata(item);
            updateState(PlaybackState.STATE_BUFFERING);
            showNotification(item);
            loadArtwork(item);
        } catch (Exception e) {
            error = "Could not open this file. Re-add it from the phone app.";
            notifyListeners();
        }
        notifyListeners();
    }

    private void loadArtwork(Playlist.Item item) {
        new Thread(() -> {
            try {
                MediaMetadataRetriever r = new MediaMetadataRetriever();
                r.setDataSource(this, Uri.parse(item.uri));
                Bitmap frame = r.getFrameAtTime(1000000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                r.release();
                if (frame != null) {
                    artwork = Bitmap.createScaledBitmap(frame, 512,
                            Math.max(1, 512 * frame.getHeight() / Math.max(1, frame.getWidth())), true);
                    handler.post(() -> { updateMetadata(item); showNotification(item); notifyListeners(); });
                }
            } catch (Exception ignored) {}
        }).start();
    }

    public void resume() {
        if (player != null && isPrepared) {
            requestFocus();
            player.start();
            isPlaying = true;
            updateState(PlaybackState.STATE_PLAYING);
            Playlist.Item it = currentItem();
            if (it != null) showNotification(it);
        } else if (currentIndex >= 0) {
            playIndex(currentIndex);
        } else {
            List<Playlist.Item> list = Playlist.load(this);
            if (!list.isEmpty()) playIndex(0);
        }
        notifyListeners();
    }

    public void pause() {
        if (player != null && isPrepared && isPlaying) {
            player.pause();
            isPlaying = false;
            saveResume();
            updateState(PlaybackState.STATE_PAUSED);
            Playlist.Item it = currentItem();
            if (it != null) showNotification(it);
        }
        notifyListeners();
    }

    public void next() {
        List<Playlist.Item> list = Playlist.load(this);
        if (list.isEmpty()) return;
        int n = currentIndex + 1;
        if (n >= list.size()) { pause(); return; }
        playIndex(n);
    }

    public void prev() {
        if (player != null && isPrepared && player.getCurrentPosition() > 4000) { seekTo(0); return; }
        if (currentIndex > 0) playIndex(currentIndex - 1);
        else seekTo(0);
    }

    public void seekTo(long pos) {
        if (player != null && isPrepared) {
            player.seekTo((int) pos);
            updateState(isPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED);
            notifyListeners();
        }
    }

    public void stopPlayback() {
        saveResume();
        pause();
        updateState(PlaybackState.STATE_STOPPED);
        stopForeground(true);
        notifyListeners();
    }

    public Playlist.Item currentItem() {
        List<Playlist.Item> list = Playlist.load(this);
        return (currentIndex >= 0 && currentIndex < list.size()) ? list.get(currentIndex) : null;
    }

    public long position() {
        try { return (player != null && isPrepared) ? player.getCurrentPosition() : 0; }
        catch (Exception e) { return 0; }
    }
    public long duration() {
        try { return (player != null && isPrepared) ? player.getDuration() : 0; }
        catch (Exception e) { return 0; }
    }
    public int videoWidth() { return videoWidth; }
    public int videoHeight() { return videoHeight; }

    public void attachSurface(SurfaceHolder holder) {
        surface = holder.getSurface();
        surfaceReady = true;
        if (player != null) {
            try { player.setSurface(surface); } catch (Exception ignored) {}
        }
    }

    public void detachSurface() {
        surfaceReady = false;
        surface = null;
        if (player != null) {
            try { player.setSurface(null); } catch (Exception ignored) {}
        }
        // Audio keeps playing in background / Android Auto.
    }

    private void saveResume() {
        Playlist.Item it = currentItem();
        if (it != null && player != null && isPrepared) {
            try {
                long pos = player.getCurrentPosition();
                if (pos > 0) { it.resumeMs = pos; Playlist.save(this); }
            } catch (Exception ignored) {}
        }
    }

    private void releasePlayer() {
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            player.release();
            player = null;
        }
    }

    private void requestFocus() {
        try {
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                    .setOnAudioFocusChangeListener(change -> {
                        if (change == AudioManager.AUDIOFOCUS_LOSS) pause();
                        else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) pause();
                    }).build();
            audioManager.requestAudioFocus(focusRequest);
        } catch (Exception ignored) {}
    }

    private void updateMetadata(Playlist.Item item) {
        MediaMetadata.Builder b = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, item.title)
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, item.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "DrivePlay")
                .putString(MediaMetadata.METADATA_KEY_ALBUM, "Videos")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, item.durationMs);
        if (artwork != null) {
            b.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, artwork);
            b.putBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON, artwork);
        }
        session.setMetadata(b.build());
    }

    private void updateState(int state) {
        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO
                | PlaybackState.ACTION_STOP | PlaybackState.ACTION_PLAY_FROM_MEDIA_ID
                | PlaybackState.ACTION_PLAY_FROM_SEARCH;
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(actions)
                .setState(state, position(), isPlaying ? 1.0f : 0f)
                .build());
    }

    private PendingIntent actionIntent(String action, int code) {
        Intent i = new Intent(this, PlayerService.class).setAction(action);
        return PendingIntent.getService(this, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void showNotification(Playlist.Item item) {
        Intent open = new Intent(this, PlayerActivity.class);
        PendingIntent content = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setContentTitle(item.title)
                .setContentText(isPlaying ? "Playing" : "Paused")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(content)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(isPlaying)
                .addAction(new Notification.Action.Builder(null, "Previous", actionIntent(ACTION_PREV, 1)).build())
                .addAction(new Notification.Action.Builder(null, isPlaying ? "Pause" : "Play", actionIntent(ACTION_TOGGLE, 2)).build())
                .addAction(new Notification.Action.Builder(null, "Next", actionIntent(ACTION_NEXT, 3)).build())
                .setStyle(new Notification.MediaStyle()
                        .setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2));
        if (artwork != null) b.setLargeIcon(artwork);
        try { startForeground(NOTIF_ID, b.build()); }
        catch (Exception e) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.notify(NOTIF_ID, b.build());
        }
    }

    @Override public void onDestroy() {
        saveResume();
        handler.removeCallbacks(ticker);
        releasePlayer();
        if (session != null) { session.setActive(false); session.release(); }
        instance = null;
        super.onDestroy();
    }
}
