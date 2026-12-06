// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.chrome.experimental;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Map;

/** Manifest format, discovery and in-place verification of the Chrome model folder, on synthetic files. */
public final class ChromeModelDirectoryContractTestMain {
    private static int checks;

    private ChromeModelDirectoryContractTestMain() { }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("chromellm-chrome-model-contract-");
        try {
            ChromeMlBackendContractTestMain.Fixture fixture = new ChromeMlBackendContractTestMain.Fixture(root);
            manifestFormat(root, fixture);
            discovery(root, fixture);
            verification(root, fixture);
        } finally {
            ChromeMlBackendContractTestMain.deleteTree(root);
        }
        System.out.println("Chrome model folder contract checks passed: " + checks);
    }

    private static void manifestFormat(Path root, ChromeMlBackendContractTestMain.Fixture fixture) throws Exception {
        List<ChromeModelDirectory.Entry> entries = ChromeModelDirectory.parseManifest(fixture.manifest);
        check(entries.size() == 6, "comments and CRLF line ends are accepted");
        check(entries.getFirst().path().equals("weights.bin") && entries.getFirst().bytes() == 30, "first entry");
        check(entries.stream().anyMatch(entry -> entry.path().equals("_metadata/verified_contents.json")), "nested path");
        String weights = Digests.sha256(fixture.model.resolve("weights.bin"));
        Path manifest = root.resolve("variant.SHA256SUMS");
        Files.writeString(manifest, "\uFEFF" + weights.toUpperCase() + "\t30\tweights.bin\n\n"
                + Digests.sha256(fixture.model.resolve("_metadata/verified_contents.json")) + "  2  _metadata\\verified_contents.json\n");
        entries = ChromeModelDirectory.parseManifest(manifest);
        check(entries.getFirst().sha256().equals(weights), "BOM, tabs and upper-case hex are normalised");
        check(entries.get(1).path().equals("_metadata/verified_contents.json"), "Windows separators are normalised");
        String line = weights + "  30  ";
        for (String bad : List.of(
                line + "manifest.json\n",
                line + "weights.bin\n" + line + "WEIGHTS.BIN\n",
                line + "weights.bin\n" + line + "../outside.bin\n",
                line + "weights.bin\n" + line + "/etc/passwd\n",
                line + "weights.bin\n" + line + "C:/Windows/win.ini\n",
                line + "weights.bin\n" + line + "a//b\n",
                line + "weights.bin\n" + line + "./weights.bin\n",
                line + "weights.bin\n" + line + "folder/\n",
                weights.substring(1) + "  30  weights.bin\n",
                weights + "  -1  weights.bin\n",
                weights + "  99999999999999999999  weights.bin\n",
                weights + " weights.bin\n",
                "")) {
            Files.writeString(manifest, bad, StandardCharsets.UTF_8);
            fails(IOException.class, () -> ChromeModelDirectory.parseManifest(manifest));
        }
        Files.write(manifest, new byte[] {(byte) 0xc3, (byte) 0x28});
        fails(IOException.class, () -> ChromeModelDirectory.parseManifest(manifest));
        Files.write(manifest, new byte[ChromeModelDirectory.MAX_MANIFEST_BYTES + 1]);
        Throwable large = fails(IOException.class, () -> ChromeModelDirectory.parseManifest(manifest));
        check(large.getMessage().contains("64 KiB"), "the manifest read is bounded");
        Throwable missing = fails(IllegalArgumentException.class,
                () -> ChromeModelDirectory.open(fixture.model, null, null, Map.of()));
        check(missing.getMessage().contains("--chrome-model-manifest or --chrome-weights-sha256"), "a digest is required");
        fails(IllegalArgumentException.class, () -> ChromeModelDirectory.open(fixture.model, fixture.manifest,
                "0".repeat(64), Map.of()));
    }

    private static void discovery(Path root, ChromeMlBackendContractTestMain.Fixture fixture) throws Exception {
        Path models = fixture.model.getParent();
        Path older = Files.createDirectories(models.resolve("2024.12.31.9"));
        Files.writeString(older.resolve("weights.bin"), "older");
        Files.createDirectories(models.resolve("2026.1.1.1"));
        Files.createDirectories(models.resolve("not-a-version")).resolve("weights.bin");
        Files.writeString(models.resolve("not-a-version").resolve("weights.bin"), "ignored");
        try {
            check(ChromeModelDirectory.discover(fixture.environment).equals(fixture.model),
                    "the newest version that holds weights.bin is chosen");
            ChromeModelDirectory found = ChromeModelDirectory.open(null, fixture.manifest, null, fixture.environment);
            check(found.directory().equals(fixture.model.toRealPath()), "discovery opens Chrome's own folder");
            check(found.version().equals("2025.8.8.1141"), "version from the folder name");
        } finally {
            ChromeMlBackendContractTestMain.deleteTree(older);
            ChromeMlBackendContractTestMain.deleteTree(models.resolve("2026.1.1.1"));
            ChromeMlBackendContractTestMain.deleteTree(models.resolve("not-a-version"));
        }
        fails(IllegalArgumentException.class, () -> ChromeModelDirectory.discover(Map.of()));
        fails(IllegalArgumentException.class, () -> ChromeModelDirectory.discover(Map.of("LOCALAPPDATA",
                root.resolve("nowhere").toString())));
        check(ChromeModelDirectory.compareVersions("2025.10.1.1", "2025.9.30.99") > 0, "numeric version order");
        fails(IllegalArgumentException.class, () -> ChromeModelDirectory.open(root.resolve("absent"),
                fixture.manifest, null, Map.of()));
        fails(IllegalArgumentException.class, () -> ChromeModelDirectory.open(fixture.manifest,
                fixture.manifest, null, Map.of()));
    }

    private static void verification(Path root, ChromeMlBackendContractTestMain.Fixture fixture) throws Exception {
        ChromeModelDirectory model = ChromeModelDirectory.open(fixture.model, fixture.manifest, null, Map.of());
        check(model.verifiedWeights().equals(fixture.model.toRealPath().resolve("weights.bin")),
                "the verified weights are the original file in place");
        Files.writeString(fixture.model.resolve("desktop.ini"), "[.ShellClassInfo]");
        check(model.verifiedWeights() != null, "an unlisted file, such as one a sync client adds, is never read");
        Files.delete(fixture.model.resolve("desktop.ini"));
        Path config = fixture.model.resolve("on_device_model_execution_config.pb");
        String original = Files.readString(config);
        FileTime time = Files.getLastModifiedTime(config);
        Files.writeString(config, "Synthetic config");
        Files.setLastModifiedTime(config, FileTime.fromMillis(time.toMillis() + 5000));
        Throwable changed = fails(IOException.class, model::verifiedWeights);
        check(changed.getMessage().startsWith("on_device_model_execution_config.pb does not match"),
                "every listed file is verified, not only weights.bin");
        Files.writeString(config, original);
        Files.setLastModifiedTime(config, time);
        model.verifiedWeights();
        Files.delete(fixture.model.resolve("encoder_cache.bin"));
        Throwable absent = fails(IOException.class, model::verifiedWeights);
        check(absent.getMessage().contains("has no encoder_cache.bin"), "a missing listed file is refused");
        Files.writeString(fixture.model.resolve("encoder_cache.bin"), "");
        model.verifiedWeights();
        Path wrongSize = root.resolve("wrong-size.SHA256SUMS");
        Files.writeString(wrongSize, Digests.sha256(fixture.model.resolve("weights.bin")) + "  31  weights.bin\n");
        Throwable size = fails(IOException.class,
                ChromeModelDirectory.open(fixture.model, wrongSize, null, Map.of())::verifiedWeights);
        check(size.getMessage().equals("weights.bin has 30 bytes; the owner recorded 31"),
                "the recorded byte count is enforced even when the digest matches");
        Path outside = Files.writeString(root.resolve("outside.json"), "[]");
        Path link = fixture.model.resolve("_metadata/verified_contents.json");
        byte[] saved = Files.readAllBytes(link);
        Files.delete(link);
        try {
            Files.createSymbolicLink(link, outside);
            Throwable escaped = fails(IOException.class, model::verifiedWeights);
            check(escaped.getMessage().contains("not a regular file inside"), "a link out of the folder is refused");
        } catch (UnsupportedOperationException | IOException noLinks) {
            check(true, "symbolic links are unavailable on this file system");
        } finally {
            Files.deleteIfExists(link);
            Files.write(link, saved);
        }
        model.verifiedWeights();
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
