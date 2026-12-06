// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.chrome.experimental;

import io.synexia.chromellm.standalone.ModelBackend;
import io.synexia.chromellm.standalone.ModelRequest;
import io.synexia.chromellm.standalone.ModelResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

/**
 * Executable contracts for the chrome-ml backend with a named test-double runner. No Chrome library,
 * Chrome model or GPU is used; the fixture files are synthetic bytes in a temporary folder.
 */
public final class ChromeMlBackendContractTestMain {
    private static final String PROMPT = "private prompt: \"quoted\"\nनमस्ते 🚀 \\ tail\t";
    private static int checks;
    private static Path testClasses;
    private static Path root;
    private static Path capture;

    private ChromeMlBackendContractTestMain() { }

    public static void main(String[] args) throws Exception {
        testClasses = Path.of(args[0]);
        root = Files.createTempDirectory("chromellm-chrome-ml-contract-");
        try {
            Fixture fixture = new Fixture(root);
            capture = root.resolve("capture.txt");
            inPlaceRequestContract(fixture);
            computeSelection(fixture);
            verificationGuardsTheRunner(fixture);
            pinnedBinaries(fixture);
            runnerFailures(fixture);
            deadlineAndClose(fixture);
            openRefusals(fixture);
        } finally {
            deleteTree(root);
        }
        System.out.println("chrome-ml backend contract checks passed: " + checks);
    }

    private static void inPlaceRequestContract(Fixture fixture) throws Exception {
        Map<String, Long> before = snapshot(fixture.model);
        try (ChromeMlBackend backend = open(fixture, fixture.options(), "ok")) {
            check(backend.id().equals("chrome-ml:2025.8.8.1141"), "backend id names the model version");
            ModelResponse response = backend.infer(new ModelRequest(PROMPT, 77, Duration.ofSeconds(30)));
            check(response.text().equals("echo:" + PROMPT), "prompt bytes reach the runner and the reply returns");
            check(response.backendId().equals(backend.id()), "response names the backend");
            check(response.promptSha256().equals(Digests.sha256(PROMPT.getBytes(StandardCharsets.UTF_8))),
                    "prompt receipt is the SHA-256 of its UTF-8 bytes");
            List<String> args = lastInvocation();
            check(value(args, "--dll").equals(fixture.library.toRealPath().toString()),
                    "Chrome's ML library is loaded from the local Chrome installation");
            check(value(args, "--weights").equals(fixture.model.toRealPath().resolve("weights.bin").toString()),
                    "weights.bin is opened in place, never a copy");
            check(value(args, "--max-output").equals("77"), "max output tokens");
            check(value(args, "--dawn-dll").equals(fixture.dawn.toRealPath().toString()), "owner-supplied Dawn");
            for (String flag : List.of("--no-cache", "--chat-input", "--fast", "--gpu")) {
                check(args.contains(flag), "runner flag " + flag);
            }
            for (String absent : List.of("--dummy-dawn", "--rw-weights", "--tmp-weights", "--cache-file", "--prompt")) {
                check(!args.contains(absent), "runner never receives " + absent);
            }
            Path work = Path.of(value(args, "--prompt-file")).getParent();
            check(Path.of(value(args, "--result-file")).getParent().equals(work), "result beside the prompt");
            check(!work.startsWith(fixture.model.toRealPath()), "scratch files never enter the model folder");
            check(!Files.exists(work), "the private scratch folder holding the prompt is deleted");
        }
        check(snapshot(fixture.model).equals(before), "the model folder is not modified");
    }

    private static void computeSelection(Fixture fixture) throws Exception {
        Map<String, String> cpu = fixture.options();
        cpu.remove("--dawn-library");
        cpu.put("--chrome-ml-compute", "cpu");
        try (ChromeMlBackend backend = open(fixture, cpu, "ok")) {
            backend.infer(new ModelRequest("x", 4, Duration.ofSeconds(30)));
            List<String> args = lastInvocation();
            check(args.contains("--dummy-dawn") && !args.contains("--gpu") && !args.contains("--dawn-dll"),
                    "the CPU path without Dawn passes --dummy-dawn and no --gpu");
        }
        Map<String, String> gpuWithoutDawn = fixture.options();
        gpuWithoutDawn.remove("--dawn-library");
        fails(IllegalArgumentException.class, () -> open(fixture, gpuWithoutDawn, "ok"));
        Map<String, String> unknown = fixture.options();
        unknown.put("--chrome-ml-compute", "npu");
        fails(IllegalArgumentException.class, () -> new ChromeMlProvider().open(unknown, fixture.environment));
    }

