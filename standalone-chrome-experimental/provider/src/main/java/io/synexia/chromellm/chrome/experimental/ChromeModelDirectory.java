// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.chrome.experimental;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chrome's on-device model folder ({@code OptGuideOnDeviceModel/<version>}) or the owner's own copy
 * of it, used in place. Before each model load the listed files are checked against owner-supplied
 * SHA-256 values: in full the first time, and again whenever a file's size, times or identity
 * change. Nothing in the folder is copied, moved or written.
 *
 * <p>Manifest format, one file per line: {@code <sha256>  <bytes>  <relative path>}. Blank lines and
 * lines starting with {@code #} are ignored; paths use {@code /} (or {@code \}) and stay inside the
 * folder. The manifest must list {@code weights.bin}; files it does not list are never read.
 */
final class ChromeModelDirectory {
    static final String WEIGHTS = "weights.bin";
    /** Also bounds the entry count: a manifest line is at least 70 bytes. */
    static final int MAX_MANIFEST_BYTES = 64 * 1024;
    private static final Pattern LINE = Pattern.compile("([0-9A-Fa-f]{64})[ \\t]+([0-9]{1,19})[ \\t]+(\\S.*)");
    private static final Pattern VERSION = Pattern.compile("[0-9]{1,9}(\\.[0-9]{1,9}){1,3}");
    private static final Pattern IDENTITY = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

    /** One file the owner recorded; {@code bytes} is {@code -1} when only the digest was supplied. */
    record Entry(String path, long bytes, String sha256) { }

    private record Stamp(long size, Object modified, Object created, Object key) { }

    private final Path directory;
    private final List<Entry> entries;
    private final Map<String, Stamp> verified = new HashMap<>();

    private ChromeModelDirectory(Path directory, List<Entry> entries) {
        this.directory = directory;
        this.entries = List.copyOf(entries);
    }

    /**
     * Opens the explicit folder, or discovers Chrome's own folder, and reads the owner's expected
     * digests. At least one of {@code manifest} and {@code weightsSha256} is required. No file is
     * hashed here; that happens before the first model load.
     */
    static ChromeModelDirectory open(Path explicit, Path manifest, String weightsSha256,
                                     Map<String, String> environment) throws IOException {
        if (manifest == null && weightsSha256 == null) {
            throw new IllegalArgumentException(
                    "chrome-ml requires --chrome-model-manifest or --chrome-weights-sha256 to verify the model");
        }
        Path folder = explicit != null ? explicit : discover(environment);
        Path real;
        try {
            real = folder.toRealPath();
        } catch (IOException missing) {
            throw new IllegalArgumentException("Chrome model folder does not exist: " + folder);
        }
        if (!Files.isDirectory(real)) throw new IllegalArgumentException("Chrome model folder is not a directory");
        Map<String, Entry> expected = new LinkedHashMap<>();
        if (manifest != null) {
            for (Entry entry : parseManifest(manifest)) expected.put(key(entry.path()), entry);
        }
        if (weightsSha256 != null) {
            Entry listed = expected.get(WEIGHTS);
            if (listed != null && !listed.sha256().equals(weightsSha256)) {
                throw new IllegalArgumentException("--chrome-weights-sha256 contradicts the manifest's weights.bin");
            }
            if (listed == null) expected.put(WEIGHTS, new Entry(WEIGHTS, -1, weightsSha256));
        }
        return new ChromeModelDirectory(real, new ArrayList<>(expected.values()));
    }

    /** Chrome's newest local model under {@code %LOCALAPPDATA%\Google\Chrome\User Data\OptGuideOnDeviceModel}. */
    static Path discover(Map<String, String> environment) throws IOException {
        String local = environment.get("LOCALAPPDATA");
        if (local == null || local.isBlank()) {
            throw new IllegalArgumentException("--chrome-model-dir is required when LOCALAPPDATA is not set");
        }
        Path root = Path.of(local, "Google", "Chrome", "User Data", "OptGuideOnDeviceModel");
        Path best = null;
        if (Files.isDirectory(root)) {
            try (DirectoryStream<Path> versions = Files.newDirectoryStream(root)) {
                for (Path version : versions) {
                    String name = version.getFileName().toString();
                    if (!VERSION.matcher(name).matches() || !Files.isRegularFile(version.resolve(WEIGHTS))) continue;
                    if (best == null || compareVersions(name, best.getFileName().toString()) > 0) best = version;
                }
            }
        }
        if (best == null) {
            throw new IllegalArgumentException("no Chrome on-device model was found under " + root
                    + "; pass --chrome-model-dir");
        }
        return best;
    }

    static int compareVersions(String left, String right) {
        String[] a = left.split("\\.");
        String[] b = right.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            long x = i < a.length ? Long.parseLong(a[i]) : 0;
            long y = i < b.length ? Long.parseLong(b[i]) : 0;
            if (x != y) return Long.compare(x, y);
        }
        return 0;
    }

    static List<Entry> parseManifest(Path manifest) throws IOException {
        byte[] bytes;
        try (InputStream in = Files.newInputStream(manifest)) {
            bytes = in.readNBytes(MAX_MANIFEST_BYTES + 1);
        }
        if (bytes.length > MAX_MANIFEST_BYTES) throw new IOException("model manifest exceeds 64 KiB");
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException malformed) {
            throw new IOException("model manifest is not UTF-8");
        }
        if (text.startsWith("﻿")) text = text.substring(1);
        List<Entry> entries = new ArrayList<>();
        Map<String, Boolean> seen = new HashMap<>();
        int number = 0;
        for (String raw : text.split("\n", -1)) {
            number++;
            String line = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
            if (line.isBlank() || line.startsWith("#")) continue;
            Matcher match = LINE.matcher(line);
            if (!match.matches()) throw new IOException("model manifest line " + number + " is not <sha256>  <bytes>  <path>");
            String path = relative(match.group(3), number);
            long size;
            try {
                size = Long.parseLong(match.group(2));
            } catch (NumberFormatException overflow) {
                throw new IOException("model manifest line " + number + " has an invalid byte count");
            }
            if (seen.put(key(path), Boolean.TRUE) != null) {
                throw new IOException("model manifest lists " + path + " twice");
            }
            entries.add(new Entry(path, size, match.group(1).toLowerCase(Locale.ROOT)));
        }
        if (!seen.containsKey(WEIGHTS)) throw new IOException("model manifest must list weights.bin");
        return entries;
    }

    private static String relative(String value, int number) throws IOException {
        String path = value.replace('\\', '/');
        boolean bad = path.startsWith("/") || path.contains(":") || path.endsWith("/")
                || path.chars().anyMatch(c -> c < 32 || c == 127);
        for (String part : path.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..") || part.isBlank()) bad = true;
        }
        if (bad) throw new IOException("model manifest line " + number + " has an unsafe relative path");
        return path;
    }

    /** Case-insensitive, as on the Windows file system that holds Chrome's model. */
    private static String key(String path) {
        return path.toLowerCase(Locale.ROOT);
    }

    Path directory() { return directory; }

    List<Entry> entries() { return entries; }

    /** The folder name when it is a safe identifier, such as {@code 2025.8.8.1141}. */
    String version() {
        String name = directory.getFileName() == null ? "" : directory.getFileName().toString();
        return IDENTITY.matcher(name).matches() ? name : "local";
    }

    /**
     * Verifies the recorded files and returns {@code weights.bin} in place. A file whose size, times
     * and identity are unchanged since its last full check is not hashed again.
     */
    synchronized Path verifiedWeights() throws IOException {
        for (Entry entry : entries) {
            Path file = inside(entry.path());
            BasicFileAttributes before = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            Stamp stamp = stamp(before);
            if (stamp.equals(verified.get(key(entry.path())))) continue;
            verified.remove(key(entry.path()));
            if (entry.bytes() >= 0 && before.size() != entry.bytes()) {
                throw new IOException(entry.path() + " has " + before.size() + " bytes; the owner recorded " + entry.bytes());
            }
            if (!Digests.sha256(file).equals(entry.sha256())) {
                throw new IOException(entry.path() + " does not match its recorded SHA-256");
            }
            Stamp after = stamp(Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS));
            if (!after.equals(stamp)) throw new IOException(entry.path() + " changed while it was being verified");
            verified.put(key(entry.path()), stamp);
        }
        for (Entry entry : entries) {
            if (key(entry.path()).equals(WEIGHTS)) return inside(entry.path());
        }
        throw new IllegalStateException("weights.bin is always recorded");
    }

    /** The real file for a listed path; it must be a regular file inside the folder, never a link out. */
    private Path inside(String path) throws IOException {
        Path candidate = directory.resolve(path.replace('/', directory.getFileSystem().getSeparator().charAt(0)));
        Path real;
        try {
            real = candidate.toRealPath();
        } catch (IOException missing) {
            throw new IOException("the Chrome model folder has no " + path);
        }
        if (!real.startsWith(directory) || !Files.isRegularFile(real, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException(path + " is not a regular file inside the Chrome model folder");
        }
        return real;
    }

    private static Stamp stamp(BasicFileAttributes attributes) {
        return new Stamp(attributes.size(), attributes.lastModifiedTime(), attributes.creationTime(),
                Objects.requireNonNullElse(attributes.fileKey(), "none"));
    }
}
