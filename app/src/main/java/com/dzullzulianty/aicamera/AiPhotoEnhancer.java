package com.dzullzulianty.aicamera;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;

import androidx.exifinterface.media.ExifInterface;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;

import org.tensorflow.lite.DataType;
import org.tensorflow.lite.Interpreter;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Offline image enhancement with face identity protection.
 *
 * Real-ESRGAN reconstructs detail outside detected face regions. Face pixels
 * are restored from the camera image after AI processing, using only a
 * high-quality resize and feathered mask. This avoids AI face reshaping,
 * skin replacement, eye enlargement, or identity reconstruction.
 */
public final class AiPhotoEnhancer implements AutoCloseable {

    private static final String MODEL_NAME = "real_esrgan_x4v3.tflite";
    private static final int INPUT_SIZE = 128;
    private static final int OUTPUT_SIZE = 512;
    private static final int SCALE = 4;
    private static final int CONTEXT = 16;
    private static final int CORE = INPUT_SIZE - (CONTEXT * 2);
    private static final int MAX_WORKING_LONG_EDGE = 960;
    private static final int MAX_DECODE_PIXELS = 4_000_000;
    private static final long FACE_DETECTION_TIMEOUT_SECONDS = 25L;

    private final Interpreter interpreter;
    private final FaceDetector faceDetector;
    private final ByteBuffer inputBuffer;
    private final ByteBuffer outputBuffer;
    private final FloatBuffer inputFloats;
    private final FloatBuffer outputFloats;

    public AiPhotoEnhancer(Context context) throws IOException {
        MappedByteBuffer modelBuffer = loadModel(context);

        Interpreter.Options options = new Interpreter.Options();
        options.setNumThreads(3);
        interpreter = new Interpreter(modelBuffer, options);

        int[] inputShape = interpreter.getInputTensor(0).shape();
        int[] outputShape = interpreter.getOutputTensor(0).shape();

        if (!Arrays.equals(inputShape, new int[]{1, INPUT_SIZE, INPUT_SIZE, 3})) {
            interpreter.close();
            throw new IOException("Bentuk input model tidak cocok: "
                    + Arrays.toString(inputShape));
        }
        if (!Arrays.equals(outputShape, new int[]{1, OUTPUT_SIZE, OUTPUT_SIZE, 3})) {
            interpreter.close();
            throw new IOException("Bentuk output model tidak cocok: "
                    + Arrays.toString(outputShape));
        }
        if (interpreter.getInputTensor(0).dataType() != DataType.FLOAT32
                || interpreter.getOutputTensor(0).dataType() != DataType.FLOAT32) {
            interpreter.close();
            throw new IOException("Model harus memakai tensor FLOAT32.");
        }

        FaceDetectorOptions faceOptions = new FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
                .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
                .setMinFaceSize(0.04f)
                .build();
        faceDetector = FaceDetection.getClient(faceOptions);

        inputBuffer = ByteBuffer.allocateDirect(
                INPUT_SIZE * INPUT_SIZE * 3 * Float.BYTES
        ).order(ByteOrder.nativeOrder());
        outputBuffer = ByteBuffer.allocateDirect(
                OUTPUT_SIZE * OUTPUT_SIZE * 3 * Float.BYTES
        ).order(ByteOrder.nativeOrder());

        inputFloats = inputBuffer.asFloatBuffer();
        outputFloats = outputBuffer.asFloatBuffer();
    }

    private static MappedByteBuffer loadModel(Context context) throws IOException {
        try (AssetFileDescriptor descriptor = context.getAssets().openFd(MODEL_NAME);
             FileInputStream input = new FileInputStream(descriptor.getFileDescriptor())) {
            FileChannel channel = input.getChannel();
            return channel.map(
                    FileChannel.MapMode.READ_ONLY,
                    descriptor.getStartOffset(),
                    descriptor.getDeclaredLength()
            );
        }
    }

