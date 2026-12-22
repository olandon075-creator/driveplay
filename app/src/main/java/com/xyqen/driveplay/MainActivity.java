package com.xyqen.driveplay;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity implements PlayerService.Listener {
    private static final int REQ_FILES = 1, REQ_FOLDER = 2, REQ_PERM = 3;
    static final int CORAL = 0xFFE8522E;
    private ListView listView;
    private TextView emptyView, nowTitle, nowState;
    private LinearLayout nowBar;
    private Adapter adapter;
    private final Map<String, Bitmap> thumbs = new HashMap<>();
    private final Handler handler = new Handler(Looper.getMainLooper());

    static int dp(Activity a, int v) { return (int) (v * a.getResources().getDisplayMetrics().density); }

    static GradientDrawable rounded(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Playlist.load(this);
        startService(new Intent(this, PlayerService.class));
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 9);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(dp(this, 20), dp(this, 24), dp(this, 20), dp(this, 12));

        TextView title = new TextView(this);
        title.setText("DrivePlay");
        title.setTextColor(Color.WHITE);
        title.setTextSize(32);
        title.setTypeface(Typeface.create("sans", Typeface.BOLD));
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Your videos. Full video on phone and parked car screen, audio + controls in Android Auto while driving.");
        sub.setTextColor(0xFF9A9A9A);
        sub.setTextSize(14);
        sub.setPadding(0, dp(this, 4), 0, dp(this, 16));
        root.addView(sub);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.addView(makeButton("Add videos", true, v -> pickFiles()));
        buttons.addView(makeButton("Add folder", false, v -> pickFolder()));
        buttons.addView(makeButton("Scan phone", false, v -> scanPhone()));
        root.addView(buttons);

        emptyView = new TextView(this);
        emptyView.setText("No videos yet.\n\nTap Add videos or Scan phone.\nThen open DrivePlay in Android Auto to browse and play from the car screen.");
        emptyView.setTextColor(0xFF777777);
        emptyView.setTextSize(16);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(dp(this, 24), dp(this, 48), dp(this, 24), dp(this, 24));
        root.addView(emptyView);

        listView = new ListView(this);
        listView.setDivider(null);
        listView.setDividerHeight(dp(this, 8));
        adapter = new Adapter();
        listView.setAdapter(adapter);
        root.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        listView.setOnItemClickListener((parent, view, pos, id) -> {
            Intent svc = new Intent(this, PlayerService.class)
                    .setAction(PlayerService.ACTION_PLAY_INDEX)
                    .putExtra(PlayerService.EXTRA_INDEX, pos);
            startService(svc);
            startActivity(new Intent(this, PlayerActivity.class));
        });
        listView.setOnItemLongClickListener((parent, view, pos, id) -> {
            Playlist.remove(this, pos);
            refresh();
            Toast.makeText(this, "Removed", Toast.LENGTH_SHORT).show();
            return true;
        });

        nowBar = new LinearLayout(this);
        nowBar.setOrientation(LinearLayout.HORIZONTAL);
        nowBar.setGravity(Gravity.CENTER_VERTICAL);
        nowBar.setBackground(rounded(0xFF161616, dp(this, 16)));
        nowBar.setPadding(dp(this, 16), dp(this, 12), dp(this, 12), dp(this, 12));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        nowTitle = new TextView(this);
        nowTitle.setTextColor(Color.WHITE);
        nowTitle.setTextSize(15);
        nowTitle.setSingleLine(true);
        nowState = new TextView(this);
        nowState.setTextColor(0xFF9A9A9A);
        nowState.setTextSize(12);
        texts.addView(nowTitle);
        texts.addView(nowState);
        nowBar.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button toggle = makeButton("Play", true, v ->
                startService(new Intent(this, PlayerService.class).setAction(PlayerService.ACTION_TOGGLE)));
        nowBar.addView(toggle);
        nowBar.setOnClickListener(v -> startActivity(new Intent(this, PlayerActivity.class)));
        root.addView(nowBar);

        setContentView(root);
        refresh();
    }

    private Button makeButton(String text, boolean primary, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(primary ? Color.WHITE : 0xFFE8E8E8);
        b.setBackground(rounded(primary ? CORAL : 0xFF1C1C1C, dp(this, 999)));
        b.setPadding(dp(this, 16), dp(this, 8), dp(this, 16), dp(this, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(this, 8), dp(this, 8));
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        return b;
    }

    @Override protected void onResume() {
        super.onResume();
        PlayerService.addListener(this);
        refresh();
    }
    @Override protected void onPause() {
        PlayerService.removeListener(this);
        super.onPause();
    }
    @Override public void onState() { handler.post(this::refreshNowBar); }

    private void refresh() {
        List<Playlist.Item> list = Playlist.load(this);
        emptyView.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
        listView.setVisibility(list.isEmpty() ? View.GONE : View.VISIBLE);
        adapter.notifyDataSetChanged();
        refreshNowBar();
    }

    private void refreshNowBar() {
        PlayerService svc = PlayerService.instance;
        Playlist.Item cur = svc != null ? svc.currentItem() : null;
        if (cur == null) { nowBar.setVisibility(View.GONE); return; }
        nowBar.setVisibility(View.VISIBLE);
        nowTitle.setText(cur.title);
        long pos = svc.position(), dur = svc.duration();
        nowState.setText((PlayerService.isPlaying ? "Playing" : "Paused") + "  ·  " +
                Playlist.fmtTime(pos) + " / " + Playlist.fmtTime(dur));
    }

    private void pickFiles() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("video/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(i, REQ_FILES);
    }

    private void pickFolder() {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_FOLDER);
    }

    private void scanPhone() {
        String perm = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_VIDEO : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{perm}, REQ_PERM);
            return;
        }
        new Thread(() -> {
            int added = 0;
            String[] proj = {MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME,
                    MediaStore.Video.Media.DURATION};
            try (Cursor c = getContentResolver().query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI, proj, null, null,
                    MediaStore.Video.Media.DATE_ADDED + " DESC")) {
                if (c != null) while (c.moveToNext()) {
                    long id = c.getLong(0);
                    Uri uri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, String.valueOf(id));
                    Playlist.Item it = new Playlist.Item(uri.toString(), Playlist.cleanTitle(c.getString(1)));
                    it.durationMs = c.getLong(2);
                    if (Playlist.add(this, it)) added++;
                }
            } catch (Exception ignored) {}
            int fAdded = added;
            handler.post(() -> {
                refresh();
                Toast.makeText(this, fAdded > 0 ? "Added " + fAdded + " videos" : "No new videos found",
                        Toast.LENGTH_SHORT).show();
            });
        }).start();
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code == REQ_PERM && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED)
            scanPhone();
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return c.getString(idx);
            }
        } catch (Exception ignored) {}
        String seg = uri.getLastPathSegment();
        return seg != null ? seg : "Video";
    }

    private void addUri(Uri uri) {
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {}
        Playlist.Item it = new Playlist.Item(uri.toString(), Playlist.cleanTitle(displayName(uri)));
        probeDuration(it);
        Playlist.add(this, it);
    }

    private void probeDuration(Playlist.Item it) {
        new Thread(() -> {
            try {
                MediaMetadataRetriever r = new MediaMetadataRetriever();
                r.setDataSource(this, Uri.parse(it.uri));
                String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                if (d != null) it.durationMs = Long.parseLong(d);
                r.release();
                Playlist.save(this);
                handler.post(this::refresh);
            } catch (Exception ignored) {}
        }).start();
    }

    private void scanTree(Uri treeUri) {
        new Thread(() -> {
            try {
                String treeId = DocumentsContract.getTreeDocumentId(treeUri);
                scanDoc(treeUri, treeId);
            } catch (Exception ignored) {}
            handler.post(this::refresh);
        }).start();
    }

    private void scanDoc(Uri treeUri, String docId) {
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId);
        String[] proj = {DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE};
        try (Cursor c = getContentResolver().query(children, proj, null, null, null)) {
            if (c == null) return;
            while (c.moveToNext()) {
                String id = c.getString(0), name = c.getString(1), mime = c.getString(2);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    scanDoc(treeUri, id);
                } else if (mime != null && mime.startsWith("video/")) {
                    Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id);
                    Playlist.Item it = new Playlist.Item(docUri.toString(), Playlist.cleanTitle(name));
                    if (Playlist.add(this, it)) probeDuration(it);
                }
            }
        } catch (Exception ignored) {}
    }

    @Override protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (result != RESULT_OK || data == null) return;
        if (req == REQ_FILES) {
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++)
                    addUri(data.getClipData().getItemAt(i).getUri());
            } else if (data.getData() != null) addUri(data.getData());
            refresh();
        } else if (req == REQ_FOLDER && data.getData() != null) {
            try {
                getContentResolver().takePersistableUriPermission(data.getData(),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {}
            Toast.makeText(this, "Scanning folder…", Toast.LENGTH_SHORT).show();
            scanTree(data.getData());
        }
    }

    private class Adapter extends BaseAdapter {
        @Override public int getCount() { return Playlist.load(MainActivity.this).size(); }
        @Override public Object getItem(int pos) { return Playlist.load(MainActivity.this).get(pos); }
        @Override public long getItemId(int pos) { return pos; }
        @Override public View getView(int pos, View convert, ViewGroup parent) {
            Playlist.Item it = Playlist.load(MainActivity.this).get(pos);
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            boolean current = pos == PlayerService.currentIndex;
            row.setBackground(rounded(current ? 0xFF241310 : 0xFF111111, dp(MainActivity.this, 16)));
            row.setPadding(dp(MainActivity.this, 12), dp(MainActivity.this, 12),
                    dp(MainActivity.this, 12), dp(MainActivity.this, 12));

            ImageView thumb = new ImageView(MainActivity.this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackground(rounded(0xFF222222, dp(MainActivity.this, 10)));
            row.addView(thumb, new LinearLayout.LayoutParams(dp(MainActivity.this, 96), dp(MainActivity.this, 54)));
            Bitmap cached = thumbs.get(it.uri);
            if (cached != null) thumb.setImageBitmap(cached);
            else loadThumb(it, thumb);

            LinearLayout texts = new LinearLayout(MainActivity.this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(MainActivity.this, 14), 0, 0, 0);
            TextView t = new TextView(MainActivity.this);
            t.setText(it.title);
            t.setTextColor(Color.WHITE);
            t.setTextSize(16);
            t.setMaxLines(2);
            TextView s = new TextView(MainActivity.this);
            String sub = Playlist.fmtTime(it.durationMs);
            if (it.resumeMs > 3000) sub += "  ·  resume " + Playlist.fmtTime(it.resumeMs);
            if (current) sub += PlayerService.isPlaying ? "  ·  playing" : "  ·  paused";
            s.setText(sub);
            s.setTextColor(current ? CORAL : 0xFF8A8A8A);
            s.setTextSize(13);
            texts.addView(t);
            texts.addView(s);
            row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            return row;
        }
    }

    private void loadThumb(Playlist.Item it, ImageView view) {
        new Thread(() -> {
            try {
                MediaMetadataRetriever r = new MediaMetadataRetriever();
                r.setDataSource(this, Uri.parse(it.uri));
                Bitmap frame = r.getFrameAtTime(1000000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                r.release();
                if (frame != null) {
                    Bitmap small = Bitmap.createScaledBitmap(frame, 192,
                            Math.max(1, 192 * frame.getHeight() / Math.max(1, frame.getWidth())), true);
                    thumbs.put(it.uri, small);
                    handler.post(() -> view.setImageBitmap(small));
                }
            } catch (Exception ignored) {}
        }).start();
    }
}
