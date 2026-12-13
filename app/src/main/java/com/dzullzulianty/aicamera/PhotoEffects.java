package com.dzullzulianty.aicamera;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;

import androidx.exifinterface.media.ExifInterface;

import java.io.File;
import java.io.IOException;

/**
 * Lightweight digital-camera color profiles and restrained edge detail.
 *
 * Processing is performed in place using four scanlines, avoiding a full-size
 * second bitmap or a full-frame pixel array on memory-constrained phones.
 */
public final class PhotoEffects {

    private static final long MAX_ORIGINAL_EFFECT_PIXELS = 16_000_000L;
    private static final int EDGE_THRESHOLD = 4;

    public enum Profile {
        NATURAL("NATURAL", 1.04f, 1.035f, 0f, 0f, 0f, 0.12f),
        VIVID("VIVID", 1.22f, 1.055f, 0f, 0f, 0f, 0.14f),
        PORTRAIT("PORTRAIT", 0.96f, 1.02f, 2f, 2f, 0f, 0.07f),
        WARM("WARM", 1.07f, 1.035f, 1f, 5f, 0f, 0.11f),
        COOL("COOL", 1.06f, 1.035f, 0f, -5f, 0f, 0.11f),
        MONO("B&W", 0f, 1.07f, 0f, 0f, 0f, 0.10f);

        public final String label;
        final float saturation;
        final float contrast;
        final float exposure;
        final float warmth;
        final float greenShift;
        final float sharpness;

        Profile(String label, float saturation, float contrast,
                float exposure, float warmth, float greenShift, float sharpness) {
            this.label = label;
            this.saturation = saturation;
            this.contrast = contrast;
            this.exposure = exposure;
            this.warmth = warmth;
            this.greenShift = greenShift;
            this.sharpness = sharpness;
        }

        public static Profile fromName(String value) {
            if (value != null) {
                for (Profile profile : values()) {
                    if (profile.name().equalsIgnoreCase(value)) {
                        return profile;
                    }
                }
            }
            return NATURAL;
        }
    }

    private PhotoEffects() {
    }

    /**
     * Applies the selected profile and a subtle thresholded edge crispness pass.
     * The bitmap is mutated in place; the method never changes image geometry.
     */
    public static void apply(Bitmap bitmap, Profile profile) throws IOException {
        if (bitmap == null || bitmap.isRecycled()) {
            throw new IOException("Bitmap foto tidak tersedia untuk efek digital.");
        }
        Profile selected = profile == null ? Profile.NATURAL : profile;
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        if (width <= 0 || height <= 0) {
            throw new IOException("Ukuran foto tidak valid.");
        }

        // Keep only three source rows plus one output row in memory.
        int[] above = new int[width];
        int[] current = new int[width];
        int[] below = new int[width];
        int[] output = new int[width];

        bitmap.getPixels(current, 0, width, 0, 0, width, 1);
        if (height > 1) {
            bitmap.getPixels(below, 0, width, 0, 1, width, 1);
        } else {
            System.arraycopy(current, 0, below, 0, width);
        }
        System.arraycopy(current, 0, above, 0, width);

        for (int y = 0; y < height; y++) {
            transformRow(above, current, below, output, width, selected);
            bitmap.setPixels(output, 0, width, 0, y, width, 1);

            if (y + 1 >= height) {
                break;
            }

            int[] recycledRow = above;
            above = current;
            current = below;
            below = recycledRow;

            if (y + 2 < height) {
                bitmap.getPixels(below, 0, width, 0, y + 2, width, 1);
            } else {
                System.arraycopy(current, 0, below, 0, width);
            }
        }
    }

