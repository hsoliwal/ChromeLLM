// SPDX-License-Identifier: MIT
// Real packaged-model additions: Copyright © 2026 Hitesh Soliwal and Contributors to the Synexia Project; Apache-2.0.
package io.synexia.chromellm.standalone.consumer;

import io.synexia.chromellm.standalone.LlamaCppJniBackend;
import io.synexia.chromellm.standalone.ModelRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;

/** Independent public-API consumer, launched from its own JAR by the packaged JNI smoke test. */
public final class PackagedRuntimeConsumer {
    private PackagedRuntimeConsumer() { }

    public static void main(String[] args) throws Exception {
        if ((args.length != 1 && args.length != 2)
                || !(args[0].equals("true") || args[0].equals("false"))
                || (args.length == 2 && (args[0].equals("true") || args[1].isBlank()))) {
            throw new IllegalArgumentException("pass synthetic=true|false, optionally followed by a verified real model for false");
        }
        List<LlamaCppJniBackend.Device> devices = LlamaCppJniBackend.availableDevices();
        if (devices.isEmpty()) {
            throw new AssertionError("packaged Java API returned no registered device");
        }
        if (Boolean.parseBoolean(args[0])) {
            Path fixture = Files.createTempFile("require-default-packaged-fixture-", ".gguf");
            try {
                Files.writeString(fixture, "synthetic fixture, not model weights");
                try (LlamaCppJniBackend backend = LlamaCppJniBackend.fromPackagedRuntime(fixture, 1024, 2, 0)) {
                    if (backend.selectedDevice().isPresent()) {
                        throw new AssertionError("default packaged factory changed automatic device selection");
                    }
                    var response = backend.infer(new ModelRequest("packaged-factory", 8, Duration.ofSeconds(5)));
                    if (!response.text().equals("OK") || !backend.id().equals("llama.cpp-jni")) {
                        throw new AssertionError("packaged factory changed the existing native provider result");
                    }
                }
            } finally {
                Files.deleteIfExists(fixture);
            }
            verifySelectedFactory("require-cpu-packaged-fixture-", 0,
                    observedDevice(devices, "CPU", "CPU"));
            verifySelectedFactory("require-webgpu-packaged-fixture-", 3,
                    observedDevice(devices, "WebGPU", "WebGPU"));
            verifySelectionRefusals();
        } else if (args.length == 2) {
            verifyRealFactory(Path.of(args[1]), devices);
        }
        System.out.println("PACKAGED_API_READY " + (Boolean.parseBoolean(args[0])
                ? "synthetic factory inference, exact device selection and refusals"
                : args.length == 2 ? "real CPU factory inference, exact device selection and closed refusal"
                                   : "real device enumeration only"));
    }

    /** The owning harness verifies the pinned model offline before launching this independent consumer. */
    private static void verifyRealFactory(Path model, List<LlamaCppJniBackend.Device> devices) throws Exception {
        LlamaCppJniBackend.Device expected = devices.stream().filter(device -> device.type().equals("CPU"))
                .findFirst().orElseThrow(() -> new AssertionError("packaged native library has no CPU device"));
        String[] prompts = {
            "<|im_start|>user\nComplete the sentence: The sky is<|im_end|>\n<|im_start|>assistant\n",
            "<|im_start|>user\nWrite one short sentence about an oak tree.<|im_end|>\n<|im_start|>assistant\n"
        };
        LlamaCppJniBackend backend = LlamaCppJniBackend.fromPackagedRuntimeOnDevice(
                model, 512, 2, 0, expected.backend(), expected.name());
        try (backend) {
            for (String prompt : prompts) {
                var response = backend.infer(new ModelRequest(prompt, 8, Duration.ofSeconds(120)));
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(prompt.getBytes(StandardCharsets.UTF_8)));
                if (!backend.selectedDevice().orElseThrow().equals(expected) || response.text().isBlank()
                        || !backend.id().equals("llama.cpp-jni") || !response.backendId().equals(backend.id())
                        || !response.promptSha256().equals(hash)) {
                    throw new AssertionError("invalid selected packaged real-model response");
                }
                System.out.println("PACKAGED_REAL_TURN " + expected.backend() + "/" + expected.name()
                        + " prompt.sha256=" + hash + " response.utf16=" + response.text().length());
            }
        }
        backend.close();
        try {
            backend.infer(new ModelRequest(prompts[0], 8, Duration.ofSeconds(120)));
            throw new AssertionError("closed packaged real-model session accepted inference");
        } catch (IOException expectedFailure) {
            if (!expectedFailure.getMessage().contains("closed")) {
                throw new AssertionError("unexpected packaged real-model close refusal", expectedFailure);
            }
        }
        System.out.println("PACKAGED_REAL_MODEL_READY selected CPU; two inference turns; idempotent close; closed refusal");
    }

    private static LlamaCppJniBackend.Device observedDevice(List<LlamaCppJniBackend.Device> devices,
                                                           String backend, String name) {
        for (LlamaCppJniBackend.Device device : devices) {
            if (device.backend().equals(backend) && device.name().equals(name)) return device;
        }
        throw new AssertionError("synthetic registry is missing " + backend + "/" + name);
    }

    private static void verifySelectedFactory(String fixturePrefix, int gpuLayers,
                                              LlamaCppJniBackend.Device expected) throws Exception {
        // The native fixture rejects loading unless the exact selection reaches model parameters.
        Path fixture = Files.createTempFile(fixturePrefix, ".gguf");
        try {
            Files.writeString(fixture, "synthetic fixture, not model weights");
            try (LlamaCppJniBackend backend = LlamaCppJniBackend.fromPackagedRuntimeOnDevice(
                    fixture, 1024, 2, gpuLayers, expected.backend(), expected.name())) {
                if (!backend.selectedDevice().orElseThrow().equals(expected)) {
                    throw new AssertionError("packaged factory did not retain the observed device");
                }
                for (int turn = 0; turn < 2; turn++) {
                    var response = backend.infer(new ModelRequest(
                            "packaged-selected-" + turn, 8, Duration.ofSeconds(5)));
                    if (!response.text().equals("OK") || !backend.id().equals("llama.cpp-jni")) {
                        throw new AssertionError("packaged device selection did not survive inference");
                    }
                }
            }
        } finally {
            Files.deleteIfExists(fixture);
        }
    }

    private static void verifySelectionRefusals() throws Exception {
        Path fixture = Files.createTempFile("packaged-selection-refusal-", ".gguf");
        try {
            Files.writeString(fixture, "synthetic fixture, not model weights");
            expectSelectionFailure(fixture, 3, "Missing", "GPU0", "not registered");
            expectSelectionFailure(fixture, 3, "WebGPU", "Missing", "not registered");
            expectSelectionFailure(fixture, 3, "Duplicate", "same", "ambiguous");
            expectSelectionFailure(fixture, 0, "WebGPU", "WebGPU", "positive GPU layers");
            expectSelectionFailure(fixture, 1, "CPU", "CPU", "zero GPU layers");
        } finally {
            Files.deleteIfExists(fixture);
        }
    }

    private static void expectSelectionFailure(Path model, int gpuLayers, String backend,
                                                String device, String message) throws Exception {
        try (LlamaCppJniBackend unexpected = LlamaCppJniBackend.fromPackagedRuntimeOnDevice(
                model, 1024, 2, gpuLayers, backend, device)) {
            throw new AssertionError("packaged factory accepted invalid selection: " + unexpected.id());
        } catch (IOException expected) {
            if (!expected.getMessage().contains(message)) {
                throw new AssertionError("unexpected packaged selection refusal", expected);
            }
        }
    }
}
