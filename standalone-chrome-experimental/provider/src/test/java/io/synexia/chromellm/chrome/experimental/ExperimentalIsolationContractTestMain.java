// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.chrome.experimental;

import com.sun.net.httpserver.HttpServer;
import io.synexia.chromellm.standalone.ModelBackend;
import io.synexia.chromellm.standalone.ModelBackendProvider;
import io.synexia.chromellm.standalone.StandaloneMain;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.module.ModuleDescriptor;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.ServiceLoader;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The experimental path is absent from the default artifact and selectable only when this artifact is
 * on the module path: proven with the packaged JARs in separate JVMs, plus option isolation in-process.
 */
public final class ExperimentalIsolationContractTestMain {
    private static final String MAIN = "io.synexia.chromellm.standalone/io.synexia.chromellm.standalone.StandaloneMain";
    private static final Pattern GOOGLE_BINARY =
            Pattern.compile("(?i).*\\.(dll|exe|bin|so|dylib|pak|tflite|tfl3|dat)$|(?i)(.*/)?weights\\.bin");
    private static int checks;

    private ExperimentalIsolationContractTestMain() { }

    public static void main(String[] args) throws Exception {
        Path experimental = Path.of(args[0]);
        Path standalone = Path.of(ModelBackend.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Set<String> names = new TreeSet<>();
        for (ModelBackendProvider provider : ServiceLoader.load(ModelBackendProvider.class)) names.add(provider.name());
        check(names.equals(Set.of("bridge", "chrome-ml")), "this artifact registers exactly its two providers");
        optionIsolation();
        defaultArtifact(standalone);
        experimentalArtifact(experimental);
        modulePathSelection(standalone, experimental);
        System.out.println("experimental isolation contract checks passed: " + checks);
    }

    private static void optionIsolation() throws Exception {
        refused("--chrome-model-dir is not supported by the selected backend",
                "--backend", "cli", "--chrome-model-dir", "x");
        refused("--chrome-ml-runner is not supported by the selected backend",
                "--backend", "gemini", "--chrome-ml-runner", "x");
        refused("--bridge-url is not supported by the selected backend",
                "--backend", "jni", "--bridge-url", "http://127.0.0.1:1/v1/");
        refused("--llama-bin is not supported by the selected backend",
                "--backend", "chrome-ml", "--llama-bin", "x");
        refused("--model is not supported by the selected backend", "--backend", "chrome-ml", "--model", "x");
        refused("--offline is not supported by the selected backend", "--backend", "bridge", "--offline", "true");
        refused("--chrome-model-dir is not supported by the selected backend",
                "--backend", "bridge", "--chrome-model-dir", "x");
        Path temp = Files.createTempDirectory("chromellm-isolation-");
        try {
            Path model = Files.writeString(temp.resolve("model.gguf"), "synthetic fixture, not a model");
            String java = Path.of(System.getProperty("java.home"), "bin",
                    System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
            refused("unknown backend (expected cli, jni or gemini)",
                    "--backend", "chromium", "--model", model.toString(), "--llama-bin", java);
            try (ModelBackend backend = StandaloneMain.openBackend("--model", model.toString(), "--llama-bin", java)) {
                check(backend.id().equals("llama.cpp-cli"), "the default cli backend is unchanged");
            }
        } finally {
            ChromeMlBackendContractTestMain.deleteTree(temp);
        }
    }

    /** The default module, as this reactor packaged it, holds nothing of the experimental path. */
    private static void defaultArtifact(Path standalone) throws Exception {
        Contents contents = contents(standalone);
        check(!contents.entries.isEmpty(), "the default artifact was found");
        for (String entry : contents.entries) {
            String file = entry.substring(entry.lastIndexOf('/') + 1);
            check(!entry.startsWith("io/synexia/chromellm/chrome/"), "no experimental package: " + entry);
            check(!entry.startsWith("META-INF/services/"), "no provider registration: " + entry);
            check(!file.matches("(?i)(chrome|chatbridge|bridgejson|digests)[A-Za-z0-9_$]*\\.class"),
                    "no experimental class: " + entry);
            check(!GOOGLE_BINARY.matcher(entry).matches(), "no binary payload: " + entry);
        }
        check(contents.module.provides().isEmpty(), "the default module provides nothing");
    }

    private static void experimentalArtifact(Path jar) throws Exception {
        check(Files.isRegularFile(jar), "the experimental JAR was packaged");
        Contents contents = contents(jar);
        check(contents.module.name().equals("io.synexia.chromellm.chrome.experimental"), "module name");
        check(contents.module.requires().stream().map(ModuleDescriptor.Requires::name).anyMatch(
                "io.synexia.chromellm.standalone"::equals), "requires the default module, not the reverse");
        Set<String> providers = new TreeSet<>();
        contents.module.provides().forEach(provides -> {
            check(provides.service().equals(ModelBackendProvider.class.getName()), "provides only the backend SPI");
            providers.addAll(provides.providers());
        });
        check(providers.equals(Set.of(ChromeMlProvider.class.getName(), ChatBridgeProvider.class.getName())),
                "module-path providers");
        check(contents.entries.contains("META-INF/services/" + ModelBackendProvider.class.getName()),
                "class-path registration");
        for (String entry : contents.entries) {
            check(!GOOGLE_BINARY.matcher(entry).matches(), "no Chrome library, model or other binary: " + entry);
            check(!entry.endsWith(".cpp") && !entry.endsWith(".h") && !entry.endsWith(".inc"),
                    "the native runner source is not packaged: " + entry);
        }
    }

    private static void modulePathSelection(Path standalone, Path experimental) throws Exception {
        String both = standalone + File.pathSeparator + experimental;
        Path temp = Files.createTempDirectory("chromellm-module-path-");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                byte[] body = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"bridge answer\"}}]}"
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            Path prompt = Files.writeString(temp.resolve("prompt.txt"), "hello");
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/";
            List<String> bridge = List.of("--backend", "bridge", "--bridge-url", url, "--prompt-file", prompt.toString());
            Result alone = run(temp, standalone.toString(), bridge);
            check(alone.status != 0 && alone.err.contains("unknown option --bridge-url"),
                    "without the experimental JAR the bridge is unknown");
            Result with = run(temp, both, bridge);
            check(with.status == 0 && with.out.equals("bridge answer"),
                    "with the experimental JAR on the module path the bridge answers: " + with.err);
            List<String> chrome = List.of("--backend", "chrome-ml", "--chrome-model-dir", temp.toString(),
                    "--prompt-file", prompt.toString());
            Result chromeAlone = run(temp, standalone.toString(), chrome);
            check(chromeAlone.status != 0 && chromeAlone.err.contains("unknown option --chrome-model-dir"),
                    "without the experimental JAR chrome-ml options are unknown");
            Result chromeWith = run(temp, both, chrome);
            check(chromeWith.status != 0
                    && chromeWith.err.contains("--chrome-model-manifest or --chrome-weights-sha256"),
                    "with the experimental JAR chrome-ml is selected and requires verification first");
            Path model = Files.writeString(temp.resolve("model.gguf"), "synthetic");
            Result named = run(temp, standalone.toString(), List.of("--backend", "chrome-ml", "--model",
                    model.toString(), "--llama-bin", model.toString(), "--prompt-file", prompt.toString()));
            check(named.status != 0 && named.err.contains("unknown backend (expected cli, jni or gemini)"),
                    "without the experimental JAR the chrome-ml name selects nothing");
        } finally {
            server.stop(0);
            ChromeMlBackendContractTestMain.deleteTree(temp);
        }
    }

    private record Result(int status, String out, String err) { }

    private static Result run(Path temp, String modulePath, List<String> args) throws Exception {
        List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--module-path", modulePath, "--module", MAIN));
        command.addAll(args);
        Path out = Files.createTempFile(temp, "out", ".txt");
        Path err = Files.createTempFile(temp, "err", ".txt");
        Process process = new ProcessBuilder(command).redirectOutput(out.toFile()).redirectError(err.toFile()).start();
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new AssertionError("module-path launch timed out");
        }
        return new Result(process.exitValue(), Files.readString(out), Files.readString(err));
    }

