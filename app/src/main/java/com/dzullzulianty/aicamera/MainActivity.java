package com.dzullzulianty.aicamera;

import android.Manifest;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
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
        privacyHint.setText("PEMROSESAN LOKAL  ·  TANPA SERVER");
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
                    .setFlashMode(flashMode)
                    .setJpegQuality(95)
                    .build();

            cameraProvider.unbindAll();
            camera = cameraProvider.bindToLifecycle(
                    this, cameraSelector, preview, imageCapture);

            showStatus("AUTO FOCUS  ·  AUTO EXPOSURE");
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

    private void capturePhoto() {
        if (imageCapture == null || isCapturing) {
            return;
        }

        isCapturing = true;
        captureButton.setEnabled(false);
        showStatus("MENGAMBIL FOTO...");

        String time = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(new Date());
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, "AICamera_" + time + ".jpg");
        values.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AI Camera");

        ImageCapture.OutputFileOptions outputOptions =
                new ImageCapture.OutputFileOptions.Builder(
                        getContentResolver(),
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        values
                ).build();

        imageCapture.takePicture(outputOptions, cameraExecutor,
                new ImageCapture.OnImageSavedCallback() {
                    @Override
                    public void onImageSaved(
                            @androidx.annotation.NonNull ImageCapture.OutputFileResults output) {
                        lastSavedUri = output.getSavedUri();
                        runOnUiThread(() -> {
                            isCapturing = false;
                            captureButton.setEnabled(true);
                            showStatus("FOTO TERSIMPAN  ·  SIAP");
                            Toast.makeText(MainActivity.this, "Foto tersimpan di galeri",
                                    Toast.LENGTH_SHORT).show();
                        });
                    }

                    @Override
                    public void onError(
                            @androidx.annotation.NonNull ImageCaptureException exception) {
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
        cameraExecutor.shutdown();
    }
}
