package com.dzullzulianty.aicamera;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class PhotoEffectsTest {

    @Test
    public void monochromeProfileProducesNeutralGray() {
        int result = PhotoEffects.transformColor(
                255, 220, 90, 35, PhotoEffects.Profile.MONO);
        int red = (result >>> 16) & 0xFF;
        int green = (result >>> 8) & 0xFF;
        int blue = result & 0xFF;
        assertEquals(red, green);
        assertEquals(green, blue);
    }

    @Test
    public void vividProfileIncreasesColorSeparation() {
        int natural = PhotoEffects.transformColor(
                255, 190, 120, 75, PhotoEffects.Profile.NATURAL);
        int vivid = PhotoEffects.transformColor(
                255, 190, 120, 75, PhotoEffects.Profile.VIVID);

        int naturalSpread = channelSpread(natural);
        int vividSpread = channelSpread(vivid);
        assertTrue(vividSpread > naturalSpread);
    }

    @Test
    public void warmProfileRaisesRedRelativeToBlue() {
        int natural = PhotoEffects.transformColor(
                255, 150, 130, 110, PhotoEffects.Profile.NATURAL);
        int warm = PhotoEffects.transformColor(
                255, 150, 130, 110, PhotoEffects.Profile.WARM);

        assertTrue(((warm >>> 16) & 0xFF) - (warm & 0xFF)
                > ((natural >>> 16) & 0xFF) - (natural & 0xFF));
    }

    @Test
    public void colorTransformKeepsAlphaAndClampsChannels() {
        int result = PhotoEffects.transformColor(
                123, 255, 0, 255, PhotoEffects.Profile.VIVID);
        assertEquals(123, (result >>> 24) & 0xFF);
        assertTrue(((result >>> 16) & 0xFF) >= 0);
        assertTrue(((result >>> 16) & 0xFF) <= 255);
        assertTrue(((result >>> 8) & 0xFF) >= 0);
        assertTrue(((result >>> 8) & 0xFF) <= 255);
        assertTrue((result & 0xFF) >= 0);
        assertTrue((result & 0xFF) <= 255);
    }

    @Test
    public void unknownProfileSafelyFallsBackToNatural() {
        assertEquals(PhotoEffects.Profile.NATURAL,
                PhotoEffects.Profile.fromName("not-a-profile"));
        assertEquals(PhotoEffects.Profile.NATURAL,
                PhotoEffects.Profile.fromName(null));
    }

    @Test
    public void profileNamesAreCaseInsensitive() {
        assertEquals(PhotoEffects.Profile.PORTRAIT,
                PhotoEffects.Profile.fromName("portrait"));
    }

    @Test
    public void naturalProfileKeepsNeutralGrayNeutral() {
        int input = 0xFF808080;
        int output = PhotoEffects.transformColor(
                255, 128, 128, 128, PhotoEffects.Profile.NATURAL);
        assertNotEquals(0, output);
        int red = (output >>> 16) & 0xFF;
        int green = (output >>> 8) & 0xFF;
        int blue = output & 0xFF;
        assertEquals(red, green);
        assertEquals(green, blue);
    }

    private int channelSpread(int color) {
        int red = (color >>> 16) & 0xFF;
        int green = (color >>> 8) & 0xFF;
        int blue = color & 0xFF;
        int max = Math.max(red, Math.max(green, blue));
        int min = Math.min(red, Math.min(green, blue));
        return max - min;
    }
}
