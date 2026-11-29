// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.gpu;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CpuImageProcessorBlurTest {
    private final CpuImageProcessor processor = new CpuImageProcessor();

    @Test
    void allRadiiMatchDirectNeighborhoodsAcrossEdgeShapes() {
        int[] dimensions = {1, 2, 3, 4, 7, 8, 9, 17, 33};
        Random random = new Random(0x5B17A4L);
        int cases = 0;
        for (int width : dimensions) {
            for (int height : dimensions) {
                byte[] pixels = new byte[width * height * 4];
                random.nextBytes(pixels);
                for (int radius = 0; radius <= 8; radius++) {
                    assertBlur(pixels, width, height, radius, Math.max(1, radius));
                    cases++;
                }
            }
        }
        assertEquals(729, cases);
    }

    @Test
    void patternedFramesRetainRepeatedEdgesAndAlpha() {
        int[][] shapes = {{1, 1}, {1, 19}, {19, 1}, {2, 2}, {3, 5}, {17, 9}};
        int cases = 0;
        for (int[] shape : shapes) {
            int width = shape[0], height = shape[1];
            for (int pattern = 0; pattern < 6; pattern++) {
                byte[] pixels = pattern(width, height, pattern);
                for (int radius = 1; radius <= 8; radius++) {
                    assertBlur(pixels, width, height, radius, radius);
                    cases++;
                }
            }
        }
        assertEquals(288, cases);
    }

    @Test
    void seededRandomImagesMatchIndependentLongSumOracle() {
        Random random = new Random(0xC01D5EEDL);
        int cases = 0;
        for (int image = 0; image < 200; image++) {
            int width = random.nextInt(41) + 1;
            int height = random.nextInt(41) + 1;
            byte[] pixels = new byte[width * height * 4];
            random.nextBytes(pixels);
            for (int radius = 1; radius <= 8; radius++) {
                assertBlur(pixels, width, height, radius, radius);
                cases++;
            }
        }
        assertEquals(1600, cases);
    }

    @Test
    void finiteParameterRoundingAndClampingRemainExact() {
        float[] requested = {-Float.MAX_VALUE, -9f, -1f, -0.5f, -0f, 0f,
                0.49f, 0.5f, 1f, 1.49f, 1.5f, 2.49f, 2.5f,
                6.5f, 7.49f, 7.5f, 8f, 8.5f, 9f, Float.MAX_VALUE};
        int[] effective = {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 2, 2, 3,
                7, 7, 8, 8, 8, 8, 8};
        byte[] pixels = pattern(11, 7, 5);
        for (int i = 0; i < requested.length; i++) {
            assertBlur(pixels, 11, 7, requested[i], effective[i]);
        }
    }

    @Test
    void averagesOnlyAfterBothDimensions() {
        byte[] pixels = {0, 0, 0, 0, 1, 1, 1, 1,
                2, 2, 2, 2, 3, 3, 3, 3};
        RgbaFrame result = processor.process(new RgbaFrame(2, 2, pixels),
                PixelOperation.BOX_BLUR, PixelParameters.blurRadius(1));
        // At the upper-left corner, the 3x3 clamped sum is 9; rounding each
        // one-dimensional pass would incorrectly produce zero instead of one.
        assertArrayEquals(new byte[]{1, 1, 1, 1, 1, 1, 1, 1,
                1, 1, 1, 1, 2, 2, 2, 2}, result.pixels());
    }

    @Test
    void outputsAreFreshAndRepeatedCallsRetainNoMutableWindow() {
        byte[] pixels = pattern(9, 5, 5);
        byte[] original = pixels.clone();
        RgbaFrame input = new RgbaFrame(9, 5, pixels);
        RgbaFrame first = processor.process(input, PixelOperation.BOX_BLUR,
                PixelParameters.blurRadius(4));
        processor.process(new RgbaFrame(1, 1, new byte[]{5, 6, 7, 8}),
                PixelOperation.BOX_BLUR, PixelParameters.blurRadius(8));
        RgbaFrame second = processor.process(input, PixelOperation.BOX_BLUR,
                PixelParameters.blurRadius(4));
        assertNotSame(input, first);
        assertNotSame(first, second);
        assertArrayEquals(first.pixels(), second.pixels());
        Arrays.fill(first.pixels(), (byte)0);
        Arrays.fill(pixels, (byte)0);
        assertArrayEquals(original, input.pixels());
        assertArrayEquals(reference(original, 9, 5, 4), second.pixels());
    }

    @Test
    void independentConcurrentCallsKeepTheirOwnColumnSums() throws Exception {
        ArrayList<Callable<Void>> calls = new ArrayList<>();
        for (int i = 0; i < 32; i++) {
            int width = 1 + i, height = 33 - i, radius = 1 + i % 8;
            calls.add(() -> {
                byte[] pixels = pattern(width, height, 5);
                assertBlur(pixels, width, height, radius, radius);
                return null;
            });
        }
        try (var executor = Executors.newFixedThreadPool(4)) {
            for (var result : executor.invokeAll(calls)) {
                result.get();
            }
        }
    }

    @Test
    void nullContractsAndUnusedParametersRemainUnchanged() {
        RgbaFrame input = new RgbaFrame(1, 1, new byte[]{1, 2, 3, 4});
        assertThrows(NullPointerException.class,
                () -> processor.process(null, PixelOperation.BOX_BLUR, PixelParameters.none()));
        assertThrows(NullPointerException.class,
                () -> processor.process(input, null, PixelParameters.none()));
        assertThrows(NullPointerException.class,
                () -> processor.process(input, PixelOperation.BOX_BLUR, null));
        assertArrayEquals(input.pixels(), processor.process(input, PixelOperation.COPY, null).pixels());
    }

    @Test
    void nonFiniteParametersStillFailAtTheirExistingBoundary() {
        for (float value : new float[]{Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> new PixelParameters(value, 0, 0, 0));
        }
    }

    private void assertBlur(byte[] pixels, int width, int height, float requested, int radius) {
        byte[] untouched = pixels.clone();
        RgbaFrame input = new RgbaFrame(width, height, pixels);
        RgbaFrame actual = processor.process(input, PixelOperation.BOX_BLUR,
                new PixelParameters(requested, 0, 0, 0));
        assertEquals(width, actual.width());
        assertEquals(height, actual.height());
        assertArrayEquals(reference(pixels, width, height, radius), actual.pixels(),
                () -> width + "x" + height + " requested=" + requested + " effective=" + radius);
        assertArrayEquals(untouched, pixels);
        assertArrayEquals(untouched, input.pixels());
    }

    /** Direct independent specification: enumerate every clamped neighbor. */
    private static byte[] reference(byte[] pixels, int width, int height, int radius) {
        byte[] expected = new byte[pixels.length];
        for (int row = 0; row < height; row++) {
            for (int column = 0; column < width; column++) {
                long[] totals = new long[4];
                int samples = 0;
                for (int sampleRow = row - radius; sampleRow <= row + radius; sampleRow++) {
                    int y = sampleRow < 0 ? 0 : sampleRow >= height ? height - 1 : sampleRow;
                    for (int sampleColumn = column - radius; sampleColumn <= column + radius; sampleColumn++) {
                        int x = sampleColumn < 0 ? 0 : sampleColumn >= width ? width - 1 : sampleColumn;
                        int index = 4 * (y * width + x);
                        for (int channel = 0; channel < 4; channel++) {
                            totals[channel] += Byte.toUnsignedInt(pixels[index + channel]);
                        }
                        samples++;
                    }
                }
                for (int channel = 0; channel < 4; channel++) {
                    expected[4 * (row * width + column) + channel] = (byte)(totals[channel] / samples);
                }
            }
        }
        return expected;
    }

    private static byte[] pattern(int width, int height, int pattern) {
        byte[] pixels = new byte[width * height * 4];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int index = 4 * (y * width + x);
                for (int channel = 0; channel < 4; channel++) {
                    int value = switch (pattern) {
                        case 0 -> 0;
                        case 1 -> 255;
                        case 2 -> x == 0 && y == 0 ? 255 : 0;
                        case 3 -> x == width - 1 && y == height - 1 ? 255 : 0;
                        case 4 -> ((x + y + channel) & 1) == 0 ? 255 : 0;
                        default -> (x * 17 + y * 31 + channel * 53) & 255;
                    };
                    pixels[index + channel] = (byte)value;
                }
            }
        }
        return pixels;
    }
}
