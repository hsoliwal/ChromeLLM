// SPDX-License-Identifier: MIT
// Restored wiring of the chat bridge removed by 8a94b5a7e7 (PR #85), now a separately packaged provider.
package io.synexia.chromellm.chrome.experimental;

import io.synexia.chromellm.standalone.ModelBackend;
import io.synexia.chromellm.standalone.ModelBackendProvider;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

/**
 * EXPERIMENTAL {@code --backend bridge}: one loopback OpenAI-compatible chat-completions call, for
 * example to a local bridge in front of the Chrome on-device model. Options as before its removal:
 * {@code --bridge-url}, {@code --bridge-token-file} and {@code --model}.
 */
public final class ChatBridgeProvider implements ModelBackendProvider {
    static final Set<String> OPTIONS = Set.of("--bridge-url", "--bridge-token-file", "--model");

    public ChatBridgeProvider() { }

    @Override public String name() { return "bridge"; }

    @Override public Set<String> options() { return OPTIONS; }

    @Override
    public ModelBackend open(Map<String, String> options, Map<String, String> environment) throws IOException {
        return new ChatBridgeBackend(
                URI.create(options.getOrDefault("--bridge-url", ChatBridgeBackend.DEFAULT_SERVICE.toString())),
                options.getOrDefault("--model", ChatBridgeBackend.DEFAULT_MODEL), bridgeToken(options));
    }

    /** The bearer token for the chat bridge, or empty when no token file is named. Never echoed. */
    private static String bridgeToken(Map<String, String> options) throws IOException {
        if (!options.containsKey("--bridge-token-file")) return "";
        String name = options.get("--bridge-token-file");
        if (name == null || name.isBlank()) throw new IllegalArgumentException("missing --bridge-token-file");
        Path file = Path.of(name);
        if (!Files.isRegularFile(file) || Files.size(file) > 8192) {
            throw new IllegalArgumentException("--bridge-token-file must name a regular file of at most 8 KiB");
        }
        String token = Files.readString(file, StandardCharsets.US_ASCII).strip();
        if (token.isEmpty()) throw new IllegalArgumentException("--bridge-token-file is empty");
        return token;
    }
}
