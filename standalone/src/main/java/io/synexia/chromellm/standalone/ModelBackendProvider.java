// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.standalone;

import java.util.Map;
import java.util.Set;

/**
 * A separately packaged model provider, found through {@link java.util.ServiceLoader}.
 *
 * <p>This module registers no provider, so its own {@code --backend} values stay {@code cli},
 * {@code jni} and {@code gemini}. A provider becomes selectable only when its own artifact is on
 * the module path (or class path) next to this module. A provider cannot replace a built-in
 * backend, and it never receives the caller's session options such as {@code --prompt-file},
 * {@code --max-tokens}, {@code --timeout-seconds}, {@code --stdio} or the agent options.
 */
public interface ModelBackendProvider {
    /** The {@code --backend} value: lower-case ASCII letters, digits and hyphens. */
    String name();

    /** The backend options this provider accepts, each spelled {@code --name}. */
    Set<String> options();

    /**
     * Opens the backend from only the options it declared. Opening validates the configuration;
     * it must not run inference.
     */
    ModelBackend open(Map<String, String> options, Map<String, String> environment) throws Exception;
}