    private record Contents(List<String> entries, ModuleDescriptor module) { }

    private static Contents contents(Path artifact) throws IOException {
        List<String> entries = new ArrayList<>();
        byte[] descriptor;
        if (Files.isDirectory(artifact)) {
            try (Stream<Path> walk = Files.walk(artifact)) {
                walk.filter(Files::isRegularFile).forEach(path ->
                        entries.add(artifact.relativize(path).toString().replace('\\', '/')));
            }
            descriptor = Files.readAllBytes(artifact.resolve("module-info.class"));
        } else {
            try (JarFile jar = new JarFile(artifact.toFile())) {
                jar.stream().forEach(entry -> entries.add(entry.getName()));
                try (InputStream in = jar.getInputStream(jar.getEntry("module-info.class"))) {
                    descriptor = in.readAllBytes();
                }
            }
        }
        return new Contents(entries, ModuleDescriptor.read(ByteBuffer.wrap(descriptor)));
    }

    private static void refused(String message, String... args) throws Exception {
        try {
            StandaloneMain.openBackend(args).close();
            throw new AssertionError("accepted: " + String.join(" ", args));
        } catch (IllegalArgumentException refused) {
            check(refused.getMessage().equals(message), "refused with \"" + message + "\": " + refused.getMessage());
        }
    }

    private static void check(boolean condition, String description) {
        checks++;
        if (!condition) throw new AssertionError(description);
    }
}
