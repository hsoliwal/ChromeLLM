/* SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
 * SPDX-License-Identifier: Apache-2.0 */
package io.synexia.chromellm.video.nativebridge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Constructor ownership through a separate, test-only JNI library and fresh JVM. */
@EnabledIfSystemProperty(named = "chromellm.native.integration", matches = "true")
class JniFfmpegConstructorTest {
    @Test
    void constructionTransfersOrReleasesNativeOwnership() throws Exception {
        String library = "chromellm_ffmpeg_constructor_fixture";
        Path fixture = Path.of(System.getProperty("chromellm.ffmpeg.constructor.fixture",
                Path.of("build", "test-fixtures", System.mapLibraryName(library)).toString())).toAbsolutePath();
        assertTrue(Files.isRegularFile(fixture),
                "Build CMake with BUILD_TESTING=ON, or set chromellm.ffmpeg.constructor.fixture: " + fixture);
        assertEquals(System.mapLibraryName(library), fixture.getFileName().toString(),
                "The fixture must retain its platform library filename");
        Path java = Path.of(System.getProperty("java.home"), "bin",
                File.separatorChar == '\\' ? "java.exe" : "java");
        Path testClasses = Path.of(Probe.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path productionClasses = Path.of(JniFfmpegFrameSource.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path output = Files.createTempFile("chromellm-ffmpeg-constructor-", ".log");
        Process process = null;
        try {
            process = new ProcessBuilder(java.toString(), "-XX:-UsePerfData", "-Xcheck:jni",
                    "-Djava.library.path=" + fixture.getParent(),
                    "-Dchromellm.ffmpeg.jni.library=" + library,
                    "-cp", testClasses + File.pathSeparator + productionClasses, Probe.class.getName())
                    .redirectErrorStream(true).redirectOutput(output.toFile()).start();
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "FFmpeg constructor probe timed out");
            String report = Files.readString(output, StandardCharsets.UTF_8);
            assertEquals(0, process.exitValue(), report);
            assertTrue(report.contains("504 checks, 0 failures, 128 cases"), report);
            assertFalse(report.contains("WARNING in native method"), report);
            assertFalse(report.contains("WARNING: JNI"), report);
            System.out.print(report);
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(10, TimeUnit.SECONDS);
            }
            Files.deleteIfExists(output);
        }
    }

    /** Controlled fixture protocol; this process never loads the real FFmpeg decoder library. */
    public static final class Probe {
        private static int checks;
        private static int failures;
        private static int cases;

        private Probe() { }

        private static native void configure(int failureStage, Throwable failure, Throwable cleanup,
                boolean cleanupBeforeDestroy, int width, int height, double fps,
                boolean zeroHandle, boolean nullVersion);
        private static native int[] counts();
        private static native int[] events();
        private static native void releaseResidual();