    private static void verificationGuardsTheRunner(Fixture fixture) throws Exception {
        Path weights = fixture.model.resolve("weights.bin");
        byte[] original = Files.readAllBytes(weights);
        FileTime time = Files.getLastModifiedTime(weights);
        try (ChromeMlBackend backend = open(fixture, fixture.options(), "ok")) {
            backend.infer(new ModelRequest("x", 4, Duration.ofSeconds(30)));
            int starts = starts();
            Files.write(weights, concat(original, new byte[] {1}));
            Throwable size = fails(IOException.class, () -> backend.infer(new ModelRequest("x", 4, Duration.ofSeconds(30))));
            check(size.getMessage().contains("bytes"), "a resized weights.bin is refused");
            byte[] same = original.clone();
            same[0] ^= 1;
            Files.write(weights, same);
            Files.setLastModifiedTime(weights, FileTime.fromMillis(time.toMillis() + 10_000));
            Throwable hash = fails(IOException.class, () -> backend.infer(new ModelRequest("x", 4, Duration.ofSeconds(30))));
            check(hash.getMessage().contains("does not match"), "a same-size change is caught by its SHA-256");
            check(starts() == starts, "the runner never started on an unverified model");
            Files.write(weights, original);
            Files.setLastModifiedTime(weights, time);
            backend.infer(new ModelRequest("x", 4, Duration.ofSeconds(30)));
            check(starts() == starts + 1, "the restored model verifies and runs again");
        }
        Map<String, String> weightsOnly = fixture.options();
        weightsOnly.remove("--chrome-model-manifest");
        weightsOnly.put("--chrome-model-dir", fixture.model.toString());
        weightsOnly.put("--chrome-weights-sha256", Digests.sha256(original).toUpperCase());
        try (ChromeMlBackend backend = open(fixture, weightsOnly, "ok")) {
            check(backend.infer(new ModelRequest("y", 4, Duration.ofSeconds(30))).text().equals("echo:y"),
                    "a weights-only digest is enough");
        }
        weightsOnly.put("--chrome-weights-sha256", "0".repeat(64));
        try (ChromeMlBackend backend = open(fixture, weightsOnly, "ok")) {
            fails(IOException.class, () -> backend.infer(new ModelRequest("y", 4, Duration.ofSeconds(30))));
        }
    }

    private static void pinnedBinaries(Fixture fixture) throws Exception {
        for (String option : List.of("--chrome-ml-library-sha256", "--chrome-ml-runner-sha256", "--dawn-library-sha256")) {
            Map<String, String> wrong = fixture.options();
            wrong.put(option, "f".repeat(64));
            try (ChromeMlBackend backend = open(fixture, wrong, "ok")) {
                int starts = starts();
                Throwable refused = fails(IOException.class,
                        () -> backend.infer(new ModelRequest("x", 4, Duration.ofSeconds(30))));
                check(refused.getMessage().contains("does not match its recorded SHA-256"), option + " is enforced");
                check(starts() == starts, option + " is checked before the runner starts");
            }
        }
        Map<String, String> right = fixture.options();
        right.put("--chrome-ml-library-sha256", Digests.sha256(fixture.library));
        right.put("--chrome-ml-runner-sha256", Digests.sha256(fixture.runner));
        right.put("--dawn-library-sha256", Digests.sha256(fixture.dawn));
        try (ChromeMlBackend backend = open(fixture, right, "ok")) {
            check(backend.infer(new ModelRequest("x", 4, Duration.ofSeconds(30))).text().equals("echo:x"),
                    "matching pins run");
        }
        Map<String, String> orphan = fixture.options();
        orphan.remove("--dawn-library");
        orphan.put("--chrome-ml-compute", "cpu");
        orphan.put("--dawn-library-sha256", "f".repeat(64));
        fails(IllegalArgumentException.class, () -> open(fixture, orphan, "ok"));
        Map<String, String> malformed = fixture.options();
        malformed.put("--chrome-ml-library-sha256", "xyz");
        fails(IllegalArgumentException.class, () -> open(fixture, malformed, "ok"));
    }

    private static void runnerFailures(Fixture fixture) throws Exception {
        Map<String, String> expected = Map.of(
                "status5", "could not open weights.bin",
                "crash", "may not match the ABI",
                "noresult", "produced no result",
                "empty", "empty text",
                "badutf8", "not UTF-8",
                "huge", "bounded limit");
        for (Map.Entry<String, String> mode : expected.entrySet()) {
            try (ChromeMlBackend backend = open(fixture, fixture.options(), mode.getKey())) {
                Throwable failure = fails(IOException.class,
                        () -> backend.infer(new ModelRequest(PROMPT, 4, Duration.ofSeconds(30))));
                check(failure.getMessage().contains(mode.getValue()), mode.getKey() + " is reported: " + failure.getMessage());
                check(!failure.getMessage().contains(PROMPT), mode.getKey() + " failure carries no prompt");
                check(!Files.exists(Path.of(value(lastInvocation(), "--prompt-file")).getParent()),
                        mode.getKey() + " scratch folder is deleted");
            }
        }
        check(ChromeMlBackend.describe(2).contains("could not load Chrome's ML library"), "status 2");
        check(ChromeMlBackend.describe(3).contains("does not expose the API"), "status 3");
        check(ChromeMlBackend.describe(106).contains("signal 6"), "signal statuses");
        check(ChromeMlBackend.describe(7).equals("chrome-ml runner exited with status 7"), "other statuses");
    }

