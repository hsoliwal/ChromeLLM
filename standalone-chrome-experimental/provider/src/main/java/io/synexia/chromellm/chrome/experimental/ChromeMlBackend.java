// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.chrome.experimental;

import io.synexia.chromellm.standalone.ModelBackend;
import io.synexia.chromellm.standalone.ModelRequest;
import io.synexia.chromellm.standalone.ModelResponse;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;

/**
 * EXPERIMENTAL: runs Chrome's own on-device model through Chrome's own ML library, which drives Dawn.
 *
 * <p>Each request starts the restored Windows runner ({@code native/ChromeMLBareRunner.cpp}) as a
 * separate process, so a fault inside Chrome's library cannot take down the JVM. The runner loads
 * {@code optimization_guide_internal.dll} from the local Chrome installation and opens
 * {@code weights.bin} read-only where it lies; the folder is verified against the owner's SHA-256
 * values first. The prompt and the reply pass through files in a private temporary folder that is
 * deleted afterwards. There is no fallback to another provider.
 */
final class ChromeMlBackend implements ModelBackend {
    static final int MAX_RESULT_BYTES = 1024 * 1024;
    private static final int DIAGNOSTIC_BYTES = 2048;
    private final ChromeModelDirectory model;
    private final Path library;
    private final String librarySha256;
    private final List<String> launcher;
    private final Path runner;
    private final String runnerSha256;
    private final Path dawn;
    private final String dawnSha256;
    private final boolean gpu;
    private final ReentrantLock operation = new ReentrantLock(true);
    private volatile Process running;
    private volatile boolean closed;

    /**
     * @param launcher the runner command; its first element is {@code runner} for the real path
     * @param dawn an owner-built Dawn {@code webgpu_dawn} library, or {@code null} for the CPU path
     */
    ChromeMlBackend(ChromeModelDirectory model, Path library, String librarySha256, List<String> launcher,
                    Path runner, String runnerSha256, Path dawn, String dawnSha256, boolean gpu) {
        this.model = Objects.requireNonNull(model, "model");
        this.library = Objects.requireNonNull(library, "library");
        this.librarySha256 = librarySha256;
        this.launcher = List.copyOf(launcher);
        this.runner = Objects.requireNonNull(runner, "runner");
        this.runnerSha256 = runnerSha256;
        this.dawn = dawn;
        this.dawnSha256 = dawnSha256;
        this.gpu = gpu;
        if (gpu && dawn == null) throw new IllegalArgumentException("--chrome-ml-compute gpu requires --dawn-library");
        if (this.launcher.isEmpty()) throw new IllegalArgumentException("runner command is empty");
    }

    @Override
    public String id() {
        return "chrome-ml:" + model.version();
    }

    @Override
    public ModelResponse infer(ModelRequest request) throws IOException, InterruptedException, TimeoutException {
        Objects.requireNonNull(request, "request");
        long deadline = System.nanoTime() + request.timeout().toNanos();
        byte[] prompt = utf8(request.prompt());
        if (closed) throw new IOException("chrome-ml backend is closed");
        if (!operation.tryLock(remaining(deadline), TimeUnit.NANOSECONDS)) {
            throw new TimeoutException("chrome-ml request expired while waiting");
        }
        try {
            if (closed) throw new IOException("chrome-ml backend is closed");
            // Verify everything the runner will load before it starts; a mismatch never reaches Chrome's library.
            Path weights = model.verifiedWeights();
            Digests.requirePinned(library, librarySha256, "Chrome's ML library");
            Digests.requirePinned(runner, runnerSha256, "the chrome-ml runner");
            if (dawn != null) Digests.requirePinned(dawn, dawnSha256, "the Dawn library");
            remaining(deadline);
            Path work = Files.createTempDirectory("chromellm-chrome-ml-");
            try {
                String text = run(work, weights, prompt, request.maxTokens(), deadline);
                return new ModelResponse(text, id(), Digests.sha256(prompt));
            } finally {
                delete(work);
            }
        } finally {
            operation.unlock();
        }
    }

