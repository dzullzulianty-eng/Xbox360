package com.dzullzulianty.aicamera;

/** Pure-Java image sizing helpers, separated so decode limits can be unit tested. */
public final class ImageSizing {

    private ImageSizing() {
    }

    /** Returns the smallest power-of-two sample size that fits maxPixels. */
    public static int calculateInSampleSize(int width, int height, long maxPixels) {
        if (width <= 0 || height <= 0 || maxPixels <= 0) {
            throw new IllegalArgumentException("Image dimensions and pixel budget must be positive.");
        }

        int sampleSize = 1;
        while (true) {
            long sampledWidth = Math.max(1, width / sampleSize);
            long sampledHeight = Math.max(1, height / sampleSize);
            if (sampledWidth * sampledHeight <= maxPixels) {
                return sampleSize;
            }
            if (sampleSize >= (1 << 30)) {
                return sampleSize;
            }
            sampleSize <<= 1;
        }
    }
}
