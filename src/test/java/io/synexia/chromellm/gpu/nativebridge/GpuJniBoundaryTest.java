/*
 * SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
 * SPDX-License-Identifier: Apache-2.0
 */
package io.synexia.chromellm.gpu.nativebridge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.function.Executable;

import java.util.ArrayList;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;

/** Native boundary tests that require the built JNI library, but no OpenCL device. */
@EnabledIfSystemProperty(named = "chromellm.native.integration", matches = "true")
class GpuJniBoundaryTest {
    private static final String INPUT_LENGTH = "input RGBA buffer length does not match dimensions";
    private static final String BLEND_LENGTH = "blend RGBA buffer length does not match dimensions";
    private static final String POSITIVE_DIMENSIONS = "width and height must be positive";
    private static final String ARRAY_CAPACITY = "RGBA dimensions exceed Java array capacity";

    @Test
    void processRetainsNullAndLengthFailures() {
        for (byte[] input : new byte[][] {null, new byte[0], new byte[3], new byte[5]}) {
            state(INPUT_LENGTH, () -> JniGpu.process(0, 0, input, 1, 1, 0, 0, 0, 0));
        }
    }

    @Test
    void blendRetainsBothInputLengthFailures() {
        byte[] valid = new byte[4];
        for (byte[] invalid : new byte[][] {null, new byte[0], new byte[3], new byte[5]}) {
            state(BLEND_LENGTH, () -> JniGpu.blend(0, invalid, valid, 1, 1, 0.5f));
            state(BLEND_LENGTH, () -> JniGpu.blend(0, valid, invalid, 1, 1, 0.5f));
        }
    }

    @Test
    void nonPositiveDimensionsRetainErrorPrecedence() {
        byte[] pixel = new byte[4];
        int[] dimensions = {Integer.MIN_VALUE, -1, 0, 1, Integer.MAX_VALUE};
        for (int width : dimensions) {
            for (int height : dimensions) {
                if (width > 0 && height > 0) {
                    continue;
                }
                state(INPUT_LENGTH, () -> JniGpu.process(0, 0, pixel, width, height, 0, 0, 0, 0));
                state(BLEND_LENGTH, () -> JniGpu.blend(0, pixel, pixel, width, height, 0.5f));
                state(POSITIVE_DIMENSIONS, () -> JniGpu.generate(0, 0, width, height, 0, 0, 0, 0, 0));
            }
        }
    }

    @Test
    void oversizedPositiveDimensionsAreRejectedBeforeAllocation() {
        byte[] pixel = new byte[4];
        int[][] dimensions = {
                {536_870_912, 1}, {1, 536_870_912}, {Integer.MAX_VALUE, 1},
                {1, Integer.MAX_VALUE}, {Integer.MAX_VALUE, Integer.MAX_VALUE},
                {46_341, 46_341}, {32_768, 32_768}, {1_073_741_824, 2}
        };
        for (int[] shape : dimensions) {
            int width = shape[0];
            int height = shape[1];
            state(INPUT_LENGTH, () -> JniGpu.process(0, 0, pixel, width, height, 0, 0, 0, 0));
            state(BLEND_LENGTH, () -> JniGpu.blend(0, pixel, pixel, width, height, 0.5f));
            state(ARRAY_CAPACITY, () -> JniGpu.generate(0, 0, width, height, 0, 0, 0, 0, 0));
        }
    }

    @Test
    void representableDimensionsKeepProviderErrorBehavior() {
        for (int width = 1; width <= 13; width++) {
            for (int height = 1; height <= 11; height++) {
                int w = width;
                int h = height;
                byte[] image = new byte[w * h * 4];
                state("invalid gpu_process_rgba8 arguments",
                        () -> JniGpu.process(0, 0, image, w, h, 0, 0, 0, 0));
                state("invalid gpu_blend_rgba8 arguments",
                        () -> JniGpu.blend(0, image, image, w, h, 0.5f));
                state("invalid gpu_generate_rgba8 arguments",
                        () -> JniGpu.generate(0, 0, w, h, 0, 0, 0, 0, 0));
            }
        }
    }

    @Test
    void nullHandleMetadataAndDestroyRemainSupported() {
        assertFalse(JniGpu.hardwareAccelerated(0));
        assertEquals("", JniGpu.deviceName(0));
        JniGpu.destroy(0);
        JniGpu.destroy(0);
    }

    @Test
    void handledFailureDoesNotPoisonLaterNativeCalls() {
        for (int index = 0; index < 100; index++) {
            state(ARRAY_CAPACITY,
                    () -> JniGpu.generate(0, 0, Integer.MAX_VALUE, Integer.MAX_VALUE, 0, 0, 0, 0, 0));
            assertFalse(JniGpu.hardwareAccelerated(0));
            assertEquals("", JniGpu.deviceName(0));
        }
    }

    @Test
    void invalidCallsKeepExceptionsLocalToEachThread() throws Exception {
        var work = new ArrayList<Callable<Integer>>();
        for (int task = 0; task < 32; task++) {
            work.add(() -> {
                for (int call = 0; call < 16; call++) {
                    state(ARRAY_CAPACITY,
                            () -> JniGpu.generate(0, 0, Integer.MAX_VALUE, 2, 0, 0, 0, 0, 0));
                    assertEquals("", JniGpu.deviceName(0));
                }
                return 16;
            });
        }
        try (var executor = Executors.newFixedThreadPool(4)) {
            int calls = 0;
            for (var result : executor.invokeAll(work)) {
                calls += result.get();
            }
            assertEquals(512, calls);
        }
    }

    private static void state(String message, Executable operation) {
        assertEquals(message, assertThrowsExactly(IllegalStateException.class, operation).getMessage());
    }
}
