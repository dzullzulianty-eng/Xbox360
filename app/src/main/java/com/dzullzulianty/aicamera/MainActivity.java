package com.dzullzulianty.aicamera;

import android.Manifest;
import android.content.ContentValues;
import android.database.Cursor;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.provider.MediaStore;
import android.view.Gravity;
import android.widget.HorizontalScrollView;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.MeteringPoint;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.EnumMap;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class MainActivity extends ComponentActivity {

    private static final int REQUEST_CAMERA = 1001;

    private PreviewView previewView;
    private TextView statusText;
    private TextView flashButton;
    private TextView aiButton;
    private TextView captureButton;
    private PhotoEffects.Profile selectedPhotoEffect = PhotoEffects.Profile.NATURAL;
    private final EnumMap<PhotoEffects.Profile, TextView> effectButtons =
            new EnumMap<>(PhotoEffects.Profile.class);

    private ProcessCameraProvider cameraProvider;
    private Camera camera;
    private ImageCapture imageCapture;
    private CameraSelector cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA;
    private final ExecutorService cameraExecutor = Executors.newSingleThreadExecutor();

    private int flashMode = ImageCapture.FLASH_MODE_AUTO;
    private boolean isCapturing = false;
    private boolean usingFrontCamera = false;
    private boolean aiEnabled = true;
    private AiPhotoEnhancer aiEnhancer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        selectedPhotoEffect = PhotoEffects.Profile.fromName(
                getSharedPreferences("camera_ai02", MODE_PRIVATE)
                        .getString("photo_effect", PhotoEffects.Profile.NATURAL.name()));
        buildCameraUi();
        cameraExecutor.execute(this::recoverPendingCaptures);

        if (hasCameraPermission()) {
            startCameraProvider();
        } else {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQUEST_CAMERA);
        }
    }

    private void buildCameraUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        previewView = new PreviewView(this);
        previewView.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        previewView.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        root.addView(previewView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        LinearLayout overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setPadding(dp(16), dp(30), dp(16), dp(22));
        root.addView(overlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout brandGroup = new LinearLayout(this);
        brandGroup.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("CAMERA AI02");
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setLetterSpacing(0.08f);
        brandGroup.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("DIGITAL PHOTO  ·  OFFLINE AI");
        subtitle.setTextColor(0xFFD0D0D0);
        subtitle.setTextSize(9);
        subtitle.setLetterSpacing(0.10f);
        brandGroup.addView(subtitle);

        topBar.addView(brandGroup, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        topBar.addView(makePill("PHOTO  ·  AUTO"));
        overlay.addView(topBar);

        statusText = new TextView(this);
        statusText.setText("AUTO FOCUS  ·  SIAP MEMOTRET");
        statusText.setTextColor(Color.WHITE);
        statusText.setTextSize(10);
        statusText.setLetterSpacing(0.08f);
        statusText.setShadowLayer(6f, 0f, 1f, Color.BLACK);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        statusParams.topMargin = dp(12);
        overlay.addView(statusText, statusParams);

        View spacer = new View(this);
        overlay.addView(spacer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView tapHint = new TextView(this);
        tapHint.setText("KETUK LAYAR UNTUK FOKUS  ·  AUTO EXPOSURE");
        tapHint.setTextColor(Color.WHITE);
        tapHint.setTextSize(10);
        tapHint.setGravity(Gravity.CENTER);
        tapHint.setLetterSpacing(0.04f);
        tapHint.setShadowLayer(6f, 0f, 1f, Color.BLACK);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        hintParams.bottomMargin = dp(14);
        overlay.addView(tapHint, hintParams);

        LinearLayout settingsRow = new LinearLayout(this);
        settingsRow.setOrientation(LinearLayout.HORIZONTAL);
        settingsRow.setGravity(Gravity.CENTER);
        settingsRow.setPadding(0, dp(4), 0, dp(8));

        flashButton = makePill("FLASH AUTO");
        settingsRow.addView(flashButton, controlWeight());
        flashButton.setOnClickListener(v -> cycleFlashMode());

        aiButton = makePill("AI DETAIL ON");
        settingsRow.addView(aiButton, controlWeight());
        aiButton.setOnClickListener(v -> toggleAiEnhancement());
        overlay.addView(settingsRow);

        LinearLayout effectPanel = new LinearLayout(this);
        effectPanel.setOrientation(LinearLayout.VERTICAL);
        effectPanel.setPadding(0, dp(2), 0, dp(8));

        TextView effectHeading = new TextView(this);
        effectHeading.setText("EFEK DIGITAL  ·  PROFIL WARNA");
        effectHeading.setTextColor(0xFFE2E8EF);
        effectHeading.setTextSize(9);
        effectHeading.setLetterSpacing(0.10f);
        LinearLayout.LayoutParams effectHeadingParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        effectHeadingParams.bottomMargin = dp(6);
        effectPanel.addView(effectHeading, effectHeadingParams);

        HorizontalScrollView effectScroll = new HorizontalScrollView(this);
        effectScroll.setHorizontalScrollBarEnabled(false);
        effectScroll.setClipToPadding(false);
        effectScroll.setFillViewport(false);

        LinearLayout effectRow = new LinearLayout(this);
        effectRow.setOrientation(LinearLayout.HORIZONTAL);
        for (PhotoEffects.Profile profile : PhotoEffects.Profile.values()) {
            TextView chip = makePill(profile.label);
            LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(38));
            chipParams.rightMargin = dp(7);
            effectRow.addView(chip, chipParams);
            effectButtons.put(profile, chip);
            chip.setOnClickListener(v -> selectPhotoEffect(profile));
        }
        effectScroll.addView(effectRow, new HorizontalScrollView.LayoutParams(
                HorizontalScrollView.LayoutParams.WRAP_CONTENT,
                HorizontalScrollView.LayoutParams.WRAP_CONTENT));
        effectPanel.addView(effectScroll);
        overlay.addView(effectPanel);
        updateEffectButtons();

        LinearLayout shutterRow = new LinearLayout(this);
        shutterRow.setOrientation(LinearLayout.HORIZONTAL);
        shutterRow.setGravity(Gravity.CENTER);
        shutterRow.setPadding(0, dp(4), 0, dp(4));

        TextView galleryButton = makePill("GALERI");
        shutterRow.addView(galleryButton, controlWeight());
        galleryButton.setOnClickListener(v -> openGallery());

        captureButton = new TextView(this);
        captureButton.setText("●");
        captureButton.setTextColor(Color.WHITE);
        captureButton.setTextSize(34);
        captureButton.setGravity(Gravity.CENTER);
        GradientDrawable shutter = new GradientDrawable();
        shutter.setShape(GradientDrawable.OVAL);
        shutter.setColor(0x33000000);
        shutter.setStroke(dp(4), Color.WHITE);
        captureButton.setBackground(shutter);
        captureButton.setElevation(dp(5));
        LinearLayout.LayoutParams shutterParams = new LinearLayout.LayoutParams(dp(82), dp(82));
        shutterParams.leftMargin = dp(18);
        shutterParams.rightMargin = dp(18);
        shutterRow.addView(captureButton, shutterParams);
        captureButton.setOnClickListener(v -> capturePhoto());

        TextView switchButton = makePill("FLIP");
        shutterRow.addView(switchButton, controlWeight());
        switchButton.setOnClickListener(v -> toggleCamera());
        overlay.addView(shutterRow);

        TextView footer = new TextView(this);
        footer.setText("4X DETAIL  ·  WAJAH ASLI DIJAGA  ·  WARNA NATURAL");
        footer.setTextColor(0xFFE0E0E0);
        footer.setTextSize(9);
        footer.setGravity(Gravity.CENTER);
        footer.setLetterSpacing(0.06f);
        LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        footerParams.topMargin = dp(8);
        overlay.addView(footer, footerParams);

        setContentView(root);

        previewView.setOnTouchListener((view, event) -> {
            if (event.getAction() == MotionEvent.ACTION_UP) {
                focusAt(event.getX(), event.getY());
            }
            return true;
        });
    }

    private LinearLayout.LayoutParams controlWeight() {
        return new LinearLayout.LayoutParams(0, dp(44), 1f);
    }

    private TextView makePill(String label) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextColor(Color.WHITE);
        view.setTextSize(10);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable background = new GradientDrawable();
        background.setColor(0x99000000);
        background.setCornerRadius(dp(22));
        background.setStroke(dp(1), 0x66FFFFFF);
        view.setBackground(background);
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private boolean hasCameraPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void startCameraProvider() {
        statusText.setText("MEMUAT KAMERA...");
        com.google.common.util.concurrent.ListenableFuture<ProcessCameraProvider> future =
                ProcessCameraProvider.getInstance(this);

        future.addListener(() -> {
            try {
                cameraProvider = future.get();
                bindCameraUseCases();
            } catch (Exception exception) {
                showStatus("KAMERA TIDAK DAPAT DIBUKA");
                Toast.makeText(this, "Gagal membuka kamera: " + exception.getMessage(),
                        Toast.LENGTH_LONG).show();
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void bindCameraUseCases() {
        if (cameraProvider == null) {
            return;
        }

        try {
            if (!cameraProvider.hasCamera(cameraSelector)) {
                showStatus("KAMERA TIDAK TERSEDIA");
                return;
            }

            Preview preview = new Preview.Builder().build();
            preview.setSurfaceProvider(previewView.getSurfaceProvider());

            imageCapture = new ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setFlashMode(ImageCapture.FLASH_MODE_OFF)
                    .setJpegQuality(95)
                    .build();

            cameraProvider.unbindAll();
            camera = cameraProvider.bindToLifecycle(
                    this, cameraSelector, preview, imageCapture);

            // Check flash support on the camera that has actually been bound.
            boolean hasFlash = camera.getCameraInfo().hasFlashUnit();
            flashButton.setEnabled(hasFlash);
            if (hasFlash) {
                imageCapture.setFlashMode(flashMode);
                if (flashMode == ImageCapture.FLASH_MODE_AUTO) {
                    flashButton.setText("FLASH AUTO");
                } else if (flashMode == ImageCapture.FLASH_MODE_ON) {
                    flashButton.setText("FLASH ON");
                } else {
                    flashButton.setText("FLASH OFF");
                }
            } else {
                imageCapture.setFlashMode(ImageCapture.FLASH_MODE_OFF);
                flashButton.setText("FLASH N/A");
            }

            showStatus(aiEnabled ? "AI 4X ON  ·  WAJAH DIJAGA" : "AI DETAIL OFF  ·  CAMERA AUTO");
        } catch (Exception exception) {
            showStatus("KONFIGURASI KAMERA GAGAL");
            Toast.makeText(this, exception.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void focusAt(float x, float y) {
        if (camera == null) {
            return;
        }

        MeteringPoint point = previewView.getMeteringPointFactory().createPoint(x, y);
        FocusMeteringAction action = new FocusMeteringAction.Builder(point)
                .setAutoCancelDuration(4, TimeUnit.SECONDS)
                .build();

        camera.getCameraControl().startFocusAndMetering(action);
        showStatus("MENGATUR FOKUS...");
    }

    private void cycleFlashMode() {
        if (isCapturing) {
            Toast.makeText(this, "Tunggu proses foto selesai", Toast.LENGTH_SHORT).show();
            return;
        }
        if (camera == null || !camera.getCameraInfo().hasFlashUnit()) {
            Toast.makeText(this, "Flash tidak tersedia pada kamera ini",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (flashMode == ImageCapture.FLASH_MODE_AUTO) {
            flashMode = ImageCapture.FLASH_MODE_ON;
            flashButton.setText("FLASH ON");
        } else if (flashMode == ImageCapture.FLASH_MODE_ON) {
            flashMode = ImageCapture.FLASH_MODE_OFF;
            flashButton.setText("FLASH OFF");
        } else {
            flashMode = ImageCapture.FLASH_MODE_AUTO;
            flashButton.setText("FLASH AUTO");
        }

        if (imageCapture != null) {
            imageCapture.setFlashMode(flashMode);
        }
    }

    private void toggleCamera() {
        if (isCapturing) {
            Toast.makeText(this, "Tunggu proses foto selesai sebelum mengganti kamera",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (cameraProvider == null) {
            return;
        }

        CameraSelector nextSelector = usingFrontCamera
                ? CameraSelector.DEFAULT_BACK_CAMERA
                : CameraSelector.DEFAULT_FRONT_CAMERA;
        try {
            if (!cameraProvider.hasCamera(nextSelector)) {
                Toast.makeText(this, "Kamera tersebut tidak tersedia",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            usingFrontCamera = !usingFrontCamera;
            cameraSelector = nextSelector;
            bindCameraUseCases();
        } catch (Exception exception) {
            Toast.makeText(this, "Tidak dapat mengganti kamera: " + exception.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void selectPhotoEffect(PhotoEffects.Profile profile) {
        if (isCapturing) {
            Toast.makeText(this, "Tunggu proses foto selesai sebelum mengganti efek.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        selectedPhotoEffect = profile == null
                ? PhotoEffects.Profile.NATURAL : profile;
        getSharedPreferences("camera_ai02", MODE_PRIVATE)
                .edit()
                .putString("photo_effect", selectedPhotoEffect.name())
                .apply();
        updateEffectButtons();
        showStatus("EFEK FOTO: " + selectedPhotoEffect.label);
    }

    private void updateEffectButtons() {
        for (PhotoEffects.Profile profile : PhotoEffects.Profile.values()) {
            TextView chip = effectButtons.get(profile);
            if (chip == null) {
                continue;
            }
            boolean selected = profile == selectedPhotoEffect;
            GradientDrawable background = new GradientDrawable();
            background.setColor(selected ? 0xFF263B4A : 0xAA000000);
            background.setCornerRadius(dp(20));
            background.setStroke(dp(selected ? 2 : 1),
                    selected ? 0xFF9AD9FF : 0x66FFFFFF);
            chip.setBackground(background);
            chip.setTextColor(selected ? 0xFFFFFFFF : 0xFFD9E0E7);
            chip.setAlpha(selected ? 1.0f : 0.86f);
        }
    }

    private void toggleAiEnhancement() {
        if (isCapturing) {
            Toast.makeText(this, "Tunggu proses foto selesai",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        aiEnabled = !aiEnabled;
        aiButton.setText(aiEnabled ? "AI DETAIL ON" : "AI DETAIL OFF");
        showStatus(aiEnabled ? "AI 4X ON  ·  WAJAH DIJAGA" : "AI DETAIL OFF  ·  CAMERA AUTO");
    }

    private void capturePhoto() {
        if (imageCapture == null || isCapturing) {
            return;
        }

        isCapturing = true;
        captureButton.setEnabled(false);
        final boolean useAiForThisPhoto = aiEnabled;
        final PhotoEffects.Profile effectForThisPhoto = selectedPhotoEffect;

        String time = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)
                .format(new Date());
        File pendingDirectory = new File(getFilesDir(), "pending_photos");
        if (!pendingDirectory.exists() && !pendingDirectory.mkdirs()) {
            isCapturing = false;
            captureButton.setEnabled(true);
            Toast.makeText(this, "Penyimpanan sementara tidak dapat dibuat.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        File captureFile = new File(pendingDirectory, "capture_" + time + ".jpg");
        ImageCapture.OutputFileOptions outputOptions =
                new ImageCapture.OutputFileOptions.Builder(captureFile).build();

        showStatus(useAiForThisPhoto ? "MENGAMBIL FOTO  ·  AI ON" : "MENGAMBIL FOTO...");
        imageCapture.takePicture(outputOptions, cameraExecutor,
                new ImageCapture.OnImageSavedCallback() {
                    @Override
                    public void onImageSaved(
                            @androidx.annotation.NonNull ImageCapture.OutputFileResults output) {
                        processCapturedPhoto(captureFile, time, useAiForThisPhoto,
                                effectForThisPhoto);
                    }

                    @Override
                    public void onError(
                            @androidx.annotation.NonNull ImageCaptureException exception) {
                        captureFile.delete();
                        runOnUiThread(() -> {
                            isCapturing = false;
                            captureButton.setEnabled(true);
                            showStatus("FOTO GAGAL");
                            Toast.makeText(MainActivity.this,
                                    "Gagal mengambil foto: " + exception.getMessage(),
                                    Toast.LENGTH_LONG).show();
                        });
                    }
                });
    }

    private void processCapturedPhoto(File captureFile, String time, boolean useAi,
                                       PhotoEffects.Profile effect) {
        Bitmap processedBitmap = null;
        try {
            Uri savedUri;
            if (!useAi && effect == PhotoEffects.Profile.NATURAL) {
                // Natural + AI OFF means preserve the original JPEG byte-for-byte.
                // This avoids decoding/re-encoding a high-resolution photo unnecessarily.
                postStatus("MENYIMPAN FOTO ASLI...");
                savedUri = copyCaptureToGallery(
                        captureFile, "CameraAI02_NATURAL_" + time + ".jpg");
            } else {
                if (useAi) {
                    postStatus("MEMUAT MODEL AI OFFLINE...");
                    if (aiEnhancer == null) {
                        aiEnhancer = new AiPhotoEnhancer(getApplicationContext());
                    }
                    postStatus("AI MEMPERTAJAM DETAIL & WARNA 4X...");
                    processedBitmap = aiEnhancer.enhance(captureFile);
                } else {
                    postStatus("MENYIAPKAN FOTO ASLI...");
                    processedBitmap = PhotoEffects.decodeOriginal(captureFile);
                }

                postStatus("MENERAPKAN EFEK " + effect.label + "...");
                PhotoEffects.apply(processedBitmap, effect);

                postStatus("MENYIMPAN FOTO KE GALERI...");
                savedUri = saveBitmapToGallery(
                        processedBitmap,
                        "CameraAI02_" + effect.name() + "_" + time + ".jpg");
            }
            if (savedUri == null) {
                throw new IOException("Penyimpanan foto tidak menghasilkan alamat file.");
            }

            if (!captureFile.delete()) {
                Log.w("AICamera", "Saved photo but could not remove temporary capture.");
            }
            processedBitmap.recycle();
            processedBitmap = null;

            runOnUiThread(() -> {
                isCapturing = false;
                captureButton.setEnabled(true);
                showStatus("TERSIMPAN  ·  " + effect.label);
                Toast.makeText(MainActivity.this,
                        "Foto tersimpan · efek " + effect.label
                                + (useAi ? " · AI 4X" : " · tanpa AI"),
                        Toast.LENGTH_SHORT).show();
            });
        } catch (Exception exception) {
            if (processedBitmap != null && !processedBitmap.isRecycled()) {
                processedBitmap.recycle();
            }
            Log.e("AICamera", "Photo effects pipeline failed", exception);

            Uri fallbackUri = null;
            Bitmap fallbackBitmap = null;
            try {
                if (captureFile.exists() && captureFile.length() > 0) {
                    try {
                        // If AI or filter processing fails, try a normally decoded
                        // original with the selected color look before raw fallback.
                        fallbackBitmap = PhotoEffects.decodeOriginal(captureFile);
                        PhotoEffects.apply(fallbackBitmap, effect);
                        fallbackUri = saveBitmapToGallery(
                                fallbackBitmap,
                                "CameraAI02_OriginalFallback_" + effect.name()
                                        + "_" + time + ".jpg");
                    } catch (Exception filteredFallbackException) {
                        Log.e("AICamera", "Filtered original fallback failed",
                                filteredFallbackException);
                        fallbackUri = copyCaptureToGallery(
                                captureFile, "CameraAI02_Original_" + time + ".jpg");
                    }
                }
            } catch (Exception fallbackException) {
                Log.e("AICamera", "Could not save original fallback", fallbackException);
            } finally {
                if (fallbackBitmap != null && !fallbackBitmap.isRecycled()) {
                    fallbackBitmap.recycle();
                }
            }

            if (fallbackUri != null) {
                captureFile.delete();
            }
            Uri finalFallbackUri = fallbackUri;
            runOnUiThread(() -> {
                isCapturing = false;
                captureButton.setEnabled(true);
                showStatus(finalFallbackUri != null
                        ? "FOTO ASLI TERSIMPAN  ·  FALLBACK"
                        : "PEMROSESAN FOTO GAGAL");
                Toast.makeText(MainActivity.this,
                        finalFallbackUri != null
                                ? "Foto asli tetap tersimpan di galeri"
                                : "Foto belum tersimpan; salinan pemulihan dipertahankan",
                        Toast.LENGTH_LONG).show();
            });
        }
    }

    private Uri saveBitmapToGallery(Bitmap bitmap, String displayName) throws IOException {
        Uri uri = createPendingGalleryItem(displayName);
        try {
            // Close the output stream before clearing IS_PENDING. Some MediaStore
            // providers do not publish a file while its write stream is still open.
            try (OutputStream stream = getContentResolver().openOutputStream(uri, "w")) {
                if (stream == null || !bitmap.compress(Bitmap.CompressFormat.JPEG, 96, stream)) {
                    throw new IOException("Gagal menulis foto hasil AI.");
                }
                stream.flush();
            }
            publishPendingMediaStoreItem(uri);
            return uri;
        } catch (Exception exception) {
            getContentResolver().delete(uri, null, null);
            if (exception instanceof IOException) {
                throw (IOException) exception;
            }
            throw new IOException("Gagal menyimpan foto hasil AI.", exception);
        }
    }

    private Uri copyCaptureToGallery(File source, String displayName) throws IOException {
        Uri uri = createPendingGalleryItem(displayName);
        try {
            // Both streams are fully closed before the MediaStore row is published.
            try (InputStream input = new FileInputStream(source);
                 OutputStream output = getContentResolver().openOutputStream(uri, "w")) {
                if (output == null) {
                    throw new IOException("Tidak dapat membuka file tujuan di galeri.");
                }
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                }
                output.flush();
            }
            publishPendingMediaStoreItem(uri);
            return uri;
        } catch (Exception exception) {
            getContentResolver().delete(uri, null, null);
            if (exception instanceof IOException) {
                throw (IOException) exception;
            }
            throw new IOException("Gagal menyalin foto ke galeri.", exception);
        }
    }

    private Uri createPendingGalleryItem(String displayName) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, displayName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AI Camera");
        values.put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis());
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri uri = getContentResolver().insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            throw new IOException("Galeri menolak membuat file foto.");
        }
        return uri;
    }

    private void publishPendingMediaStoreItem(Uri uri) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.IS_PENDING, 0);
        int updated = getContentResolver().update(uri, values, null, null);
        if (updated <= 0) {
            throw new IOException("Foto tidak dapat dipublikasikan ke galeri.");
        }

        // Verify that the saved row is readable and no longer pending.
        try (Cursor cursor = getContentResolver().query(
                uri,
                new String[]{MediaStore.MediaColumns.IS_PENDING},
                null,
                null,
                null)) {
            if (cursor == null || !cursor.moveToFirst()
                    || cursor.getInt(0) != 0) {
                throw new IOException("Foto belum terlihat sebagai file selesai di galeri.");
            }
        }
    }

    private void recoverPendingCaptures() {
        File pendingDirectory = new File(getFilesDir(), "pending_photos");
        File[] pendingFiles = pendingDirectory.listFiles(
                (directory, name) -> name.toLowerCase(Locale.ROOT).endsWith(".jpg"));
        if (pendingFiles == null || pendingFiles.length == 0) {
            return;
        }

        for (File pendingFile : pendingFiles) {
            if (!pendingFile.isFile() || pendingFile.length() <= 0) {
                continue;
            }
            try {
                String recoveredName = "CameraAI02_Recovered_"
                        + pendingFile.getName().replace("capture_", "");
                copyCaptureToGallery(pendingFile, recoveredName);
                if (!pendingFile.delete()) {
                    Log.w("AICamera", "Recovered photo but could not remove temporary file: "
                            + pendingFile.getName());
                }
                postStatus("FOTO PEMULIHAN BERHASIL DISIMPAN");
            } catch (Exception exception) {
                // Keep the only remaining original copy for another retry on next launch.
                Log.e("AICamera", "Pending photo recovery failed: "
                        + pendingFile.getName(), exception);
                postStatus("ADA FOTO BELUM TERSIMPAN  ·  AKAN DICOBA LAGI");
            }
        }
    }

    private void postStatus(String message) {
        runOnUiThread(() -> showStatus(message));
    }

    private void openGallery() {
        if (isCapturing) {
            Toast.makeText(this, "Tunggu penyimpanan foto selesai sebelum membuka galeri.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        startActivity(new Intent(this, GalleryActivity.class));
    }

    private void showStatus(String message) {
        if (statusText != null) {
            statusText.setText(message);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_CAMERA) {
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startCameraProvider();
            } else {
                showStatus("IZIN KAMERA DIPERLUKAN");
                Toast.makeText(this, "Izinkan akses kamera untuk menggunakan aplikasi",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            cameraExecutor.execute(() -> {
                if (aiEnhancer != null) {
                    aiEnhancer.close();
                    aiEnhancer = null;
                }
            });
        } catch (Exception ignored) {
            // The executor may already be shutting down.
        }
        cameraExecutor.shutdown();
    }
}