    /**
     * Enhances a captured JPEG. The long edge is reconstructed to at most
     * 3840 pixels. Detected faces are restored from the original camera image.
     */
    public synchronized Bitmap enhance(File jpegFile) throws IOException {
        Bitmap source = null;
        Bitmap working = null;
        Bitmap result = null;

        try {
            source = decodeOriented(jpegFile);
            int sourceWidth = source.getWidth();
            int sourceHeight = source.getHeight();
            // Never enlarge a low-resolution original before enhancement.
            float scale = Math.min(1.0f, MAX_WORKING_LONG_EDGE
                    / (float) Math.max(sourceWidth, sourceHeight));

            int workingWidth = Math.max(1, Math.round(sourceWidth * scale));
            int workingHeight = Math.max(1, Math.round(sourceHeight * scale));

            working = Bitmap.createScaledBitmap(
                    source, workingWidth, workingHeight, true);

            // Face detection is bundled with the APK and runs fully offline.
            // If detection itself fails, stop AI enhancement so the caller can
            // safely save the unmodified original instead of risking a face change.
            List<Face> faces = detectFaces(working);

            int outputWidth = workingWidth * SCALE;
            int outputHeight = workingHeight * SCALE;
            result = Bitmap.createBitmap(
                    outputWidth, outputHeight, Bitmap.Config.ARGB_8888);

            Canvas canvas = new Canvas(result);
            Paint patchPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
            ColorMatrix colorMatrix = new ColorMatrix();
            colorMatrix.setSaturation(1.04f);
            patchPaint.setColorFilter(new ColorMatrixColorFilter(colorMatrix));

            int[] sourcePixels = new int[workingWidth * workingHeight];
            working.getPixels(sourcePixels, 0, workingWidth,
                    0, 0, workingWidth, workingHeight);

            int columns = (workingWidth + CORE - 1) / CORE;
            int rows = (workingHeight + CORE - 1) / CORE;

            for (int row = 0; row < rows; row++) {
                int startY = row * CORE;
                int validCoreHeight = Math.min(CORE, workingHeight - startY);

                for (int column = 0; column < columns; column++) {
                    int startX = column * CORE;
                    int validCoreWidth = Math.min(CORE, workingWidth - startX);

                    fillInputTile(sourcePixels, workingWidth, workingHeight,
                            startX, startY);

                    inputBuffer.position(0);
                    outputBuffer.clear();
                    interpreter.run(inputBuffer, outputBuffer);
                    outputFloats.position(0);

                    Bitmap patch = createCorePatch(validCoreWidth, validCoreHeight);
                    try {
                        canvas.drawBitmap(
                                patch,
                                startX * SCALE,
                                startY * SCALE,
                                patchPaint
                        );
                    } finally {
                        patch.recycle();
                    }
                }
            }

            // Blend back real camera pixels to preserve color and composition.
            patchPaint.setColorFilter(null);
            patchPaint.setAlpha(72); // 28% camera image, 72% AI reconstruction.
            canvas.drawBitmap(
                    working,
                    null,
                    new Rect(0, 0, outputWidth, outputHeight),
                    patchPaint
            );

            // Last operation: restore every detected face from the camera
            // image. The AI model never supplies pixels inside the protected
            // face region; only ordinary 4x bitmap resampling is used there.
            patchPaint.setAlpha(255);
            restoreDetectedFaces(canvas, source, workingWidth, workingHeight, faces);

            Bitmap completed = result;
            result = null;
            return completed;
        } catch (OutOfMemoryError error) {
            throw new IOException(
                    "Memori tidak cukup untuk meningkatkan foto; foto asli akan dipertahankan.",
                    error);
        } catch (RuntimeException exception) {
            throw new IOException("Inferensi AI gagal: " + exception.getMessage(), exception);
        } finally {
            if (working != null && working != source && !working.isRecycled()) {
                working.recycle();
            }
            if (source != null && !source.isRecycled()) {
                source.recycle();
            }
            if (result != null && !result.isRecycled()) {
                result.recycle();
            }
        }
    }

