package com.dzullzulianty.aicamera;

import android.Manifest;
import android.content.ContentValues;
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

    private ProcessCameraProvider cameraProvider;
    private Camera camera;
    private ImageCapture imageCapture;
    private CameraSelector cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA;
    private final ExecutorService cameraExecutor = Executors.newSingleThreadExecutor();

    private int flashMode = ImageCapture.FLASH_MODE_AUTO;
    private Uri lastSavedUri;
    private boolean isCapturing = false;
    private boolean usingFrontCamera = false;
    private boolean aiEnabled = true;
    private AiPhotoEnhancer aiEnhancer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildCameraUi();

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
        overlay.setPadding(dp(18), dp(34), dp(18), dp(30));
        FrameLayout.LayoutParams overlayParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        );
        root.addView(overlay, overlayParams);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("AI CAMERA");
        title.setTextColor(Color.WHITE);
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        topBar.addView(title, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView mode = makePill("PHOTO  ·  AUTO");
        topBar.addView(mode);
        overlay.addView(topBar);

        statusText = new TextView(this);
        statusText.setText("AUTO FOCUS  ·  READY");
        statusText.setTextColor(Color.WHITE);
        statusText.setTextSize(11);
        statusText.setLetterSpacing(0.08f);
        statusText.setShadowLayer(5f, 0f, 1f, Color.BLACK);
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
        tapHint.setText("Ketuk objek untuk mengatur fokus");
        tapHint.setTextColor(Color.WHITE);
        tapHint.setTextSize(12);
        tapHint.setGravity(Gravity.CENTER);
        tapHint.setShadowLayer(5f, 0f, 1f, Color.BLACK);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        hintParams.bottomMargin = dp(18);
        overlay.addView(tapHint, hintParams);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        controls.setPadding(0, dp(8), 0, dp(8));

        flashButton = makePill("FLASH AUTO");
        controls.addView(flashButton, controlWeight());
        flashButton.setOnClickListener(v -> cycleFlashMode());

        aiButton = makePill("AI ON");
        controls.addView(aiButton, controlWeight());
        aiButton.setOnClickListener(v -> toggleAiEnhancement());

        captureButton = new TextView(this);
        captureButton.setText("●");
        captureButton.setTextColor(Color.WHITE);
        captureButton.setTextSize(28);
        captureButton.setGravity(Gravity.CENTER);
        GradientDrawable shutter = new GradientDrawable();
        shutter.setShape(GradientDrawable.OVAL);
        shutter.setColor(0x33000000);
        shutter.setStroke(dp(4), Color.WHITE);
        captureButton.setBackground(shutter);
        captureButton.setElevation(dp(4));
        LinearLayout.LayoutParams shutterParams = new LinearLayout.LayoutParams(dp(76), dp(76));
        shutterParams.leftMargin = dp(22);
        shutterParams.rightMargin = dp(22);
        controls.addView(captureButton, shutterParams);
        captureButton.setOnClickListener(v -> capturePhoto());

        TextView switchButton = makePill("FLIP");
        controls.addView(switchButton, controlWeight());
        switchButton.setOnClickListener(v -> toggleCamera());

        TextView galleryButton = makePill("GALERI");
        controls.addView(galleryButton, controlWeight());
        galleryButton.setOnClickListener(v -> openLastPhoto());

        overlay.addView(controls);

        TextView privacyHint = new TextView(this);
        privacyHint.setText("AI 4X  ·  WAJAH ASLI DIJAGA  ·  WARNA NATURAL");
        privacyHint.setTextColor(0xFFE0E0E0);
        privacyHint.setTextSize(9);
        privacyHint.setGravity(Gravity.CENTER);
        privacyHint.setLetterSpacing(0.07f);
        LinearLayout.LayoutParams privacyParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        privacyParams.topMargin = dp(8);
        overlay.addView(privacyHint, privacyParams);

        setContentView(root);

        previewView.setOnTouchListener((view, event) -> {
            if (event.getAction() == MotionEvent.ACTION_UP) {
                focusAt(event.getX(), event.getY());
                return true;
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

    private void toggleAiEnhancement() {
        if (isCapturing) {
            Toast.makeText(this, "Tunggu proses foto selesai",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        aiEnabled = !aiEnabled;
        aiButton.setText(aiEnabled ? "AI ON" : "AI OFF");
        showStatus(aiEnabled ? "AI 4X ON  ·  WAJAH DIJAGA" : "AI DETAIL OFF  ·  CAMERA AUTO");
    }

    private void capturePhoto() {
        if (imageCapture == null || isCapturing) {
            return;
        }

        isCapturing = true;
        captureButton.setEnabled(false);
        final boolean useAiForThisPhoto = aiEnabled;

        String time = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(new Date());
        File captureFile = new File(getCacheDir(), "capture_" + time + ".jpg");
        ImageCapture.OutputFileOptions outputOptions =
                new ImageCapture.OutputFileOptions.Builder(captureFile).build();

        showStatus(useAiForThisPhoto ? "MENGAMBIL FOTO  ·  AI ON" : "MENGAMBIL FOTO...");
        imageCapture.takePicture(outputOptions, cameraExecutor,
                new ImageCapture.OnImageSavedCallback() {
                    @Override
                    public void onImageSaved(
                            @androidx.annotation.NonNull ImageCapture.OutputFileResults output) {
                        processCapturedPhoto(captureFile, time, useAiForThisPhoto);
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

    private void processCapturedPhoto(File captureFile, String time, boolean useAi) {
        Bitmap enhancedBitmap = null;
        try {
            Uri savedUri;

            if (useAi) {
                postStatus("MEMUAT MODEL AI OFFLINE...");
                if (aiEnhancer == null) {
                    aiEnhancer = new AiPhotoEnhancer(getApplicationContext());
                }

                postStatus("AI MEMPERTAJAM DETAIL & WARNA 4X...");
                enhancedBitmap = aiEnhancer.enhance(captureFile);

                postStatus("MENYIMPAN FOTO HASIL AI...");
                savedUri = saveBitmapToGallery(
                        enhancedBitmap, "AICamera_AI_4X_" + time + ".jpg");
                enhancedBitmap.recycle();
                enhancedBitmap = null;
            } else {
                savedUri = copyCaptureToGallery(
                        captureFile, "AICamera_Original_" + time + ".jpg");
            }

            if (savedUri == null) {
                throw new IOException("Penyimpanan foto tidak menghasilkan alamat file.");
            }

            Uri completedUri = savedUri;
            captureFile.delete();
            runOnUiThread(() -> {
                lastSavedUri = completedUri;
                isCapturing = false;
                captureButton.setEnabled(true);
                showStatus(useAi ? "AI 4X SELESAI  ·  WAJAH DIJAGA" : "FOTO ASLI TERSIMPAN");
                Toast.makeText(MainActivity.this,
                        useAi ? "Foto AI 4X tersimpan · wajah asli dijaga"
                                : "Foto tersimpan di galeri",
                        Toast.LENGTH_SHORT).show();
            });
        } catch (Exception exception) {
            if (enhancedBitmap != null && !enhancedBitmap.isRecycled()) {
                enhancedBitmap.recycle();
            }
            Log.e("AICamera", "AI photo pipeline failed", exception);

            Uri fallbackUri = null;
            try {
                if (captureFile.exists() && captureFile.length() > 0) {
                    fallbackUri = copyCaptureToGallery(
                            captureFile, "AICamera_Original_Fallback_" + time + ".jpg");
                }
            } catch (Exception fallbackException) {
                Log.e("AICamera", "Could not save original fallback", fallbackException);
            }

            captureFile.delete();
            Uri finalFallbackUri = fallbackUri;
            runOnUiThread(() -> {
                if (finalFallbackUri != null) {
                    lastSavedUri = finalFallbackUri;
                }
                isCapturing = false;
                captureButton.setEnabled(true);
                showStatus(finalFallbackUri != null
                        ? "AI GAGAL  ·  FOTO ASLI DISIMPAN"
                        : "PEMROSESAN FOTO GAGAL");
                Toast.makeText(MainActivity.this,
                        finalFallbackUri != null
                                ? "AI tidak berhasil; foto asli tetap disimpan"
                                : "Foto gagal diproses dan tidak dapat disimpan",
                        Toast.LENGTH_LONG).show();
            });
        }
    }

    private Uri saveBitmapToGallery(Bitmap bitmap, String displayName) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, displayName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AI Camera");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri uri = getContentResolver().insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            throw new IOException("Galeri menolak membuat file foto.");
        }

        try (OutputStream stream = getContentResolver().openOutputStream(uri, "w")) {
            if (stream == null || !bitmap.compress(Bitmap.CompressFormat.JPEG, 96, stream)) {
                throw new IOException("Gagal menulis foto hasil AI.");
            }
            stream.flush();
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
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, displayName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AI Camera");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri uri = getContentResolver().insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            throw new IOException("Galeri menolak membuat file foto.");
        }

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

    private void publishPendingMediaStoreItem(Uri uri) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.IS_PENDING, 0);
        int updated = getContentResolver().update(uri, values, null, null);
        if (updated <= 0) {
            throw new IOException("Foto tidak dapat dipublikasikan ke galeri.");
        }
    }

    private void postStatus(String message) {
        runOnUiThread(() -> showStatus(message));
    }

    private void openLastPhoto() {
        Intent intent;
        if (lastSavedUri != null) {
            intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(lastSavedUri, "image/jpeg");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } else {
            intent = new Intent(Intent.ACTION_VIEW,
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
        }

        try {
            startActivity(intent);
        } catch (Exception exception) {
            Toast.makeText(this, "Aplikasi galeri tidak ditemukan",
                    Toast.LENGTH_SHORT).show();
        }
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
