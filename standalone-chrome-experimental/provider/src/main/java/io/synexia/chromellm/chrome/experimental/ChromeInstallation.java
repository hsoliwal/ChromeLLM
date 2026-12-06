// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.chrome.experimental;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Chrome's ML library ({@code optimization_guide_internal.dll}), loaded only where the local Chrome
 * installation put it: {@code ...\Application\<version>\} beside {@code ...\Application\chrome.exe}.
 * A copy elsewhere, such as the repository-local {@code runtime\} folder of the removed runner, is
 * refused. ChromeLLM never ships, copies or redistributes this library.
 */
final class ChromeInstallation {
    static final String LIBRARY = "optimization_guide_internal.dll";
    /** The restored runner copies the library path into a {@code MAX_PATH} buffer. */
    static final int MAX_LIBRARY_PATH = 259;
    private static final Pattern VERSION = Pattern.compile("[0-9]{1,6}(\\.[0-9]{1,6}){3}");

    private ChromeInstallation() { }

    /** The explicit library, or the newest one in a local Chrome installation; either way admitted below. */
    static Path library(Path explicit, Map<String, String> environment) throws IOException {
        return admit(explicit != null ? explicit : discover(environment));
    }

    static Path admit(Path candidate) throws IOException {
        Path real;
        try {
            real = candidate.toRealPath();
        } catch (IOException missing) {
            throw new IllegalArgumentException("Chrome's ML library does not exist: " + candidate);
        }
        Path version = real.getParent();
        Path application = version == null ? null : version.getParent();
        if (!Files.isRegularFile(real) || !real.getFileName().toString().equalsIgnoreCase(LIBRARY)
                || application == null || !VERSION.matcher(version.getFileName().toString()).matches()
                || !Files.isRegularFile(application.resolve("chrome.exe"))) {
            throw new IllegalArgumentException("Chrome's ML library is loaded only from a local Chrome installation: "
                    + "Application\\<version>\\" + LIBRARY + " beside Application\\chrome.exe");
        }
        if (real.toString().length() > MAX_LIBRARY_PATH) {
            throw new IllegalArgumentException("Chrome's ML library path is longer than the runner accepts");
        }
        return real;
    }

    /** Stable, Beta, Dev and Canary installations, system-wide and per user; the newest version wins. */
    static Path discover(Map<String, String> environment) throws IOException {
        List<Path> applications = new ArrayList<>();
        for (String variable : List.of("ProgramFiles", "ProgramW6432", "ProgramFiles(x86)", "LOCALAPPDATA")) {
            String base = environment.get(variable);
            if (base == null || base.isBlank()) continue;
            for (String channel : List.of("Chrome", "Chrome Beta", "Chrome Dev", "Chrome SxS")) {
                Path application = Path.of(base, "Google", channel, "Application");
                if (Files.isRegularFile(application.resolve("chrome.exe"))) applications.add(application);
            }
        }
        Path best = null;
        for (Path application : applications) {
            try (DirectoryStream<Path> versions = Files.newDirectoryStream(application)) {
                for (Path version : versions) {
                    String name = version.getFileName().toString();
                    if (!VERSION.matcher(name).matches() || !Files.isRegularFile(version.resolve(LIBRARY))) continue;
                    if (best == null || ChromeModelDirectory.compareVersions(
                            name, best.getParent().getFileName().toString()) > 0) {
                        best = version.resolve(LIBRARY);
                    }
                }
            }
        }
        if (best == null) {
            throw new IllegalArgumentException("Chrome's ML library was not found in a local Chrome installation; "
                    + "pass --chrome-ml-library");
        }
        return best;
    }
}
