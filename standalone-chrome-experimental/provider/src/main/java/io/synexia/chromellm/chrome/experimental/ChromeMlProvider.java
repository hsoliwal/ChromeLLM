// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.chrome.experimental;

import io.synexia.chromellm.standalone.ModelBackend;
import io.synexia.chromellm.standalone.ModelBackendProvider;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * EXPERIMENTAL {@code --backend chrome-ml}: Chrome's own on-device model through Chrome's own ML
 * library, from the local Chrome installation and the local model folder, both used in place.
 * Use of Chrome's library and model is subject to Chrome's terms and is the operator's own
 * responsibility; ChromeLLM ships, copies and redistributes neither.
 */
public final class ChromeMlProvider implements ModelBackendProvider {
    static final Set<String> OPTIONS = Set.of("--chrome-model-dir", "--chrome-model-manifest",
            "--chrome-weights-sha256", "--chrome-ml-library", "--chrome-ml-library-sha256",
            "--chrome-ml-runner", "--chrome-ml-runner-sha256", "--dawn-library", "--dawn-library-sha256",
            "--chrome-ml-compute");

    public ChromeMlProvider() { }

    @Override public String name() { return "chrome-ml"; }

    @Override public Set<String> options() { return OPTIONS; }

    @Override
    public ModelBackend open(Map<String, String> options, Map<String, String> environment) throws Exception {
        String weightsSha256 = Digests.parse(options.get("--chrome-weights-sha256"), "--chrome-weights-sha256");
        Path manifest = path(options, "--chrome-model-manifest");
        if (manifest == null && weightsSha256 == null) {
            throw new IllegalArgumentException(
                    "chrome-ml requires --chrome-model-manifest or --chrome-weights-sha256 to verify the model");
        }
        String compute = options.getOrDefault("--chrome-ml-compute", "gpu");
        if (!compute.equals("gpu") && !compute.equals("cpu")) {
            throw new IllegalArgumentException("--chrome-ml-compute must be gpu or cpu");
        }
        Path runner = path(options, "--chrome-ml-runner");
        if (runner == null) {
            throw new IllegalArgumentException("chrome-ml requires --chrome-ml-runner, built from "
                    + "standalone-chrome-experimental/native");
        }
        if (!System.getProperty("os.name", "").startsWith("Windows")) {
            throw new IllegalArgumentException("chrome-ml runs only on Windows: the runner and Chrome's ML library "
                    + "are Windows binaries");
        }
        return open(options, environment, null);
    }

    /** Opens the backend; {@code launcher} replaces the runner command only in contract tests. */
    static ChromeMlBackend open(Map<String, String> options, Map<String, String> environment, List<String> launcher)
            throws Exception {
        String weightsSha256 = Digests.parse(options.get("--chrome-weights-sha256"), "--chrome-weights-sha256");
        ChromeModelDirectory model = ChromeModelDirectory.open(path(options, "--chrome-model-dir"),
                path(options, "--chrome-model-manifest"), weightsSha256, environment);
        Path library = ChromeInstallation.library(path(options, "--chrome-ml-library"), environment);
        Path runner = regularFile(path(options, "--chrome-ml-runner"), "--chrome-ml-runner");
        Path dawn = options.containsKey("--dawn-library")
                ? regularFile(path(options, "--dawn-library"), "--dawn-library") : null;
        if (dawn == null && options.containsKey("--dawn-library-sha256")) {
            throw new IllegalArgumentException("--dawn-library-sha256 requires --dawn-library");
        }
        boolean gpu = options.getOrDefault("--chrome-ml-compute", "gpu").equals("gpu");
        return new ChromeMlBackend(model, library,
                Digests.parse(options.get("--chrome-ml-library-sha256"), "--chrome-ml-library-sha256"),
                launcher == null ? List.of(runner.toString()) : launcher, runner,
                Digests.parse(options.get("--chrome-ml-runner-sha256"), "--chrome-ml-runner-sha256"),
                dawn, Digests.parse(options.get("--dawn-library-sha256"), "--dawn-library-sha256"), gpu);
    }

    private static Path path(Map<String, String> options, String option) {
        String value = options.get(option);
        if (value == null) return null;
        if (value.isBlank()) throw new IllegalArgumentException(option + " must not be blank");
        return Path.of(value);
    }

    private static Path regularFile(Path path, String option) throws java.io.IOException {
        if (path == null || !Files.isRegularFile(path)) {
            throw new IllegalArgumentException(option + " must name an existing file");
        }
        return path.toRealPath();
    }
}