    private List<Face> detectFaces(Bitmap bitmap) throws IOException {
        try {
            InputImage image = InputImage.fromBitmap(bitmap, 0);
            return Tasks.await(
                    faceDetector.process(image),
                    FACE_DETECTION_TIMEOUT_SECONDS,
                    TimeUnit.SECONDS
            );
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Deteksi wajah dihentikan.", exception);
        } catch (Exception exception) {
            throw new IOException("Deteksi wajah offline gagal; foto asli akan dipertahankan.",
                    exception);
        }
    }

    private void restoreDetectedFaces(Canvas outputCanvas, Bitmap originalSource,
                                      int workingWidth, int workingHeight,
                                      List<Face> faces) {
        if (faces == null || faces.isEmpty()) {
            return;
        }

        Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        float sourceScaleX = originalSource.getWidth() / (float) workingWidth;
        float sourceScaleY = originalSource.getHeight() / (float) workingHeight;

        for (Face face : faces) {
            Rect bounds = face.getBoundingBox();
            if (bounds == null || bounds.width() < 2 || bounds.height() < 2) {
                continue;
            }

            // Add head/cheek margin around the detector box to protect the
            // full visible face and its immediate outline from reconstruction.
            int padX = Math.round(bounds.width() * 0.24f);
            int padTop = Math.round(bounds.height() * 0.34f);
            int padBottom = Math.round(bounds.height() * 0.22f);

            int left = clamp(bounds.left - padX, 0, workingWidth - 1);
            int top = clamp(bounds.top - padTop, 0, workingHeight - 1);
            int right = clamp(bounds.right + padX, left + 1, workingWidth);
            int bottom = clamp(bounds.bottom + padBottom, top + 1, workingHeight);

            // Map the detected box back to the full decoded camera image.
            // This retains more real facial pixels than enlarging the already
            // reduced 960px AI working copy.
            int sourceLeft = clamp((int) Math.floor(left * sourceScaleX),
                    0, originalSource.getWidth() - 1);
            int sourceTop = clamp((int) Math.floor(top * sourceScaleY),
                    0, originalSource.getHeight() - 1);
            int sourceRight = clamp((int) Math.ceil(right * sourceScaleX),
                    sourceLeft + 1, originalSource.getWidth());
            int sourceBottom = clamp((int) Math.ceil(bottom * sourceScaleY),
                    sourceTop + 1, originalSource.getHeight());

            int patchWidth = (right - left) * SCALE;
            int patchHeight = (bottom - top) * SCALE;

            Bitmap faceCrop = null;
            Bitmap facePatch = null;
            Bitmap mask = null;
            try {
                faceCrop = Bitmap.createBitmap(
                        originalSource,
                        sourceLeft,
                        sourceTop,
                        sourceRight - sourceLeft,
                        sourceBottom - sourceTop
                );
                facePatch = Bitmap.createScaledBitmap(
                        faceCrop, patchWidth, patchHeight, true);
                mask = createFeatherMask(patchWidth, patchHeight);

                Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                maskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
                new Canvas(facePatch).drawBitmap(mask, 0, 0, maskPaint);
                maskPaint.setXfermode(null);

                outputCanvas.drawBitmap(
                        facePatch, left * SCALE, top * SCALE, bitmapPaint);
            } finally {
                if (mask != null && !mask.isRecycled()) {
                    mask.recycle();
                }
                if (facePatch != null && facePatch != faceCrop && !facePatch.isRecycled()) {
                    facePatch.recycle();
                }
                if (faceCrop != null && !faceCrop.isRecycled()) {
                    faceCrop.recycle();
                }
            }
        }
    }

