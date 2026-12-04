# ChromeLLM (hsoliwal/ChromeLLM): unreleased changes

> **Unreleased draft. This is not a release.** No code release has been
> published from this repository. The owner has not chosen what is released,
> the version numbers, the channel or a date (see "Open before release").
>
> - Checked against `main` at `6a1d301290f4` (merge of #119, 2026-11-30) on
>   2026-12-04; no pull request was merged after #119. The previous check was
>   at `eafcbaf3c4d3` (merge of #117, 2026-11-30).
> - Itemises the pull requests merged into `main` from #104 to #120
>   (2026-11-25 to 2026-11-30). Earlier history is summarised. #105 was closed
>   without merging, and #107 was merged into a feature branch that #108 then
>   merged into `main`. #118 changed only these notes.
> - The POMs still say `0.1.0-SNAPSHOT` (`chromellm-standalone`) and
>   `1.0.0-SNAPSHOT` (`chromellm-diffusion`). The only GitHub release is a model
>   prerelease, `model-smollm2-135m-q4km-8030f045` (2026-10-31).
> - Measured numbers are copied from the pull request that made the change.
>   Unless a line says otherwise, they come from the author's local runs, not
>   from CI benchmarks.

## Open before release

These owner decisions are open. These notes do not decide them.

- **Scope and versions.** What is released (the standalone runtime, the media
  library or both), the version numbers and the tag scheme. The version is
  still hard-coded in `pom.xml:50` (the `chromellm-advice` profile's default
  JAR path), in the MCP `serverInfo` version (`McpStdioServer.java:131`, the
  literal `"0.1.0"`) and in the docs. Since #115, CI reads the standalone JAR
  name from the project version.
- **Channel.** The manual `publish-runtime` job of the `Standalone inference`
  workflow (a GitHub prerelease with CPU runtimes for three platforms), Maven
  Central, or both. `publish-runtime` has never run, and neither POM has the
  metadata or plugins that Maven Central needs.
- **Native source for released runtimes.** The `native` profile's default
  clones the private `hsoliwal/synexia-llmcpp` fork; CI and the
  `publish-runtime` job default to the public `ggml-org/llama.cpp` at
  `889f2ec9` (`THIRD_PARTY.md`, `README.md`).
- **Licensing.** The facts are under "Licensing facts".
- **Merge-rule status.** `.github/MERGE_RULE.md:55` says that a missing audit
  or unresolved loss is HOLD, not a merge approval. The rows of
  `.github/HISTORY_AUDIT.tsv` are `POLICY_INVENTORY_ONLY` or `PARTIAL`, and the
  bodies of #106, #108, #109 and #111 to #114 say Draft, DRAFT/HOLD or "stays
  draft", yet all are merged. Earlier, #17, #20, #55, #61, #71, #82 and #103
  were merged into `main` with HOLD or DRAFT in their titles, and #15, #17,
  #19, #20, #35, #36 and #37 while still marked as drafts on GitHub. Open:
  whether that is acceptable for a release.
- **Policy and evidence files.** Whether a source release carries
  `.m3/receipts/`, `docs/history-recovery/`, `.github/HISTORY_AUDIT.tsv`,
  `AGENTS.md` and `M3-SYNEXIA-RIGHTS.md`.
- **Name and fork relationship.** The repository name and its GitHub
  description still refer to Chrome and Gemini Nano, and the repository is a
  GitHub fork of `xszwow/Chrome2api`, although the product has no browser code.
- **GPU qualification.** Whether physical GPU or WebGPU qualification is needed
  before a release (see "Known limitations").

## What ChromeLLM is

ChromeLLM began as a fork of `xszwow/Chrome2api`, an OpenAI-compatible local
API wrapper for the Gemini Nano model inside Chrome. **It no longer contains
browser code.** The installed-Chrome provider, the WebMCP adapter and the chat
bridge were removed on 2026-11-17 (#84, #85, #88, #89), and #87 added a guard
against their return. The only files
still byte-identical to upstream are the licence, the notice and three test
media files; #116 changed `.gitignore`, which was the fourth.

The repository now holds two Java 21 projects that are built separately.

### Standalone text inference (`standalone/`)

Maven coordinates: `io.synexia.chromellm:chromellm-standalone`. It is a Java
module that needs only `java.base` and `java.net.http`, with no third-party
Java dependency. You choose the provider explicitly:

| Selection | Runs on | You supply |
| --- | --- | --- |
| `--backend cli` (default) | a local llama.cpp process | a llama.cpp executable and a licensed GGUF model |
| `--backend jni` | llama.cpp inside the JVM | the JNI library and a licensed GGUF model |
| `--backend jni --compute-backend webgpu` | llama.cpp with its Dawn/WebGPU provider | a WebGPU-enabled native build and `--gpu-layers` above 0 |
| `--backend gemini` | Google's hosted Gemini API, default model `gemini-4-hydrogen` | `GEMINI_API_KEY` in the environment |

Local inference never switches to the remote API. If you ask for WebGPU and no
WebGPU device is available, you get an error.

Also in the module:

- An opt-in MCP stdio server (protocol `2025-06-18`) with the tools
  `backend_status`, `infer_text` and `plan_steps`, plus agent tools when an
  agent is configured.
- Bounded coding-agent sessions, over read-only tools on a local workspace or
  over an operator-configured repository service.
- Lazy download of one SHA-256-pinned GGUF model into a cache directory you
  choose.
- Maven profiles that build the native JNI library, attach a native JAR per
  platform, download a pinned model and run real inference (`native`,
  `real-model`, `smart-build` and others).
- A reusable GitHub Action (`.github/actions/build-ai`). It asks the CLI for
  build advice and never changes the build result.

### Media library (root `pom.xml`)

Maven coordinates: `io.synexia:chromellm-diffusion`. It contains Java 21 code
for:

- a reference diffusion engine;
- CPU and OpenCL image processing;
- OpenCV vision;
- an FFmpeg-based video pipeline with transforms, 3D LUTs, keyframes,
  stabilisation and presets.

The JNI and JNA native bridges are built by the root `CMakeLists.txt`. The
diffusion CLI no longer calls Chrome. The root `pom.xml` also has an opt-in
`chromellm-advice` profile that asks the standalone CLI for build advice.

## How it ships today

- **Build from source.** Run `mvn -f standalone/pom.xml verify` with JDK 21 and
  Maven. This runs the contract tests and needs no API key or model.
- **No published binaries yet.** The `Standalone inference` workflow has a
  manual `publish-runtime` job. It creates a prerelease named `native-<commit>`
  that holds CPU JNI runtimes for linux-x86_64, windows-x86_64 and
  macos-aarch64, plus the Java JAR. The job has never been run, so no such
  release exists.
- **Not on Maven Central.** #113 says so explicitly.

## What changed recently (#119 and #120, 2026-11-30)

#120 was merged first (`bc4eef60c1f0`), then #119 (`6a1d301290f4`), which
merged #120 into its branch before it was merged.

### Fixes

- **No leaked FFmpeg decoder when `JniFfmpegFrameSource` fails to construct
  (#120).** If reading the width, height, frame rate or version fails after
  the native decoder was opened, the constructor now closes the decoder and
  rethrows the original exception; a failure during that cleanup is attached
  as a suppressed exception. Before, the opened handle was never closed. The
  order of the metadata calls is unchanged.

### Performance

- No change in this range claims a speed or memory improvement.

### CI and build

- **Windows native tests run in CI (#119).** The `native (windows-latest)`
  leg of `java-native-diffusion.yml` used to build the DLLs without testing
  them. It now runs the same native integration test command as the Linux leg,
  with `build\Release` on `java.library.path` and on `PATH`.
  `OpenCvVisionProcessorIntegrationTest` and
  `JniFfmpegFrameSourceIntegrationTest` are left out, with a notice, when CMake
  did not build their DLLs, which is the case on the current Windows runner.
- **Actions moved to their Node 24 majors (#119)** in all three workflows:
  `checkout` v7, `setup-java` v6 (with `cache-jdk: false` where `cache: maven`
  is set, so the caches stay as before), `setup-python` v7, `cache` v6,
  `upload-artifact` v7 and `download-artifact` v8. Token permissions are
  unchanged.
- **CMake test fixture (#120).** Under `BUILD_TESTING`, CMake builds a small
  native fixture for `JniFfmpegConstructorTest`. It is not linked into or
  installed with the production libraries.

### Tests

- **`JniFfmpegConstructorTest` (#120)** starts a fresh JVM with
  `-Xcheck:jni` and drives the constructor's failure paths through the native
  fixture. #120 reports 504 checks in 128 cases passing on Ubuntu and Windows
  on its last head (run 46372254282).
- On `main` after #119, the Windows native leg ran 74 tests with 0 failures
  and 0 skipped, including `JniFfmpegConstructorTest` (run 46418110395). See
  "Test status".

### Known issues and holds

- **macOS jobs did not complete on `main`.** In the `Standalone inference`
  push run for the merge of #119 (run 46418110195), `java (macos-latest)` and
  `Downloaded Maven CPU runtime (macos-aarch64)` were cancelled in each of four
  attempts (2026-11-30 to 2026-12-03), so the run concluded as failed. Every
  other job passed and `publish-runtime` was skipped.
- **Windows media CI still skips OpenCV and FFmpeg.** The Windows runner has
  neither development library, so their JNI bridges are not built or tested
  there (#119).
- #120's description says that physical GPU execution remains a separate
  qualification (see "Known limitations").

## Changes from #111 to #117 (2026-11-29 to 2026-11-30)

### Media library

- **CPU box blur is faster, with identical output (#111).**
  - `BOX_BLUR` now keeps rolling sums for each colour channel instead of
    re-summing every neighbourhood. It allocates one scratch array per call
    instead of one small array per pixel.
  - The output is unchanged: the same clamped borders, the same radius rule
    (`max(1, min(8, round(p0)))`), all four channels and the same integer
    rounding.
  - Local medians on 640 x 360 frames, as reported in #111 (same Java 21 host,
    8 warm-ups, 9 measured frames):

    | Radius | Before | After |
    | ---: | ---: | ---: |
    | 1 | 7.200 ms | 2.422 ms |
    | 4 | 46.435 ms | 1.774 ms |
    | 8 | 156.181 ms | 1.741 ms |

  - Median bytes allocated per call, including the API's defensive copies:
    10,137,672 B before and 2,775,128 B after (#111, measured with
    `ThreadMXBean`).
  - Trade-off: the scratch memory now grows with image width. Peak memory at
    the largest frame size was not measured.
- **Safer GPU JNI boundary (#112).** These changes are in
  `native/gpu_jni.cpp`:
  - RGBA sizes are now checked before `width * height * 4` is computed. An
    oversized generate request now throws
    `IllegalStateException("RGBA dimensions exceed Java array capacity")`
    instead of overflowing.
  - A failed native allocation now throws
    `OutOfMemoryError("native GPU allocation failed")`. Before,
    `std::bad_alloc` could escape the JNI call.
  - Processing stops after a failed JNI input copy or a failed output
    allocation.
  - The Java declarations, the 7 JNI exports and the 8 provider C exports are
    unchanged. #112 makes no speed or memory claim.
- **No leaked native handle when an OpenCL processor fails to construct
  (#114).**
  - `JniOpenClImageProcessor` and `JnaOpenClImageProcessor` now close the
    native handle they acquired if a metadata lookup fails during
    construction.
  - The original exception is rethrown. A failure during that cleanup is
    attached as a suppressed exception.
  - #114 reports one create and one destroy in each of its four missing-symbol
    cases. The old code created the handle and never destroyed it.

### Standalone runtime

- **A packaged native JAR now runs a real model in CI (#113).**
  - The existing three-platform CI job builds a native classifier JAR. It then
    runs two CPU inference turns through
    `LlamaCppJniBackend.fromPackagedRuntimeOnDevice`, once from a classpath
    consumer and once from a module-path consumer.
  - The model is SmolLM2-135M Q4_K_M (105,454,144 bytes, SHA-256
    `8030f04528538d47bda434f6f0bdf3952c40a58123e4d5e755332f23731a8684`).
  - No production code changes. Besides the tests, #113 edits the CI
    workflow, `standalone/README.md` and the test wiring in
    `standalone/pom.xml` (a model-cache property passed to the smoke test).
    #113 reports that all 83 rebuilt production class files match the
    previous bytes.

### Build, CI and documentation

- **CI names the standalone JAR from the project version (#115).** The
  `standalone-core.yml` and `dawn-maven.yml` steps that used the literal
  `chromellm-standalone-0.1.0-SNAPSHOT` now read the version with
  `maven-help-plugin` 3.5.2 and check that the JAR exists. The manual consumer
  POM `standalone/native/tests/consumer/pom.xml` now takes
  `-Dchromellm.version`. `java-native-diffusion.yml` gains an explicit
  `permissions: contents: read`; the repository default was already read-only.
  #115's description also proposes a change to the root `pom.xml`
  `chromellm-advice` profile, but its final commit ("build: leave the pinned
  chromellm-advice block unchanged") left `pom.xml` as it was.
- **The documentation says what the native build, CI and manual tests do
  (#116).**
  - `README.md`, `standalone/README.md` and `THIRD_PARTY.md` now say that the
    default `-Pnative` build clones the private `hsoliwal/synexia-llmcpp`
    fork and fails without access to it, and give the public route that CI
    uses: `ggml-org/llama.cpp` at `889f2ec96deacbc2d8a9a67dbe181eaa43a2fb3b`
    with `-Dchromellm.llama.source`, `-Dchromellm.llama.revision` and
    `-Dchromellm.native.fetch=false`.
  - The classifier table in `standalone/README.md` marks the three classifiers
    that CI builds and tests: `linux-x86_64-cpu`, `windows-x86_64-cpu` and
    `macos-aarch64-cpu`.
  - `standalone/MAVEN_MODEL_TEST.md` documents
    `SmartBuildModelIntegrationTestMain` as a manual test. It is not wired into
    the POM.
  - `.gitignore` drops entries for the removed Chrome runner and
    `node_modules/`.
- **The other native build examples use the public source too (#117).** In
  `README.md`, `standalone/README.md`, `standalone/MAVEN_MODEL_TEST.md`,
  `standalone/NATIVE_MAVEN_BUILD.md` and `standalone/FORK_NATIVE_SMART_BUILD.md`,
  each example now either uses the public `ggml-org/llama.cpp` with the same
  profiles and properties as the matching CI job, or says that it needs access
  to the private repository. The WebGPU sections link to `ggml-org/llama.cpp`
  at `dd099a6b`. The `-Pnative -Dchromellm.native.backend=webgpu` example notes
  that CI runs no public-source WebGPU build. No build default, POM, workflow
  or Java file changed.

## Earlier changes in this range (#104 to #110, 2026-11-25 to 2026-11-27)

- **Choose the device of a packaged JNI runtime (#109).**
  - A new public factory,
    `LlamaCppJniBackend.fromPackagedRuntimeOnDevice(Path, int, int, int, String, String)`,
    lets code outside the package choose the backend and device of a
    Maven-packaged JNI runtime.
  - The existing four-argument factory is unchanged.
  - Choosing a device names the offload target. It does not prove that every
    operation runs on the GPU.
- **Downloaded runtime bundles are tested (#110).**
  - CI downloads each platform's uploaded runtime bundle and runs it from a new
    Maven project on Linux x86_64, Windows x86_64 and macOS aarch64.
  - Each run covers a cold HTTPS model download, a warm offline run, and
    refusal of a missing or corrupt native library or model.
  - The runtime manifest now records `java.bytes`.
  - Windows fixes:
    - directory identity works when the file system gives no file key;
    - workspace owners are closed explicitly;
    - child processes are terminated within a time limit;
    - cleanup is retried a bounded number of times.
- **MCP and CLI prompt fixes (#108).** These bring to `main` the content of
  #105, which was closed without merging, and of #107, which was merged into a
  feature branch.
  - MCP inference receipts must match the exact UTF-8 bytes of the submitted
    prompt.
  - The CLI backend now copes with a llama.cpp prompt echo that is cut at 500
    bytes in the middle of a UTF-8 character.
  - The CLI backend removes the known terminal footer from replies.
  - The native smoke test writes exactly the prompt bytes that the runtime
    hashes. This fixes newline differences on Windows.
- **Agent boundaries (#106).**
  - The agent refuses a tool plan on its last allowed model call. A final
    answer on that call is still accepted.
  - The agent checks the provider identity before and after each inference.
  - Deadline and interrupt checks now run before inference, after inference and
    after a plan is compiled.
- **Native packaging on new CI runner images (#104).**
  - Windows system DLLs on the approved list are no longer searched for their
    own imports.
  - Library paths are made canonical before they are compared.
  - Together, these fixed packaging failures on Windows and macOS.

## Earlier history (summary)

- **2026-05-30.** Upstream Chrome2api: a Windows ChromeML runner, a Node.js
  OpenAI-compatible server and PowerShell scripts. Repository root commit
  `ac152dab`.
- **2026-09-22 to 2026-10-07 (#1 to #8).** The media library (#1 to #5: a
  diffusion engine with JNI and JNA bridges, a GPU image and video runtime,
  OpenCV and FFmpeg JNI, a VirtualDub-style pipeline and media presets), then
  M3 tooling (#6 to #8). On 2026-10-07 this history was consolidated into one
  commit above the upstream merge base, "First public release baseline"
  (`a69bc5ddb526`), whose commit message says it preserved the then-current
  tree byte for byte; its tree is that of the #8 merge plus
  `M3-SYNEXIA-RIGHTS.md`. The merge commits of #1 to #8 are therefore not in
  the history of `main`, but their content reached `main` through that
  commit.
- **2026-10-07 to 2026-10-16 (#9 to #14).** Documentation and tooling.
- **2026-10-30 to 2026-11-04 (#15 to #32).** A browser-independent Java 21
  inference core and the llama.cpp JNI backend (#15, #19, #20, #23). The
  SmolLM2 test model was published as a prerelease on 2026-10-31 (#25, #26).
  #24, #27 and #28 were merged into the branch of #20, but those merges are
  not in the history of `main`; #22 was closed without merging.
- **2026-11-14 to 2026-11-17 (#33 to #89).**
  - The Gemini (Hydrogen) provider, Dawn/WebGPU device selection and persistent
    stdio sessions (#35 to #39).
  - The lazy GGUF cache and the MCP stdio server (#42).
  - Bounded downloads and cancellation (#41, #47).
  - Agent planning and sessions (#49, #56, #57).
  - Maven native builds, model downloads and smart builds (#43 to #73).
  - The build-advice action and Maven profile (#72, #74, #80, #81).
  - An installed-Chrome provider and a WebMCP planner were added (#54, #66).
    They were removed, with all other browser code, on 2026-11-17 (#84, #85,
    #88, #89); #87 added a guard against their return.
- **2026-11-18 to 2026-11-23 (#90 to #103).**
  - Native builds are pinned to exact llama.cpp and Dawn source revisions.
  - CI checks that browser code does not return.
  - Windows and macOS native packaging was fixed.

## Behaviour changes to be aware of

- **GPU JNI errors (#112).** Oversized generate requests and native allocation
  failures now raise the exceptions listed above, where before they overflowed
  or let a native exception escape.
- **FFmpeg frame source (#120).** When `JniFfmpegFrameSource`'s constructor
  fails after opening the decoder, the decoder is now closed before the
  original exception is rethrown.
- **MCP receipts (#108).** A receipt that does not match the exact submitted
  prompt bytes is now an error.
- **Agent (#106).** A tool plan proposed on the last allowed model call is
  refused.
- **Manual consumer POM (#115).** `standalone/native/tests/consumer/pom.xml`
  needs `-Dchromellm.version=<version>`; without it Maven rejects the POM.
- **Browser removal (2026-11-17).**
  - The `chrome` and `bridge` backends and the WebMCP adapter no longer exist.
  - The diffusion CLI no longer accepts `--prompt` or `--chrome-base`. Optional
    conditioning takes exactly 16 finite values through `--condition-vector`.

## Known limitations

- **No physical GPU has been tested.**
  - #112 and #114 found no OpenCL GPU on the test host. Their GPU tests use
    controlled native libraries.
  - The Dawn/WebGPU check in CI runs on a software Vulkan driver.
- **Real-model tests check plumbing, not answer quality.** They use
  SmolLM2-135M on CPU. The synthetic JNI tests use a fake llama.cpp API and do
  not run a model.
- **The default native build needs a private repository.** `-Pnative` clones
  `hsoliwal/synexia-llmcpp`, which is private, so it fails without access.
  #116 and #117 document the public route that CI uses (see above).
- **Platforms built and tested in CI** (CPU only): linux-x86_64,
  windows-x86_64 and macos-aarch64. CI builds no WebGPU classifier and nothing
  for Linux ARM64 or macOS x86-64, which the classifier table also lists.
- **Media library CI coverage.**
  - Native tests run on Linux and, since #119, on Windows.
  - Windows CI skips the OpenCV and FFmpeg bridges, because the runner has
    neither development library, so their two integration tests are left out
    there (#119).
  - macOS is not part of that workflow.
- **Gemini provider.**
  - It handles text only: no Search, tool execution or multimodal input.
  - The prompt is sent to Google.
- **Size limits.**
  - Local prompts: at most 16 MiB of valid UTF-8.
  - CLI output: at most 4 MiB.
  - Gemini requests and responses: at most 4 MiB each.
- **The name still says Chrome.** The repository name and its GitHub
  description still refer to Chrome and Gemini Nano, although the product
  contains no browser code.

## Test status at the time of writing

- **On `main` at `6a1d301290f4` (merge of #119), checked 2026-12-04:**
  - `java-native-diffusion-gpu-vision` passed all three jobs (run
    46418110395). The Windows native leg ran 74 tests with 0 failures and 0
    skipped.
  - `Standalone inference` (run 46418110195, attempt 4) concluded as failed:
    `java (macos-latest)` and `Downloaded Maven CPU runtime (macos-aarch64)`
    were cancelled in all four attempts; the other 13 jobs passed and
    `publish-runtime` was skipped.
  - `java-native-diffusion-gpu-vision` also passed at the merges of #118
    (run 46365846990) and #120 (run 46375191651).
  - `Maven pinned Dawn WebGPU artifact` runs on pull requests only. On #119's
    last head (run 46383519376) its Ubuntu job passed and its macOS job was
    cancelled.
- **The queued runs below have since completed:** `java-native-diffusion-gpu-vision`
  at the merge of #117 (46358546641) and `Standalone inference` at the merges
  of #115, #116 and #117 (46346825985, 46346849467 and 46358546715) all
  passed. The rest of this section is as written on 2026-11-30.
- **`java-native-diffusion-gpu-vision`** passed on `main` at the merges of
  #115 (run 46346826170) and #116 (run 46346849440, `a0460985c846`). Its run
  for the merge of #117 (46358546641) was queued when this was written; it
  passed on the head of #117 (run 46354997701).
- **`Standalone inference`** was still queued for the merges of #115, #116 and
  #117 (runs 46346825985, 46346849467 and 46358546715), and for the head of
  #117, when this was written.
  - It passed on the pull-request heads of #115 (`9e81b884`, run 46345537776)
    and #116 (`585a2069`, run 46343193368). Neither head contains the other
    pull request, so no completed run covers the merged `main` tree.
  - Before that, every `main` push run since `a999bbf` passed (runs
    46040143797 and 46290185970, the latter at the merge of #113). The merge
    of #114 changed no file under the workflow's paths and did not trigger
    it; run 46292854945 at the head of #114 (`9e216487`), which has the same
    tree as that merge, passed with 15 jobs, and `publish-runtime` was
    skipped.
- **`Maven pinned Dawn WebGPU artifact`** runs on pull requests only. It passed
  on the heads of #115 and #116 (runs 46345537720 and 46343193381) and was
  queued for the head of #117.
- The default Java lane of `java-native-diffusion-gpu-vision` skips 10
  optional native integration tests (75 tests, 10 skips, as reported in #114).
  The Ubuntu native lane runs them.

## Licensing facts

These are facts from files in this repository. They are not a licensing
decision.

- `LICENSE` is the MIT text with `Copyright (c) 2026 Chrome2api contributors`.
  It and `NOTICE` are byte-identical to upstream `xszwow/Chrome2api`, and the
  only commit on `main` that touches either file is the root commit.
- `NOTICE` lists project files and third-party reference files that no longer
  exist in the tree (`NOTICE:7-17`).
- `LICENSES/Apache-2.0.txt` holds the Apache-2.0 text.
  `standalone/src/main/resources/META-INF/NOTICE.txt` says that the agent
  engine, bounded workspace tools and their tests are under Apache-2.0, and
  that agent additions to existing MIT-licensed files keep the MIT grant.
- The standalone JAR ships `META-INF/LICENSE-MIT.txt`,
  `LICENSE-APACHE-2.0.txt` and `NOTICE.txt`. The root project has no
  `src/main/resources`, so its JAR carries no licence file.
- `THIRD_PARTY.md` does not mention JNA 5.17.0 or Jackson 2.20.0, which the
  root project depends on (`pom.xml:6-10`).
- SPDX headers in the 286 files at `eafcbaf3c4d3`: 77 `MIT`, 1
  `MIT AND Apache-2.0`, 16 `Apache-2.0` and 192 with no header.
- `main` at `6a1d301290f4` has 289 files. The three added since are these
  notes (no header) and the two #120 test files,
  `native/tests/ffmpeg_constructor_fixture.cpp` and
  `JniFfmpegConstructorTest.java`, both with an SPDX `Apache-2.0` header.