    private static void transformRow(int[] above, int[] current, int[] below,
                                     int[] output, int width, Profile profile) {
        for (int x = 0; x < width; x++) {
            int center = current[x];
            int left = current[Math.max(0, x - 1)];
            int right = current[Math.min(width - 1, x + 1)];
            int up = above[x];
            int down = below[x];

            float r = (center >>> 16) & 0xFF;
            float g = (center >>> 8) & 0xFF;
            float b = center & 0xFF;

            if (profile.sharpness > 0f) {
                float luma = luminance(r, g, b);
                float neighborLuma = (
                        luminance((left >>> 16) & 0xFF, (left >>> 8) & 0xFF, left & 0xFF)
                        + luminance((right >>> 16) & 0xFF, (right >>> 8) & 0xFF, right & 0xFF)
                        + luminance((up >>> 16) & 0xFF, (up >>> 8) & 0xFF, up & 0xFF)
                        + luminance((down >>> 16) & 0xFF, (down >>> 8) & 0xFF, down & 0xFF)
                ) * 0.25f;
                float edgeStrength = Math.abs(luma - neighborLuma);
                // Avoid sharpening flat areas and low-level sensor/JPEG noise.
                float thresholdFactor = clamp01((edgeStrength - EDGE_THRESHOLD) / 18f);
                float amount = profile.sharpness * thresholdFactor;
                if (amount > 0f) {
                    float blurR = (((left >>> 16) & 0xFF)
                            + ((right >>> 16) & 0xFF)
                            + ((up >>> 16) & 0xFF)
                            + ((down >>> 16) & 0xFF)) * 0.25f;
                    float blurG = (((left >>> 8) & 0xFF)
                            + ((right >>> 8) & 0xFF)
                            + ((up >>> 8) & 0xFF)
                            + ((down >>> 8) & 0xFF)) * 0.25f;
                    float blurB = ((left & 0xFF) + (right & 0xFF)
                            + (up & 0xFF) + (down & 0xFF)) * 0.25f;
                    r += (r - blurR) * amount;
                    g += (g - blurG) * amount;
                    b += (b - blurB) * amount;
                }
            }

            int alpha = (center >>> 24) & 0xFF;
            output[x] = transformColor(alpha, r, g, b, profile);
        }
    }

    /** Pure color transform exposed package-wide for deterministic unit tests. */
    static int transformColor(int alpha, float red, float green, float blue,
                              Profile profile) {
        Profile selected = profile == null ? Profile.NATURAL : profile;

        float luma = luminance(red, green, blue);
        red = luma + (red - luma) * selected.saturation;
        green = luma + (green - luma) * selected.saturation;
        blue = luma + (blue - luma) * selected.saturation;

        float midpoint = 127.5f;
        red = midpoint + (red - midpoint) * selected.contrast
                + selected.exposure + selected.warmth;
        green = midpoint + (green - midpoint) * selected.contrast
                + selected.exposure + selected.greenShift;
        blue = midpoint + (blue - midpoint) * selected.contrast
                + selected.exposure - selected.warmth;

        int r = clamp(Math.round(red), 0, 255);
        int g = clamp(Math.round(green), 0, 255);
        int b = clamp(Math.round(blue), 0, 255);
        return (clamp(alpha, 0, 255) << 24) | (r << 16) | (g << 8) | b;
    }

    /**
     * Decodes an original JPEG for non-AI filter mode. Typical 12 MP images stay
     * full resolution; unusually large images are bounded to protect app memory.
     */
    public static Bitmap decodeOriginal(File file) throws IOException {
        if (file == null || !file.isFile() || file.length() <= 0) {
            throw new IOException("File foto asli tidak ditemukan.");
        }

        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("File foto asli tidak dapat dibaca.");
        }

        int sample = ImageSizing.calculateInSampleSize(
                bounds.outWidth, bounds.outHeight, MAX_ORIGINAL_EFFECT_PIXELS);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inMutable = true;

        Bitmap decoded = null;
        try {
            decoded = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            if (decoded == null) {
                throw new IOException("Dekode foto asli gagal.");
            }
            int orientation = readOrientation(file);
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
        } catch (OutOfMemoryError error) {
            if (decoded != null && !decoded.isRecycled()) {
                decoded.recycle();
            }
            throw new IOException(
                    "Memori tidak cukup untuk efek pada foto asli; file asli tetap dipertahankan.",
                    error);
        } catch (RuntimeException exception) {
            if (decoded != null && !decoded.isRecycled()) {
                decoded.recycle();
            }
            throw new IOException("Gagal menyiapkan orientasi foto asli.", exception);
        }
    }

    private static int readOrientation(File file) {
        try {
            ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            return exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception ignored) {
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    private static float luminance(float r, float g, float b) {
        return 0.213f * r + 0.715f * g + 0.072f * b;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float clamp01(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
}
