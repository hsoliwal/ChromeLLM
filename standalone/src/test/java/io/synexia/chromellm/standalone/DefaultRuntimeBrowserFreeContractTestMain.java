// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.standalone;

import java.io.IOException;
import java.io.InputStream;
import java.lang.module.ModuleDescriptor;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The default runtime stays browser-free. It registers no separately packaged provider, so the
 * Chrome-model backend names and their options remain refused, and the built module carries no
 * Chrome or bridge provider class, registration or {@code provides} clause.
 */
public final class DefaultRuntimeBrowserFreeContractTestMain {
    private static final String UNKNOWN_BACKEND = "unknown backend (expected cli, jni or gemini)";
    private static final Pattern PROVIDER_CLASS =
            Pattern.compile("(?i)(chrome|chatbridge|bridge|webmcp|devtools)[A-Za-z0-9_$]*\\.class");
    private static int checks;

    private DefaultRuntimeBrowserFreeContractTestMain() { }

    public static void main(String[] args) throws Exception {
        check(ModelBackendProviders.installed().isEmpty(), "the default runtime installs no provider");
        refusesChromeBackendsAndOptions();
        builtModuleHasNoProvider();
        admissionRefusesUnsafeProviders();
        System.out.println("Default runtime browser-free contract checks passed: " + checks);
    }

    private static void refusesChromeBackendsAndOptions() throws Exception {
        Path temp = Files.createTempDirectory("chromellm-browser-free-");
        Path model = Files.writeString(temp.resolve("model.gguf"), "synthetic fixture, not a model");
        Path java = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java");
        try {
            for (String name : List.of("chrome", "bridge", "chrome-ml", "chrome-bridge", "chromeml")) {
                refusesAdmission(List.of(provider(name, Set.of())));
                try {
                    StandaloneMain.backend(Map.of("--backend", name, "--model", model.toString(),
                            "--llama-bin", java.toString()), Map.of()).close();
                    throw new AssertionError(name + " selected a backend in the default runtime");
                } catch (IllegalArgumentException refused) {
                    check(refused.getMessage().equals(UNKNOWN_BACKEND), name + " is an unknown backend");
                }
                try {
                    StandaloneMain.openBackend("--backend", name).close();
                    throw new AssertionError(name + " opened through the public entry point");
                } catch (IllegalArgumentException refused) {
                    check(UNKNOWN_BACKEND.equals(refused.getMessage()), name + " fails before local model lookup");
                }
            }
            for (String option : List.of("--chrome-model-dir", "--chrome-model-manifest", "--chrome-weights-sha256",
                    "--chrome-ml-library", "--chrome-ml-library-sha256", "--chrome-ml-runner",
                    "--chrome-ml-runner-sha256", "--chrome-ml-compute", "--dawn-library", "--dawn-library-sha256",
                    "--bridge-url", "--bridge-token-file", "--chrome-bin", "--chrome-profile")) {
                // Native Dawn is independent of the retired browser providers.
                if (!option.startsWith("--dawn-")) {
                    refusesAdmission(List.of(provider("example", Set.of(option))));
                }
                try {
                    StandaloneMain.parse(new String[] {option, "x"});
                    throw new AssertionError("retired option accepted: " + option);
                } catch (IllegalArgumentException refused) {
                    check(refused.getMessage().equals("unknown option " + option), option + " is unknown");
                }
            }
        } finally {
            Files.deleteIfExists(model);
            Files.deleteIfExists(temp);
        }
    }

    /** Inspects the compiled module exactly as packaged: a class directory or the module JAR. */
    private static void builtModuleHasNoProvider() throws Exception {
        URI location = ModelBackend.class.getProtectionDomain().getCodeSource().getLocation().toURI();
        Path root = Path.of(location);
        List<String> entries = new ArrayList<>();
        byte[] descriptor;
        if (Files.isDirectory(root)) {
            try (Stream<Path> walk = Files.walk(root)) {
                walk.filter(Files::isRegularFile).forEach(path ->
                        entries.add(root.relativize(path).toString().replace('\\', '/')));
            }
            descriptor = Files.readAllBytes(root.resolve("module-info.class"));
        } else {
            try (JarFile jar = new JarFile(root.toFile())) {
                jar.stream().forEach(entry -> entries.add(entry.getName()));
                try (InputStream in = jar.getInputStream(jar.getEntry("module-info.class"))) {
                    descriptor = in.readAllBytes();
                }
            }
        }
        check(!entries.isEmpty(), "the built module was found");
        for (String entry : entries) {
            String file = entry.substring(entry.lastIndexOf('/') + 1);
            check(!PROVIDER_CLASS.matcher(file).matches(), "no browser or bridge provider class: " + entry);
            check(!entry.startsWith("META-INF/services/"), "no service registration: " + entry);
        }
        ModuleDescriptor module = ModuleDescriptor.read(java.nio.ByteBuffer.wrap(descriptor));
        check(module.name().equals("io.synexia.chromellm.standalone"), "module name");
        check(module.provides().isEmpty(), "the default module provides no service");
        check(module.uses().equals(Set.of(ModelBackendProvider.class.getName())),
                "the default module only uses the separately packaged provider service");
        check(module.requires().stream().map(ModuleDescriptor.Requires::name)
                .allMatch(name -> name.equals("java.base") || name.equals("java.net.http")),
                "the default module still requires only JDK modules");
    }

    private static void admissionRefusesUnsafeProviders() {
        for (String name : new String[] {"cli", "jni", "gemini", "", "Upper", "bad name", "x".repeat(33)}) {
            refusesAdmission(List.of(provider(name, Set.of("--example-path"))));
        }
        refusesAdmission(List.of(provider(null, Set.of())));
        refusesAdmission(List.of(provider("example", Set.of("--example")), provider("example", Set.of())));
        for (String option : new String[] {"--prompt-file", "--backend", "--max-tokens", "--timeout-seconds",
                "--stdio", "--mcp-stdio", "--workspace", "--agent", "--agent-example", "example", "--Upper"}) {
            refusesAdmission(List.of(provider("example", Set.of(option))));
        }
        refusesAdmission(List.of(provider("example", null)));
        List<ModelBackendProvider> admitted = ModelBackendProviders.admit(List.of(
                provider("example", Set.of("--example-path", "--model", "--dawn-library", "--dawn-library-sha256"))));
        check(admitted.size() == 1, "a well-formed provider is admitted");
    }

    private static void refusesAdmission(List<ModelBackendProvider> providers) {
        try {
            ModelBackendProviders.admit(providers);
            throw new AssertionError("unsafe provider admitted");
        } catch (IllegalStateException refused) {
            check(true, "unsafe provider refused");
        }
    }

    private static ModelBackendProvider provider(String name, Set<String> options) {
        return new ModelBackendProvider() {
            @Override public String name() { return name; }
            @Override public Set<String> options() { return options; }
            @Override public ModelBackend open(Map<String, String> selected, Map<String, String> environment)
                    throws IOException {
                throw new IOException("test provider is never opened");
            }
        };
    }

    private static void check(boolean condition, String description) {
        checks++;
        if (!condition) throw new AssertionError(description);
    }
}