    private static void deadlineAndClose(Fixture fixture) throws Exception {
        try (ChromeMlBackend backend = open(fixture, fixture.options(), "hang")) {
            fails(TimeoutException.class, () -> backend.infer(new ModelRequest("x", 4, Duration.ofMillis(2500))));
            long pid = lastPid();
            check(waitDead(pid), "a timed-out runner is stopped");
            check(!Files.exists(Path.of(value(lastInvocation(), "--prompt-file")).getParent()),
                    "timeout scratch folder is deleted");
        }
        ChromeMlBackend closing = open(fixture, fixture.options(), "hang");
        AtomicReference<Throwable> outcome = new AtomicReference<>();
        int starts = starts();
        Thread caller = Thread.ofPlatform().start(() -> {
            try {
                closing.infer(new ModelRequest("x", 4, Duration.ofSeconds(60)));
            } catch (Throwable failure) {
                outcome.set(failure);
            }
        });
        long until = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (starts() == starts && System.nanoTime() < until) Thread.sleep(20);
        long pid = lastPid();
        closing.close();
        caller.join(20_000);
        check(!caller.isAlive() && outcome.get() instanceof IOException, "close ends a running request");
        check(waitDead(pid), "close stops the runner");
        fails(IOException.class, () -> closing.infer(new ModelRequest("x", 4, Duration.ofSeconds(5))));
    }

    private static void openRefusals(Fixture fixture) throws Exception {
        Map<String, String> unverified = fixture.options();
        unverified.remove("--chrome-model-manifest");
        Throwable refused = fails(IllegalArgumentException.class,
                () -> new ChromeMlProvider().open(unverified, fixture.environment));
        check(refused.getMessage().contains("--chrome-model-manifest or --chrome-weights-sha256"),
                "an unverifiable model is refused before anything else");
        Map<String, String> noRunner = fixture.options();
        noRunner.remove("--chrome-ml-runner");
        fails(IllegalArgumentException.class, () -> new ChromeMlProvider().open(noRunner, fixture.environment));
        if (!System.getProperty("os.name", "").startsWith("Windows")) {
            Throwable platform = fails(IllegalArgumentException.class,
                    () -> new ChromeMlProvider().open(fixture.options(), fixture.environment));
            check(platform.getMessage().contains("runs only on Windows"), "the Windows-only runner is refused elsewhere");
        }
        Map<String, String> copied = fixture.options();
        Path copy = Files.createDirectories(root.resolve("runtime")).resolve(ChromeInstallation.LIBRARY);
        Files.write(copy, Files.readAllBytes(fixture.library));
        copied.put("--chrome-ml-library", copy.toString());
        fails(IllegalArgumentException.class, () -> open(fixture, copied, "ok"));
        Map<String, String> missingRunner = fixture.options();
        missingRunner.put("--chrome-ml-runner", root.resolve("absent.exe").toString());
        fails(IllegalArgumentException.class, () -> open(fixture, missingRunner, "ok"));
        Map<String, String> blank = fixture.options();
        blank.put("--chrome-model-dir", " ");
        fails(IllegalArgumentException.class, () -> open(fixture, blank, "ok"));
    }