    private Bitmap createFeatherMask(int width, int height) {
        Bitmap mask = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8);
        Canvas canvas = new Canvas(mask);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.WHITE);

        float feather = Math.max(5f, Math.min(width, height) * 0.035f);
        float inset = feather * 1.5f;
        RectF shape = new RectF(
                inset,
                inset,
                Math.max(inset + 1f, width - inset),
                Math.max(inset + 1f, height - inset)
        );
        float radius = Math.min(width, height) * 0.10f;
        paint.setMaskFilter(new BlurMaskFilter(feather, BlurMaskFilter.Blur.NORMAL));
        canvas.drawRoundRect(shape, radius, radius, paint);
        paint.setMaskFilter(null);
        return mask;
    }

    private void fillInputTile(int[] sourcePixels, int imageWidth, int imageHeight,
                               int startX, int startY) {
        inputFloats.clear();

        for (int y = 0; y < INPUT_SIZE; y++) {
            int sourceY = clamp(startY + y - CONTEXT, 0, imageHeight - 1);
            int rowOffset = sourceY * imageWidth;

            for (int x = 0; x < INPUT_SIZE; x++) {
                int sourceX = clamp(startX + x - CONTEXT, 0, imageWidth - 1);
                int color = sourcePixels[rowOffset + sourceX];

                inputFloats.put(((color >> 16) & 0xFF) / 255.0f);
                inputFloats.put(((color >> 8) & 0xFF) / 255.0f);
                inputFloats.put((color & 0xFF) / 255.0f);
            }
        }
    }

    private Bitmap createCorePatch(int coreWidth, int coreHeight) {
        int patchWidth = coreWidth * SCALE;
        int patchHeight = coreHeight * SCALE;
        int[] pixels = new int[patchWidth * patchHeight];

        int modelStartX = CONTEXT * SCALE;
        int modelStartY = CONTEXT * SCALE;

        for (int y = 0; y < patchHeight; y++) {
            int modelY = modelStartY + y;
            for (int x = 0; x < patchWidth; x++) {
                int modelX = modelStartX + x;
                int index = (modelY * OUTPUT_SIZE + modelX) * 3;

                int red = toByte(outputFloats.get(index));
                int green = toByte(outputFloats.get(index + 1));
                int blue = toByte(outputFloats.get(index + 2));

                pixels[y * patchWidth + x] =
                        0xFF000000 | (red << 16) | (green << 8) | blue;
            }
        }

        return Bitmap.createBitmap(
                pixels, patchWidth, patchHeight, Bitmap.Config.ARGB_8888);
    }

    private static int toByte(float value) {
        if (Float.isNaN(value) || Float.isInfinite(value)) {
            return 0;
        }
        return clamp(Math.round(value * 255.0f), 0, 255);
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static Bitmap decodeOriented(File file) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("File foto tidak dapat dibaca.");
        }

        // Evaluate the current sample size. The old calculation checked the
        // next size but failed to apply it for common 8-12 MP sensor images.
        int sampleSize = ImageSizing.calculateInSampleSize(
                bounds.outWidth, bounds.outHeight, MAX_DECODE_PIXELS);

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sampleSize;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;

        Bitmap decoded = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        if (decoded == null) {
            throw new IOException("Dekode foto gagal.");
        }

        int orientation;
        try {
            ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
            );
        } catch (Exception ignored) {
            orientation = ExifInterface.ORIENTATION_NORMAL;
        }

        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                matrix.setScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                matrix.setRotate(180f);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                matrix.setScale(1f, -1f);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                matrix.setRotate(90f);
                matrix.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_90:
                matrix.setRotate(90f);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                matrix.setRotate(-90f);
                matrix.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                matrix.setRotate(270f);
                break;
            default:
                return decoded;
        }

        Bitmap oriented = Bitmap.createBitmap(
                decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), matrix, true);
        if (oriented != decoded) {
            decoded.recycle();
        }
        return oriented;
    }

    @Override
    public void close() {
        faceDetector.close();
        interpreter.close();
    }
}
