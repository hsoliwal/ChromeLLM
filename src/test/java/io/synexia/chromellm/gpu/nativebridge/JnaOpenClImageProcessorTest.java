/*
 * SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
 * SPDX-License-Identifier: Apache-2.0
 */
package io.synexia.chromellm.gpu.nativebridge;

import com.sun.jna.Pointer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Construction must either transfer the native handle to the caller or release it. */
class JnaOpenClImageProcessorTest {
    @Test
    void successTransfersOwnershipAndPreservesMetadataOrder() {
        for (boolean fallback : new boolean[] {false, true}) {
            FakeLibrary library = new FakeLibrary();
            JnaOpenClImageProcessor processor = new JnaOpenClImageProcessor(library, fallback);
            assertEquals(List.of("create:" + (fallback ? 1 : 0), "name", "hardware"), library.calls);
            assertEquals("opencl-jna:fixture", processor.backendName());
            assertTrue(processor.hardwareAccelerated());
            assertEquals(0, library.destroys);
            processor.close();
            processor.close();
            assertEquals(1, library.destroys);
            assertSame(library.handle, library.destroyed);
            assertThrowsExactly(IllegalStateException.class, () -> processor.process(null, null, null));
            assertEquals(List.of("create:" + (fallback ? 1 : 0), "name", "hardware", "destroy"), library.calls);
        }
    }

    @Test
    void nullHandleRetainsInitializationFailureWithoutCleanup() {
        FakeLibrary library = new FakeLibrary();
        library.handle = null;
        IllegalStateException failure = assertThrowsExactly(IllegalStateException.class,
                () -> new JnaOpenClImageProcessor(library, true));
        assertEquals("OpenCL initialization failed: fixture initialization", failure.getMessage());
        assertEquals(List.of("create:1", "last-error"), library.calls);
        assertEquals(0, library.destroys);
    }

    @Test
    void createFailureNeverDestroysAnUnacquiredHandle() {
        for (Throwable failure : failures()) {
            FakeLibrary library = new FakeLibrary();
            library.failAt = "create";
            library.failure = failure;
            assertSame(failure, assertThrows(Throwable.class,
                    () -> new JnaOpenClImageProcessor(library, true)));
            assertEquals(List.of("create:1"), library.calls);
            assertEquals(0, library.destroys);
        }
    }

    @Test
    void eachMetadataFailureReleasesTheCreatedHandleOnce() {
        for (String stage : List.of("name", "hardware")) {
            for (Throwable failure : failures()) {
                FakeLibrary library = new FakeLibrary();
                library.failAt = stage;
                library.failure = failure;
                assertSame(failure, assertThrows(Throwable.class,
                        () -> new JnaOpenClImageProcessor(library, true)));
                assertEquals(1, library.destroys);
                assertSame(library.handle, library.destroyed);
                assertEquals(expectedFailureOrder(stage), library.calls);
                assertEquals(0, failure.getSuppressed().length);
            }
        }
    }

    @Test
    void cleanupFailureCannotReplaceTheMetadataFailure() {
        for (String stage : List.of("name", "hardware")) {
            for (Throwable cleanup : failures()) {
                for (Throwable failure : failures()) {
                    FakeLibrary library = new FakeLibrary();
                    library.failAt = stage;
                    library.failure = failure;
                    library.cleanupFailure = cleanup;
                    assertSame(failure, assertThrows(Throwable.class,
                            () -> new JnaOpenClImageProcessor(library, false)));
                    assertEquals(1, failure.getSuppressed().length);
                    assertSame(cleanup, failure.getSuppressed()[0]);
                    assertEquals(1, library.destroys);
                    assertSame(library.handle, library.destroyed);
                }
            }
        }
    }

    @Test
    void repeatedThrowableDoesNotCauseSelfSuppression() {
        for (String stage : List.of("name", "hardware")) {
            for (Throwable failure : failures()) {
                FakeLibrary library = new FakeLibrary();
                library.failAt = stage;
                library.failure = failure;
                library.cleanupFailure = failure;
                assertSame(failure, assertThrows(Throwable.class,
                        () -> new JnaOpenClImageProcessor(library, true)));
                assertEquals(1, library.destroys);
                assertEquals(0, failure.getSuppressed().length);
            }
        }
    }

    @Test
    void nullDeviceNameAndCpuMetadataRetainTheirExistingMeaning() {
        FakeLibrary library = new FakeLibrary();
        library.name = null;
        library.hardware = 0;
        try (JnaOpenClImageProcessor processor = new JnaOpenClImageProcessor(library, true)) {
            assertEquals("opencl-jna:null", processor.backendName());
            assertFalse(processor.hardwareAccelerated());
        }
        assertEquals(1, library.destroys);
    }

    @Test
    void nullLibraryRetainsNullFailure() {
        assertThrowsExactly(NullPointerException.class, () -> new JnaOpenClImageProcessor(null, true));
    }

    private static List<Throwable> failures() {
        return List.of(new IllegalStateException("metadata fixture"),
                new UnsatisfiedLinkError("metadata fixture"), new OutOfMemoryError("metadata fixture"));
    }

    private static List<String> expectedFailureOrder(String stage) {
        return stage.equals("name") ? List.of("create:1", "name", "destroy")
                : List.of("create:1", "name", "hardware", "destroy");
    }

    private static void fail(Throwable failure) {
        if (failure instanceof RuntimeException runtime) throw runtime;
        if (failure instanceof Error error) throw error;
    }

    private static final class FakeLibrary implements NativeGpuLibrary {
        private final List<String> calls = new ArrayList<>();
        private Pointer handle = Pointer.createConstant(73);
        private Pointer destroyed;
        private String name = "fixture";
        private int hardware = 1;
        private String failAt;
        private Throwable failure;
        private Throwable cleanupFailure;
        private int destroys;

        @Override public Pointer gpu_create(int fallback) {
            calls.add("create:" + fallback);
            if ("create".equals(failAt)) fail(failure);
            return handle;
        }

        @Override public String gpu_device_name(Pointer value) {
            assertSame(handle, value);
            calls.add("name");
            if ("name".equals(failAt)) fail(failure);
            return name;
        }

        @Override public int gpu_hardware_accelerated(Pointer value) {
            assertSame(handle, value);
            calls.add("hardware");
            if ("hardware".equals(failAt)) fail(failure);
            return hardware;
        }

        @Override public void gpu_destroy(Pointer value) {
            calls.add("destroy");
            destroys++;
            destroyed = value;
            fail(cleanupFailure);
        }

        @Override public String gpu_last_error() {
            calls.add("last-error");
            return "fixture initialization";
        }

        @Override public int gpu_process_rgba8(Pointer h, int op, byte[] in, byte[] out,
                int w, int height, float p0, float p1, float p2, float p3) {
            throw new AssertionError("unexpected processing");
        }

        @Override public int gpu_blend_rgba8(Pointer h, byte[] base, byte[] overlay, byte[] output,
                int w, int height, float opacity) {
            throw new AssertionError("unexpected blending");
        }

        @Override public int gpu_generate_rgba8(Pointer h, int generator, byte[] output,
                int w, int height, long seed, float p0, float p1, float p2, float p3) {
            throw new AssertionError("unexpected generation");
        }
    }
}