    private static ChromeMlBackend open(Fixture fixture, Map<String, String> options, String mode) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
        return ChromeMlProvider.open(Map.copyOf(options), fixture.environment, List.of(java, "-cp",
                testClasses.toString(), FakeChromeMlRunnerMain.class.getName(), capture.toString(), mode));
    }

    private static List<String> lastInvocation() throws IOException {
        List<String> lines = Files.readAllLines(capture, StandardCharsets.UTF_8);
        int start = 0;
        for (int i = 0; i < lines.size(); i++) if (lines.get(i).startsWith("start ")) start = i;
        int end = lines.subList(start, lines.size()).indexOf("end");
        return new ArrayList<>(lines.subList(start + 1, end < 0 ? lines.size() : start + end));
    }

    private static long lastPid() throws IOException {
        List<String> lines = Files.readAllLines(capture, StandardCharsets.UTF_8);
        long pid = -1;
        for (String line : lines) if (line.startsWith("start ")) pid = Long.parseLong(line.substring(6));
        return pid;
    }

    private static int starts() throws IOException {
        if (!Files.exists(capture)) return 0;
        return (int) Files.readAllLines(capture, StandardCharsets.UTF_8).stream().filter(l -> l.startsWith("start ")).count();
    }

    private static boolean waitDead(long pid) throws InterruptedException {
        long until = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (System.nanoTime() < until) {
            if (ProcessHandle.of(pid).map(handle -> !handle.isAlive()).orElse(true)) return true;
            Thread.sleep(50);
        }
        return false;
    }

    private static String value(List<String> args, String name) {
        int index = args.indexOf(name);
        if (index < 0 || index + 1 >= args.size()) throw new AssertionError("runner argument missing: " + name);
        return args.get(index + 1);
    }

    private static Map<String, Long> snapshot(Path folder) throws IOException {
        Map<String, Long> state = new TreeMap<>();
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path file : files.toList()) {
                state.put(folder.relativize(file) + "#size", Files.isDirectory(file) ? -1 : Files.size(file));
                state.put(folder.relativize(file) + "#time", Files.getLastModifiedTime(file).toMillis());
            }
        }
        return state;
    }

    private static byte[] concat(byte[] left, byte[] right) {
        byte[] joined = java.util.Arrays.copyOf(left, left.length + right.length);
        System.arraycopy(right, 0, joined, left.length, right.length);
        return joined;
    }

    private static Throwable fails(Class<? extends Throwable> expected, Throwing action) throws Exception {
        try {
            action.run();
        } catch (Throwable failure) {
            if (!expected.isInstance(failure)) throw new AssertionError("expected " + expected.getSimpleName(), failure);
            checks++;
            return failure;
        }
        throw new AssertionError("expected " + expected.getSimpleName());
    }

    private static void check(boolean condition, String description) {
        checks++;
        if (!condition) throw new AssertionError(description);
    }

    static void deleteTree(Path folder) throws IOException {
        if (!Files.exists(folder)) return;
        try (Stream<Path> paths = Files.walk(folder)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }

    @FunctionalInterface
    private interface Throwing { void run() throws Exception; }

    /** Synthetic stand-ins laid out like a Windows Chrome installation and user profile. */
    static final class Fixture {
        final Path model;
        final Path manifest;
        final Path library;
        final Path runner;
        final Path dawn;
        final Map<String, String> environment;

        Fixture(Path root) throws IOException {
            Path local = root.resolve("Local");
            Path programs = root.resolve("Program Files");
            model = Files.createDirectories(local.resolve("Google/Chrome/User Data/OptGuideOnDeviceModel/2025.8.8.1141"));
            write(model.resolve("weights.bin"), "synthetic weights, not a model");
            write(model.resolve("manifest.json"), "{\"name\":\"synthetic\",\"version\":\"2025.8.8.1141\"}");
            write(model.resolve("on_device_model_execution_config.pb"), "synthetic config");
            write(Files.createDirectories(model.resolve("_metadata")).resolve("verified_contents.json"), "[]");
            write(model.resolve("adapter_cache.bin"), "");
            write(model.resolve("encoder_cache.bin"), "");
            manifest = root.resolve("chrome-model.SHA256SUMS");
            StringBuilder lines = new StringBuilder("# owner-recorded digests\r\n");
            for (String file : List.of("weights.bin", "manifest.json", "on_device_model_execution_config.pb",
                    "_metadata/verified_contents.json", "adapter_cache.bin", "encoder_cache.bin")) {
                Path path = model.resolve(file);
                lines.append(Digests.sha256(path)).append("  ").append(Files.size(path)).append("  ")
                        .append(file).append("\r\n");
            }
            Files.writeString(manifest, lines.toString(), StandardCharsets.UTF_8);
            Path application = Files.createDirectories(programs.resolve("Google/Chrome/Application"));
            write(application.resolve("chrome.exe"), "synthetic browser launcher");
            library = Files.createDirectories(application.resolve("158.0.8127.108")).resolve(ChromeInstallation.LIBRARY);
            write(library, "synthetic ML library");
            runner = root.resolve("ChromeMLBareRunner.exe");
            write(runner, "synthetic runner");
            dawn = root.resolve("webgpu_dawn.dll");
            write(dawn, "synthetic Dawn");
            environment = Map.of("LOCALAPPDATA", local.toString(), "ProgramFiles", programs.toString());
        }

        Map<String, String> options() {
            Map<String, String> options = new HashMap<>();
            options.put("--chrome-model-manifest", manifest.toString());
            options.put("--chrome-ml-runner", runner.toString());
            options.put("--dawn-library", dawn.toString());
            return options;
        }

        private static void write(Path path, String text) throws IOException {
            Files.writeString(path, text, StandardCharsets.UTF_8);
        }
    }
}
