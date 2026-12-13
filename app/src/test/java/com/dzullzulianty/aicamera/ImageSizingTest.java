package com.dzullzulianty.aicamera;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ImageSizingTest {

    private static final long FOUR_MEGAPIXELS = 4_000_000L;

    @Test
    public void keepsTypical1080pImageAtFullDecode() {
        assertEquals(1, ImageSizing.calculateInSampleSize(1920, 1080, FOUR_MEGAPIXELS));
    }

    @Test
    public void downsamplesTwelveMegapixelCameraPhoto() {
        assertEquals(2, ImageSizing.calculateInSampleSize(4000, 3000, FOUR_MEGAPIXELS));
    }

    @Test
    public void downsamplesHighResolutionSensorPhoto() {
        assertEquals(4, ImageSizing.calculateInSampleSize(8000, 6000, FOUR_MEGAPIXELS));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsInvalidDimensions() {
        ImageSizing.calculateInSampleSize(0, 3000, FOUR_MEGAPIXELS);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsInvalidPixelBudget() {
        ImageSizing.calculateInSampleSize(4000, 3000, 0);
    }
}
