package com.dzullzulianty.aicamera;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;

import androidx.exifinterface.media.ExifInterface;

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

/**
 * On-device Real-ESRGAN image enhancement.
 *
 * The model is fixed at 128x128 RGB input and 512x512 RGB output.
 * Large photos are resized to a bounded working image, divided into
 * overlapping-context tiles, and reconstructed to a 4x output.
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

    private final Interpreter interpreter;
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
     * Enhances a captured JPEG. The result keeps the source aspect ratio and
     * has a 4x long-edge output (up to 3840 pixels on the long edge).
     */
    public synchronized Bitmap enhance(File jpegFile) throws IOException {
        Bitmap source = decodeOriented(jpegFile);
        Bitmap working = null;
        Bitmap result = null;

        try {
            int sourceWidth = source.getWidth();
            int sourceHeight = source.getHeight();
            float scale = MAX_WORKING_LONG_EDGE
                    / (float) Math.max(sourceWidth, sourceHeight);

            int workingWidth = Math.max(INPUT_SIZE,
                    Math.round(sourceWidth * scale));
            int workingHeight = Math.max(INPUT_SIZE,
                    Math.round(sourceHeight * scale));

            working = Bitmap.createScaledBitmap(
                    source, workingWidth, workingHeight, true);

            int outputWidth = workingWidth * SCALE;
            int outputHeight = workingHeight * SCALE;
            result = Bitmap.createBitmap(
                    outputWidth, outputHeight, Bitmap.Config.ARGB_8888);

            Canvas canvas = new Canvas(result);
            Paint patchPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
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

                    Bitmap patch = createCorePatch(
                            validCoreWidth, validCoreHeight);
                    canvas.drawBitmap(
                            patch,
                            startX * SCALE,
                            startY * SCALE,
                            patchPaint
                    );
                    patch.recycle();
                }
            }

            // Retain some real sensor texture and color to temper generated detail.
            Paint originalDetailPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
            originalDetailPaint.setAlpha(72); // 28% original, 72% AI reconstruction.
            canvas.drawBitmap(
                    source,
                    null,
                    new Rect(0, 0, outputWidth, outputHeight),
                    originalDetailPaint
            );

            Bitmap completed = result;
            result = null;
            return completed;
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

        int sampleSize = 1;
        while ((long) (bounds.outWidth / (sampleSize * 2))
                * (bounds.outHeight / (sampleSize * 2)) > MAX_DECODE_PIXELS) {
            sampleSize *= 2;
        }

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
        interpreter.close();
    }
}
