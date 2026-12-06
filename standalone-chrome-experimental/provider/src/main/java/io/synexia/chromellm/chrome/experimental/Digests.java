// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.chrome.experimental;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

/** SHA-256 of local files and owner-supplied digests. Reading only: nothing is copied or written. */
final class Digests {
    private static final Pattern HEX = Pattern.compile("[0-9A-Fa-f]{64}");

    private Digests() { }

    /** A lower-case digest, or {@code null} when absent; malformed input is refused. */
    static String parse(String value, String option) {
        if (value == null) return null;
        if (!HEX.matcher(value).matches()) {
            throw new IllegalArgumentException(option + " must be 64 hexadecimal characters");
        }
        return value.toLowerCase(Locale.ROOT);
    }

    static String sha256(Path file) throws IOException {
        MessageDigest digest = digest();
        byte[] buffer = new byte[1 << 20];
        try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            for (int read; (read = in.read(buffer)) >= 0; ) digest.update(buffer, 0, read);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    static String sha256(byte[] bytes) {
        return HexFormat.of().formatHex(digest().digest(bytes));
    }

    /** Refuses a pinned file whose current bytes differ from the owner's recorded digest. */
    static void requirePinned(Path file, String expected, String what) throws IOException {
        if (expected != null && !expected.equals(sha256(file))) {
            throw new IOException(what + " does not match its recorded SHA-256");
        }
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 unavailable", unavailable);
        }
    }
}