        public static void main(String[] args) throws Exception {
            System.loadLibrary(System.getProperty("chromellm.ffmpeg.jni.library"));
            successfulOwnership(false);
            successfulOwnership(true);
            admission();
            for (int stage = 2; stage <= 5; stage++) {
                for (int kind = 0; kind < 3; kind++) {
                    metadataFailure(stage, throwable(kind, "primary"), null, false);
                    for (int cleanupKind = 0; cleanupKind < 3; cleanupKind++) {
                        metadataFailure(stage, throwable(kind, "primary"),
                                throwable(cleanupKind, "cleanup"), false);
                        metadataFailure(stage, throwable(kind, "primary"),
                                throwable(cleanupKind, "cleanup"), true);
                    }
                    Throwable same = throwable(kind, "same");
                    metadataFailure(stage, same, same, false);
                    same = throwable(kind, "same-before-destroy");
                    metadataFailure(stage, same, same, true);
                }
            }
            for (int[] dimensions : new int[][] {{0, 24}, {-1, 24}, {32, 0}, {32, -1}, {0, 0}}) {
                invalidInfo(dimensions[0], dimensions[1], 5, "video dimensions must be positive");
            }
            for (double fps : new double[] {0, -1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
                invalidInfo(32, 24, fps, "framesPerSecond must be positive");
            }
            invalidInfo(0, 0, Double.NaN, "video dimensions must be positive");
            releaseResidual();
            System.out.println("FFmpeg constructor witness: " + checks + " checks, " + failures
                    + " failures, " + cases + " cases; real JNI, controlled native handles, no FFmpeg decoding");
            if (failures != 0) throw new AssertionError(failures + " constructor contract checks failed");
        }

        private static void successfulOwnership(boolean nullVersion) throws Exception {
            configure(0, null, null, false, 32, 24, 5, false, nullVersion);
            cases++;
            try {
                JniFfmpegFrameSource source = new JniFfmpegFrameSource(Path.of("fixture.mp4"));
                check(source.streamInfo().width() == 32 && source.streamInfo().height() == 24
                        && source.streamInfo().framesPerSecond() == 5, "success metadata");
                check(source.backendName().equals("ffmpeg-jni:" + (nullVersion ? "null" : "fixture")), "version value");
                expectCounts(1, 0, 0, 1, "caller owns successful handle");
                expectEvents(new int[] {1, 2, 3, 4, 5}, "successful metadata order");
                check(source.nextFrame() == null, "existing end of stream");
                source.seekMillis(-1);
                source.close();
                source.close();
                expectCounts(1, 1, 1, 0, "idempotent successful close");
                expectEvents(new int[] {1, 2, 3, 4, 5, 7, 8, 6}, "frame, seek and close order");
                Throwable frame = capture(source::nextFrame);
                Throwable seek = capture(() -> source.seekMillis(0));
                check(frame instanceof IllegalStateException && seek instanceof IllegalStateException,
                        "closed operations refuse before native dispatch");
                check(source.streamInfo().width() == 32, "metadata remains readable after close");
                expectEvents(new int[] {1, 2, 3, 4, 5, 7, 8, 6}, "no post-close native calls");
            } finally {
                releaseResidual();
            }
        }

        private static void admission() {
            configure(0, null, null, false, 32, 24, 5, false, false);
            cases++;
            Throwable nil = capture(() -> new JniFfmpegFrameSource(null));
            check(nil instanceof NullPointerException && "input".equals(nil.getMessage()), "null path precedence");
            expectCounts(0, 0, 0, 0, "null path acquires nothing");
            expectEvents(new int[0], "null path native demand");

            RuntimeException pathFailure = new IllegalStateException("path fixture");
            Path bad = (Path) Proxy.newProxyInstance(Path.class.getClassLoader(), new Class<?>[] {Path.class},
                    (proxy, method, arguments) -> { throw pathFailure; });
            cases++;
            check(capture(() -> new JniFfmpegFrameSource(bad)) == pathFailure, "path callback identity");
            expectEvents(new int[0], "path failure precedes native open");

            List<String> pathCalls = new ArrayList<>();
            Path absolute = (Path) Proxy.newProxyInstance(Path.class.getClassLoader(), new Class<?>[] {Path.class},
                    (proxy, method, arguments) -> { pathCalls.add(method.getName()); return "fixture.mp4"; });
            Path input = (Path) Proxy.newProxyInstance(Path.class.getClassLoader(), new Class<?>[] {Path.class},
                    (proxy, method, arguments) -> { pathCalls.add(method.getName()); return absolute; });
            cases++;
            try (JniFfmpegFrameSource ignored = new JniFfmpegFrameSource(input)) {
                check(ignored.streamInfo().width() == 32, "custom path success");
                check(pathCalls.equals(List.of("toAbsolutePath", "toString")), "path callback order");
            }

            configure(0, null, null, false, 32, 24, 5, true, false);
            cases++;
            Throwable zero = capture(() -> new JniFfmpegFrameSource(Path.of("fixture.mp4")));
            check(zero instanceof IllegalStateException
                    && "native FFmpeg decoder failed to open input".equals(zero.getMessage()), "zero handle failure");
            expectCounts(0, 0, 0, 0, "zero handle not destroyed");
            expectEvents(new int[] {1}, "zero handle stops metadata");
            for (int kind = 0; kind < 3; kind++) {
                Throwable failure = throwable(kind, "open");
                configure(1, failure, null, false, 32, 24, 5, false, false);
                cases++;
                check(capture(() -> new JniFfmpegFrameSource(Path.of("fixture.mp4"))) == failure,
                        "open failure identity");
                expectCounts(0, 0, 0, 0, "open failure has no acquired handle");
                expectEvents(new int[] {1}, "open failure stops metadata");
            }
        }

        private static void metadataFailure(int stage, Throwable primary, Throwable cleanup, boolean beforeDestroy) {
            configure(stage, primary, cleanup, beforeDestroy, 32, 24, 5, false, false);
            cases++;
            String name = "metadata stage=" + stage + " primary=" + primary.getClass().getSimpleName()
                    + " cleanup=" + (cleanup == null ? "none" : cleanup.getClass().getSimpleName())
                    + " beforeDestroy=" + beforeDestroy;
            try {
                Throwable actual = capture(() -> new JniFfmpegFrameSource(Path.of("fixture.mp4")));
                check(actual == primary, name + " primary identity");
                expectCounts(1, 1, beforeDestroy ? 0 : 1, beforeDestroy ? 1 : 0, name);
                int[] expected = new int[stage + 1];
                for (int i = 0; i < stage; i++) expected[i] = i + 1;
                expected[stage] = 6;
                expectEvents(expected, name + " native order");
                Throwable[] suppressed = primary.getSuppressed();
                if (cleanup == null || cleanup == primary) {
                    check(suppressed.length == 0, name + " no self/spurious suppression");
                } else {
                    check(suppressed.length == 1 && suppressed[0] == cleanup, name + " suppressed cleanup identity");
                }
            } finally {
                releaseResidual();
            }
        }

        private static void invalidInfo(int width, int height, double fps, String message) {
            configure(0, null, null, false, width, height, fps, false, false);
            cases++;
            try {
                Throwable actual = capture(() -> new JniFfmpegFrameSource(Path.of("fixture.mp4")));
                check(actual instanceof IllegalArgumentException && message.equals(actual.getMessage()), "record validation order");
                expectCounts(1, 1, 1, 0, "invalid metadata releases handle");
                expectEvents(new int[] {1, 2, 3, 4, 6}, "record validation follows all three native arguments");
            } finally {
                releaseResidual();
            }
        }

        private static Throwable throwable(int kind, String message) {
            return switch (kind) {
                case 0 -> new IllegalStateException(message);
                case 1 -> new UnsatisfiedLinkError(message);
                case 2 -> new OutOfMemoryError(message);
                default -> throw new AssertionError(kind);
            };
        }

        private static void expectCounts(int creates, int attempts, int destroys, int live, String message) {
            int[] expected = {creates, attempts, destroys, live};
            int[] actual = counts();
            check(Arrays.equals(expected, actual), message + " counts expected=" + Arrays.toString(expected)
                    + " actual=" + Arrays.toString(actual));
        }

        private static void expectEvents(int[] expected, String message) {
            int[] actual = events();
            check(Arrays.equals(expected, actual), message + " events expected=" + Arrays.toString(expected)
                    + " actual=" + Arrays.toString(actual));
        }

        private static void check(boolean condition, String message) {
            checks++;
            if (!condition) {
                failures++;
                if (failures <= 30) System.out.println("FAIL: " + message);
            }
        }

        private static Throwable capture(Action action) {
            try { action.run(); return null; }
            catch (Throwable failure) { return failure; }
        }

        @FunctionalInterface
        private interface Action { void run() throws Throwable; }
    }
}
