package com.dzullzulianty.aicamera;

import android.content.ContentUris;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.util.LruCache;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;

import android.provider.MediaStore;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Private in-app gallery for photos created by Camera AI02.
 *
 * It queries only this app's MediaStore album, so Android 10+ scoped storage
 * lets the app list its own photos without broad READ_MEDIA_IMAGES permission.
 * Thumbnails and full-screen previews are decoded off the UI thread.
 */
public final class GalleryActivity extends ComponentActivity {

    private static final String CAMERA_ALBUM = "Pictures/AI Camera/";
    private static final int MAX_PHOTOS = 500;

    private final ArrayList<Uri> photoUris = new ArrayList<>();
    private final ExecutorService thumbnailExecutor = Executors.newFixedThreadPool(2);

    private FrameLayout root;
    private GridView gridView;
    private TextView emptyText;
    private TextView countText;
    private PhotoAdapter adapter;
    private FrameLayout viewerOverlay;
    private ImageView viewerImage;
    private boolean viewerVisible = false;

    private final LruCache<String, Bitmap> thumbnailCache =
            new LruCache<String, Bitmap>(8 * 1024 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return Math.max(1, value.getByteCount());
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        buildGalleryUi();

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (viewerVisible) {
                    closeViewer();
                } else {
                    finish();
                }
            }
        });

        loadPhotos();
    }

    private void buildGalleryUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(8, 10, 13));

        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setPadding(dp(12), dp(18), dp(12), dp(10));
        root.addView(screen, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);

        TextView backButton = makeControl("‹  KAMERA");
        toolbar.addView(backButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)));
        backButton.setOnClickListener(v -> finish());

        TextView title = new TextView(this);
        title.setText("ALBUM CAMERA AI02");
        title.setTextColor(Color.WHITE);
        title.setTextSize(15);
        title.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        title.setLetterSpacing(0.05f);
        title.setGravity(Gravity.CENTER);
        toolbar.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView refreshButton = makeControl("MUAT ULANG");
        toolbar.addView(refreshButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)));
        refreshButton.setOnClickListener(v -> loadPhotos());
        screen.addView(toolbar);

        countText = new TextView(this);
        countText.setText("FOTO TERSIMPAN");
        countText.setTextColor(0xFFB6BEC8);
        countText.setTextSize(10);
        countText.setLetterSpacing(0.10f);
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        countParams.topMargin = dp(12);
        countParams.bottomMargin = dp(10);
        screen.addView(countText, countParams);

        FrameLayout body = new FrameLayout(this);
        screen.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        gridView = new GridView(this);
        gridView.setNumColumns(3);
        gridView.setHorizontalSpacing(dp(4));
        gridView.setVerticalSpacing(dp(4));
        gridView.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        gridView.setSelector(android.R.color.transparent);
        gridView.setPadding(0, 0, 0, dp(4));
        gridView.setClipToPadding(false);
        adapter = new PhotoAdapter();
        gridView.setAdapter(adapter);
        gridView.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < photoUris.size()) {
                showPhoto(photoUris.get(position));
            }
        });
        body.addView(gridView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        emptyText = new TextView(this);
        emptyText.setText("MEMUAT FOTO...");
        emptyText.setTextColor(0xFFD7DCE2);
        emptyText.setTextSize(13);
        emptyText.setGravity(Gravity.CENTER);
        body.addView(emptyText, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        gridView.setEmptyView(emptyText);

        TextView footer = new TextView(this);
        footer.setText("FOTO DISIMPAN LOKAL  ·  TIDAK PERLU INTERNET");
        footer.setTextColor(0xFF89929D);
        footer.setTextSize(9);
        footer.setGravity(Gravity.CENTER);
        footer.setLetterSpacing(0.05f);
        LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(32));
        screen.addView(footer, footerParams);

        viewerOverlay = new FrameLayout(this);
        viewerOverlay.setBackgroundColor(Color.BLACK);
        viewerOverlay.setVisibility(View.GONE);
        root.addView(viewerOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
    }

    private void loadPhotos() {
        if (emptyText != null) {
            emptyText.setText("MEMUAT FOTO...");
        }
        if (countText != null) {
            countText.setText("MEMUAT ALBUM...");
        }

        thumbnailExecutor.execute(() -> {
            List<Uri> results = new ArrayList<>();
            String[] projection = {MediaStore.Images.Media._ID};
            String selection = MediaStore.Images.Media.RELATIVE_PATH + "=? AND "
                    + MediaStore.MediaColumns.IS_PENDING + "=0";
            String[] selectionArgs = {CAMERA_ALBUM};
            String sortOrder = MediaStore.Images.Media.DATE_ADDED + " DESC";

            try (Cursor cursor = getContentResolver().query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder)) {
                if (cursor != null) {
                    int idColumn = cursor.getColumnIndexOrThrow(
                            MediaStore.Images.Media._ID);
                    while (cursor.moveToNext() && results.size() < MAX_PHOTOS) {
                        long id = cursor.getLong(idColumn);
                        results.add(ContentUris.withAppendedId(
                                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id));
                    }
                }
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    photoUris.clear();
                    photoUris.addAll(results);
                    adapter.notifyDataSetChanged();
                    countText.setText(results.size() + " FOTO  ·  ALBUM CAMERA AI02");
                    emptyText.setText(results.isEmpty()
                            ? "BELUM ADA FOTO\n\nAmbil foto dari kamera untuk mengisinya."
                            : "TIDAK ADA FOTO");
                });
            } catch (SecurityException | IllegalArgumentException exception) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    photoUris.clear();
                    adapter.notifyDataSetChanged();
                    countText.setText("ALBUM TIDAK DAPAT DIBACA");
                    emptyText.setText("Galeri belum dapat dibuka.\nTekan MUAT ULANG untuk mencoba lagi.");
                    Toast.makeText(this, "Gagal membaca album: " + exception.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void showPhoto(Uri uri) {
        viewerVisible = true;
        viewerOverlay.removeAllViews();

        LinearLayout viewer = new LinearLayout(this);
        viewer.setOrientation(LinearLayout.VERTICAL);
        viewer.setBackgroundColor(Color.BLACK);
        viewerOverlay.addView(viewer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(12), dp(8), dp(12), dp(8));

        TextView back = makeControl("‹  GALERI");
        toolbar.addView(back, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));
        back.setOnClickListener(v -> closeViewer());

        TextView label = new TextView(this);
        label.setText("FOTO");
        label.setTextColor(Color.WHITE);
        label.setTextSize(13);
        label.setGravity(Gravity.CENTER);
        label.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        toolbar.addView(label, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        viewer.addView(toolbar);

        viewerImage = new ImageView(this);
        viewerImage.setBackgroundColor(Color.BLACK);
        viewerImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        viewer.addView(viewerImage, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView hint = new TextView(this);
        hint.setText("FOTO ASLI  ·  CAMERA AI02");
        hint.setTextColor(0xFF9DA5AF);
        hint.setTextSize(9);
        hint.setGravity(Gravity.CENTER);
        viewer.addView(hint, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(34)));

        final ImageView target = viewerImage;
        thumbnailExecutor.execute(() -> {
            Bitmap bitmap = null;
            String key = uri.toString();
            try {
                int width = Math.max(1, Math.min(
                        getResources().getDisplayMetrics().widthPixels, 1440));
                int height = Math.max(1, Math.min(
                        getResources().getDisplayMetrics().heightPixels, 1800));
                bitmap = getContentResolver().loadThumbnail(
                        uri, new Size(width, height), null);
            } catch (IOException | SecurityException exception) {
                android.util.Log.e("CameraAI02Gallery",
                        "Could not decode photo preview: " + uri, exception);
            }

            Bitmap loaded = bitmap;
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()
                        && viewerVisible && viewerImage == target) {
                    if (loaded != null) {
                        target.setImageBitmap(loaded);
                    } else {
                        Toast.makeText(this, "Foto tidak dapat ditampilkan.",
                                Toast.LENGTH_SHORT).show();
                    }
                }
            });
        });
        viewerOverlay.setVisibility(View.VISIBLE);
    }

    private void closeViewer() {
        viewerVisible = false;
        if (viewerImage != null) {
            viewerImage.setImageDrawable(null);
        }
        viewerImage = null;
        viewerOverlay.removeAllViews();
        viewerOverlay.setVisibility(View.GONE);
    }

    private TextView makeControl(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(Color.WHITE);
        view.setTextSize(10);
        view.setTypeface(android.graphics.Typeface.DEFAULT,
                android.graphics.Typeface.BOLD);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(10), dp(7), dp(10), dp(7));
        view.setBackgroundColor(0xFF252A31);
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class PhotoAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return photoUris.size();
        }

        @Override
        public Uri getItem(int position) {
            return photoUris.get(position);
        }

        @Override
        public long getItemId(int position) {
            return ContentUris.parseId(photoUris.get(position));
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ImageView image;
            if (convertView instanceof ImageView) {
                image = (ImageView) convertView;
            } else {
                image = new ImageView(GalleryActivity.this);
                image.setLayoutParams(new AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(122)));
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setBackgroundColor(0xFF222831);
                image.setAdjustViewBounds(false);
            }

            Uri uri = getItem(position);
            String key = uri.toString();
            image.setTag(key);
            image.setImageDrawable(null);

            Bitmap cached = thumbnailCache.get(key);
            if (cached != null && !cached.isRecycled()) {
                image.setImageBitmap(cached);
            } else {
                ImageView target = image;
                thumbnailExecutor.execute(() -> {
                    Bitmap thumb = null;
                    try {
                        thumb = getContentResolver().loadThumbnail(
                                uri, new Size(360, 360), null);
                    } catch (IOException | SecurityException exception) {
                        android.util.Log.w("CameraAI02Gallery",
                                "Thumbnail unavailable: " + uri, exception);
                    }

                    if (thumb != null) {
                        thumbnailCache.put(key, thumb);
                    }
                    Bitmap loaded = thumb;
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()
                                && key.equals(target.getTag()) && loaded != null) {
                            target.setImageBitmap(loaded);
                        }
                    });
                });
            }
            return image;
        }
    }

    @Override
    protected void onDestroy() {
        if (viewerImage != null) {
            viewerImage.setImageDrawable(null);
        }
        thumbnailCache.evictAll();
        thumbnailExecutor.shutdownNow();
        super.onDestroy();
    }
}