    private String run(Path work, Path weights, byte[] prompt, int maxTokens, long deadline)
            throws IOException, InterruptedException, TimeoutException {
        Path promptFile = Files.write(work.resolve("prompt.txt"), prompt, StandardOpenOption.CREATE_NEW);
        Path result = work.resolve("result.txt");
        Path log = work.resolve("runner.log");
        List<String> command = new ArrayList<>(launcher);
        command.addAll(List.of("--dll", library.toString(), "--weights", weights.toString(),
                "--no-cache", "--chat-input", "--fast", "--max-output", Integer.toString(maxTokens),
                "--prompt-file", promptFile.toString(), "--result-file", result.toString()));
        if (gpu) command.add("--gpu");
        if (dawn != null) command.addAll(List.of("--dawn-dll", dawn.toString()));
        else command.add("--dummy-dawn");
        Process process = new ProcessBuilder(command).directory(work.toFile())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        running = process;
        try {
            process.getOutputStream().close();
            if (closed) throw new IOException("chrome-ml backend closed during inference");
            if (!process.waitFor(remaining(deadline), TimeUnit.NANOSECONDS)) {
                throw new TimeoutException("chrome-ml runner exceeded the configured deadline");
            }
        } catch (IOException | InterruptedException | TimeoutException | RuntimeException failure) {
            stop(process);
            throw failure;
        } finally {
            running = null;
        }
        if (closed) throw new IOException("chrome-ml backend closed during inference");
        int status = process.exitValue();
        if (status != 0) throw new IOException(describe(status) + diagnostics(log));
        if (!Files.isRegularFile(result)) throw new IOException("chrome-ml runner produced no result" + diagnostics(log));
        byte[] bytes;
        try (InputStream in = Files.newInputStream(result)) {
            bytes = in.readNBytes(MAX_RESULT_BYTES + 1);
        }
        if (bytes.length > MAX_RESULT_BYTES) throw new IOException("chrome-ml result exceeded the bounded limit");
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException malformed) {
            throw new IOException("chrome-ml result is not UTF-8");
        }
        if (text.isBlank()) throw new IOException("chrome-ml runner returned empty text");
        return text;
    }

    /** Exit statuses of the restored runner; see native/ChromeMLBareRunner.cpp. */
    static String describe(int status) {
        return switch (status) {
            case 2 -> "the runner could not load Chrome's ML library";
            case 3, 4 -> "Chrome's ML library does not expose the API this runner expects";
            case 5 -> "the runner could not open weights.bin";
            case 6 -> "Chrome's ML library could not create the model";
            case 11 -> "the runner refused its arguments";
            case 12 -> "the runner could not read the prompt";
            case 13 -> "generation did not complete";
            case 14 -> "the runner could not write its result";
            case 101, 210, 211, 212, 213, 230 -> "the runner stopped inside Chrome's ML library (status " + status
                    + "); this library build may not match the ABI the runner was written for";
            default -> status > 100 && status < 132
                    ? "the runner stopped on signal " + (status - 100) + " inside Chrome's ML library"
                    : "chrome-ml runner exited with status " + status;
        };
    }

    /** The last lines of the runner's own log: the runner prints no prompt text. */
    private static String diagnostics(Path log) {
        try (RandomAccessFile file = new RandomAccessFile(log.toFile(), "r")) {
            long length = file.length();
            int size = (int) Math.min(length, DIAGNOSTIC_BYTES);
            byte[] tail = new byte[size];
            file.seek(length - size);
            file.readFully(tail);
            StringBuilder text = new StringBuilder();
            new String(tail, StandardCharsets.UTF_8).codePoints().forEach(c ->
                    text.appendCodePoint(c == '\n' || (c >= 32 && c != 127) ? c : '?'));
            return size == 0 ? "" : "\nrunner output (last " + size + " bytes):\n" + text;
        } catch (IOException unavailable) {
            return "";
        }
    }

    private static byte[] utf8(String text) throws IOException {
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(text));
            byte[] bytes = new byte[encoded.remaining()];
            encoded.get(bytes);
            return bytes;
        } catch (CharacterCodingException malformed) {
            throw new IOException("prompt contains invalid Unicode");
        }
    }

    private static long remaining(long deadline) throws InterruptedException, TimeoutException {
        if (Thread.interrupted()) throw new InterruptedException("chrome-ml request interrupted");
        long nanos = deadline - System.nanoTime();
        if (nanos <= 0) throw new TimeoutException("chrome-ml request exceeded the configured deadline");
        return nanos;
    }

    private static void stop(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        try {
            process.waitFor(2, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Best effort, retried briefly while Windows releases a stopped runner's files; holds the prompt. */
    private static void delete(Path work) {
        for (int attempt = 0; attempt < 40 && Files.exists(work); attempt++) {
            try (Stream<Path> paths = Files.walk(work)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            } catch (IOException | RuntimeException retry) {
                try {
                    Thread.sleep(25);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    @Override
    public void close() {
        closed = true;
        Process process = running;
        if (process != null) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
        }
    }
}
