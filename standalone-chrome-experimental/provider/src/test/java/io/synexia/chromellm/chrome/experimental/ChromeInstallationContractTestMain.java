// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.chrome.experimental;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** Chrome's ML library is used only inside a local Chrome installation; synthetic layout, no Chrome. */
public final class ChromeInstallationContractTestMain {
    private static int checks;

    private ChromeInstallationContractTestMain() { }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("chromellm-chrome-install-contract-");
        try {
            Path system = application(root.resolve("Program Files"), "Chrome");
            Path user = application(root.resolve("Local"), "Chrome");
            Path canary = application(root.resolve("Local"), "Chrome SxS");
            Path newest = library(system, "158.0.8127.108");
            library(system, "150.0.7871.115");
            Files.createDirectories(user.resolve("150.0.7871.115"));
            library(canary, "157.0.1.1");
            Map<String, String> environment = Map.of("ProgramFiles", root.resolve("Program Files").toString(),
                    "LOCALAPPDATA", root.resolve("Local").toString());
            check(ChromeInstallation.discover(environment).equals(newest), "the newest installed library is chosen");
            check(ChromeInstallation.library(null, environment).equals(newest.toRealPath()), "discovered and admitted");
            Path older = system.resolve("150.0.7871.115").resolve(ChromeInstallation.LIBRARY);
            check(ChromeInstallation.library(older, environment).equals(older.toRealPath()),
                    "an explicit library inside an installation is accepted");

            Path copy = Files.createDirectories(root.resolve("repo/runtime")).resolve(ChromeInstallation.LIBRARY);
            Files.writeString(copy, "a copied library");
            refused(copy, "a repository-local copy, as the removed runner used, is refused");
            Path versionCopy = Files.createDirectories(root.resolve("elsewhere/158.0.8127.108"))
                    .resolve(ChromeInstallation.LIBRARY);
            Files.writeString(versionCopy, "a copied library");
            refused(versionCopy, "a version folder without chrome.exe beside it is refused");
            Path renamed = system.resolve("158.0.8127.108/chrome_ml.dll");
            Files.writeString(renamed, "another library");
            refused(renamed, "only Chrome's ML library itself is loaded");
            Path badVersion = Files.createDirectories(system.resolve("latest")).resolve(ChromeInstallation.LIBRARY);
            Files.writeString(badVersion, "library");
            refused(badVersion, "the parent folder must be a Chrome version");
            refused(root.resolve("absent.dll"), "a missing library is refused");
            try {
                Path inside = Files.createDirectories(system.resolve("159.0.0.1")).resolve(ChromeInstallation.LIBRARY);
                Files.createSymbolicLink(inside, copy);
                refused(inside, "a link from an installation to a copy elsewhere is refused");
                Files.delete(inside);
            } catch (UnsupportedOperationException | IOException noLinks) {
                check(true, "symbolic links are unavailable on this file system");
            }
            Throwable none = fails(IllegalArgumentException.class,
                    () -> ChromeInstallation.discover(Map.of("ProgramFiles", root.resolve("nothing").toString())));
            check(none.getMessage().contains("--chrome-ml-library"), "no installation names the explicit option");
            fails(IllegalArgumentException.class, () -> ChromeInstallation.discover(Map.of()));
        } finally {
            ChromeMlBackendContractTestMain.deleteTree(root);
        }
        System.out.println("Chrome installation contract checks passed: " + checks);
    }

    private static Path application(Path base, String channel) throws IOException {
        Path application = Files.createDirectories(base.resolve("Google").resolve(channel).resolve("Application"));
        Files.writeString(application.resolve("chrome.exe"), "synthetic browser launcher");
        return application;
    }

    private static Path library(Path application, String version) throws IOException {
        Path library = Files.createDirectories(application.resolve(version)).resolve(ChromeInstallation.LIBRARY);
        Files.writeString(library, "synthetic ML library " + version);
        return library;
    }

    private static void refused(Path candidate, String description) throws Exception {
        try {
            ChromeInstallation.admit(candidate);
            throw new AssertionError(description);
        } catch (IllegalArgumentException refused) {
            check(true, description);
        }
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

    @FunctionalInterface
    private interface Throwing { void run() throws Exception; }
}
