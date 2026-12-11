// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.standalone;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.regex.Pattern;

/** Finds and admits separately packaged providers. This module itself registers none. */
final class ModelBackendProviders {
    /** The backends this module implements; no provider may claim one of these names. */
    static final Set<String> BUILT_IN_BACKENDS = Set.of("cli", "jni", "gemini");
    /** A stale provider JAR must not restore a retired browser backend. */
    private static final Set<String> RETIRED_BACKENDS =
            Set.of("chrome", "chrome-ml", "chromeml", "chrome-bridge", "bridge");
    /** Options that belong to the caller's session rather than to any backend. */
    static final Set<String> SESSION_OPTIONS = Set.of("--backend", "--prompt-file", "--max-tokens",
            "--timeout-seconds", "--stdio", "--mcp-stdio", "--list-devices", "--agent", "--agent-endpoint",
            "--agent-token-env", "--agent-max-steps", "--agent-max-context-bytes",
            "--agent-max-tool-result-bytes", "--agent-max-calls", "--workspace");
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9-]{0,31}");
    private static final Pattern OPTION = Pattern.compile("--[a-z][a-z0-9-]{0,63}");

    private ModelBackendProviders() { }

    /** The installed providers; an invalid registration fails closed rather than being skipped. */
    static List<ModelBackendProvider> installed() {
        List<ModelBackendProvider> found = new ArrayList<>();
        for (ModelBackendProvider provider : ServiceLoader.load(ModelBackendProvider.class)) {
            found.add(provider);
        }
        return admit(found);
    }

    /** Rejects built-in or duplicate names and options that would shadow session or agent controls. */
    static List<ModelBackendProvider> admit(List<ModelBackendProvider> providers) {
        Set<String> names = new HashSet<>();
        for (ModelBackendProvider provider : providers) {
            String name = provider.name();
            if (name == null || !NAME.matcher(name).matches() || BUILT_IN_BACKENDS.contains(name)
                    || !names.add(name)) {
                throw new IllegalStateException("model backend provider has an invalid or duplicate name");
            }
            if (RETIRED_BACKENDS.contains(name)) {
                throw new IllegalStateException("remove the retired browser provider from the class or module path");
            }
            Set<String> options = provider.options();
            if (options == null) throw new IllegalStateException("model backend provider " + name + " has no options");
            for (String option : options) {
                if (option == null || !OPTION.matcher(option).matches() || SESSION_OPTIONS.contains(option)
                        || option.startsWith("--agent") || option.startsWith("--chrome-")
                        || option.equals("--bridge-url") || option.equals("--bridge-token-file")) {
                    throw new IllegalStateException("model backend provider " + name + " declares an invalid option");
                }
            }
        }
        return List.copyOf(providers);
    }

    static ModelBackendProvider named(String name) {
        for (ModelBackendProvider provider : installed()) {
            if (provider.name().equals(name)) return provider;
        }
        return null;
    }

    static boolean declares(String option) {
        for (ModelBackendProvider provider : installed()) {
            if (provider.options().contains(option)) return true;
        }
        return false;
    }
}
