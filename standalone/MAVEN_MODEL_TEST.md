<!-- SPDX-License-Identifier: MIT -->

# Maven model download, cache and real JNI verification

Maven can acquire ChromeLLM's published model binary and execute it as part of
`verify`. The `real-model-test` profile downloads the pinned GGUF only on a cache
miss, verifies its full SHA-256 and byte count, then invokes the real CPU JNI
provider in a separate JVM with `-Xcheck:jni`.

The existing `real-model` profile and `dawn-binary` profile remain available for
the native binary smoke checks described in [FORK_NATIVE_SMART_BUILD.md](FORK_NATIVE_SMART_BUILD.md).
The existing five-argument real-GGUF runner still checks SmartBuild receipts,
same-size cache corruption and native lifecycle; `real-model-test` uses its
six-argument entry point for a caller-pinned model, exact size and Maven offline policy.

## Build and test with one Maven invocation

Supply a clean llama.cpp source checkout and its full 40-character commit. This
example uses the public [`ggml-org/llama.cpp`](https://github.com/ggml-org/llama.cpp)
at commit `889f2ec96deacbc2d8a9a67dbe181eaa43a2fb3b`, the source and profiles the
`real-model` CI job uses:

```sh
git clone https://github.com/ggml-org/llama.cpp.git /absolute/path/to/llama.cpp
git -C /absolute/path/to/llama.cpp checkout --detach 889f2ec96deacbc2d8a9a67dbe181eaa43a2fb3b
mvn -B -ntp -f standalone/pom.xml -Pfork-native,real-model-test \
  -Dchromellm.fork.source=/absolute/path/to/llama.cpp \
  -Dchromellm.fork.commit=889f2ec96deacbc2d8a9a67dbe181eaa43a2fb3b verify
```

A checkout of the private `hsoliwal/synexia-llmcpp` fork also works if you have
access to that repository. Pass its path in `chromellm.fork.source` and its own
full commit in `chromellm.fork.commit`.

The `fork-native` profile validates the exact Git revision and clean worktree,
then runs the existing CMake JNI build. The `real-model-test` profile performs
model acquisition and real inference during `integration-test`. Native compile,
download, digest, size and inference failures all fail Maven.

Public GitHub CI acquires its native source using the previously tested public
donor `ggml-org/llama.cpp@889f2ec96deacbc2d8a9a67dbe181eaa43a2fb3b`. It executes the
same Maven profiles and then an offline smart-build recipe. Private fork checkout
continues to use the operator's existing Git access; public CI needs no credential
for another private repository.

## Pinned model and cache settings

| Maven property | Default |
| --- | --- |
| `chromellm.real.model.url` | [ChromeLLM `weights.bin`](https://github.com/hsoliwal/ChromeLLM/releases/download/model-smollm2-135m-q4km-8030f045/weights.bin) |
| `chromellm.real.model.sha256` | `8030f04528538d47bda434f6f0bdf3952c40a58123e4d5e755332f23731a8684` |
| `chromellm.real.model.bytes` | `105454144` |
| `chromellm.real.model.cache` | `${settings.localRepository}/io/synexia/chromellm/models` |
| `chromellm.real.library` | `${project.build.directory}/fork-native/libchromellm_llama_jni.so` |

The model is SmolLM2-135M-Instruct Q4_K_M, an unchanged GGUF distributed with an
Apache-2.0 license and notice in the [model release](https://github.com/hsoliwal/ChromeLLM/releases/tag/model-smollm2-135m-q4km-8030f045).
This small model exercises integration and lifecycle behavior. Passing these
checks does not measure code-repair quality or qualify a different model.

Override the URL, SHA-256 and exact byte count together to test another approved
model. The download follows up to five HTTPS redirects and verifies the final
bytes before opening the model. Staging files are removed on failure. Existing
cache entries are rehashed on every use, and a corrupt entry fails explicitly.
The model stays in the cache and is not packaged into the Java JAR.

The default library path is for Linux. On macOS or Windows, supply the actual
`.dylib` or `.dll` with `-Dchromellm.real.library=...`, and configure the dependent
native library search path for that build. The real-model CI gate runs on Linux;
the existing Java and synthetic JNI gates retain their three-platform matrix.

## Offline reuse

Repeat the invocation with `-o` after the Maven plugins and model are cached:

```sh
mvn -o -B -ntp -f standalone/pom.xml -Pfork-native,real-model-test \
  -Dchromellm.fork.source=/absolute/path/to/llama.cpp \
  -Dchromellm.fork.commit=889f2ec96deacbc2d8a9a67dbe181eaa43a2fb3b verify
```

`${session.offline}` reaches the model resolver. A missing cache entry fails
before any download. A valid cache is reused even after `mvn clean`, because its
default location is outside `target`. GitHub Actions caches the exact model
digest and still revalidates all restored bytes.

## Use the same model in a smart-build recipe

After the native build and real test, create a properties recipe inside
`standalone`, using the [existing example](examples/smart-build.example.properties).
Set `jniLib` to the built bridge and supply `modelUrl`, `modelSha256` and
`modelCacheDir` matching the table above. Omit the local `model` field when using
the URL fields. A prompt file must be inside `standalone`.

```sh
mvn -o -B -ntp -f standalone/pom.xml -Psmart-build \
  -Dchromellm.smart.recipe=target/my-smart-build.properties verify
```

The smart-build profile honors offline mode, validates the cached model before
provider initialization, and writes its candidate text and receipt under
`standalone/target/smart-build`. It preserves existing source files. The default
Java-only Maven build and the separate synthetic JNI profile remain available.

## Manual test: packaged native JAR with Smart Build

`SmartBuildModelIntegrationTestMain` (under `src/test/java`) is a manual test. No
Maven profile, workflow or script runs it. It copies a main JAR and a native
classifier JAR into a new temporary directory and runs `SmartBuildMain` twice in
child JVMs with `-Xcheck:jni`. The first run acquires the model; the second runs
with `-Dchromellm.offline=true` and an unreachable model URL, so it must reuse the
verified cache. The test checks the model digest, the candidate, recipe and
prompt hashes in each receipt, that the second candidate equals the first, and
that the cached model was not rewritten. It deletes its temporary directory
afterwards.

Its arguments are the main JAR, the native classifier JAR, an HTTPS model URL, the
model's SHA-256, and optionally a local copy of the model to seed the cache, in
which case nothing is downloaded. The test's recipe limits the model to 2,097,152
bytes, so the 105,454,144-byte SmolLM2 model above is refused. Use a small model
such as the `stories260K.gguf` pinned in
[`examples/smart-build-packaged-smoke.properties`](examples/smart-build-packaged-smoke.properties).

Build the main JAR, the CPU classifier JAR and the test classes with the `native`
profile (see [native Maven builds](README.md#build-and-consume-native-maven-artifacts)).
Then run this from the repository root on Linux x86-64:

```sh
VERSION="$(mvn -q -DforceStdout -f standalone/pom.xml help:evaluate -Dexpression=project.version)"
java -cp standalone/target/test-classes \
  io.synexia.chromellm.standalone.SmartBuildModelIntegrationTestMain \
  "standalone/target/chromellm-standalone-$VERSION.jar" \
  "standalone/target/chromellm-standalone-$VERSION-linux-x86_64-cpu.jar" \
  https://huggingface.co/ggml-org/tiny-llamas/resolve/def3e2dd70df35ecbf6403ea347de4c5977220c1/stories260K.gguf \
  047bf46455a544931cff6fef14d7910154c56afbc23ab1c5e56a72e69912c04b
```

On another platform, use its classifier, for example `windows-x86_64-cpu` or
`macos-aarch64-cpu`. A pass prints `real packaged JNI smart-build integration
passed` with `download=HTTPS_EXECUTED`, or `download=NOT_EXECUTED_PREVERIFIED_CACHE_SEED`
when a seed was given. Any failure throws and exits non-zero.

## What the real gate checks

The test confirms the exact model bytes and GGUF signature, nonempty native
inference, repeatable greedy output for the same prompt, correct prompt hashes,
a second request, repeated close, and rejection after close. A ten-minute Maven
execution timeout bounds the forked test JVM. GitHub also rejects CheckJNI warning
or fatal diagnostics. Dawn/WebGPU device execution remains a separate native
qualification path.
