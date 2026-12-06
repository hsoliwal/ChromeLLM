<!-- SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project -->
<!-- SPDX-License-Identifier: Apache-2.0 -->
# ChromeLLM: experimental Chrome on-device model path (opt-in)

**Status: EXPERIMENTAL.** This folder is outside the default build. `standalone/pom.xml`, the root
`pom.xml` and the workflows do not reference it, so the default reactor, the default
`mvn -f standalone/pom.xml verify` and every CI job never build it. The default runtime stays
browser-free, and its `--backend` values stay `cli`, `jni` and `gemini`.

When this module's JAR is on the module path beside `chromellm-standalone`, it adds two backends:

| Selection | Execution | Platform |
| --- | --- | --- |
| `--backend chrome-ml` | Chrome's own on-device model (`OptGuideOnDeviceModel/<version>/weights.bin`), executed by Chrome's own ML library (`optimization_guide_internal.dll`), which drives Dawn. Both are used in place. | Windows |
| `--backend bridge` | One loopback OpenAI-compatible `chat/completions` call, for example to a local bridge in front of a Chrome that serves its model. Restored unchanged. | any |

## Chrome's terms and the operator's responsibility

Chrome's ML library and Chrome's on-device model are Google components that Chrome installs on the
operator's machine. Using them through this path is subject to Chrome's terms of service and any
additional terms that apply to Chrome's on-device AI features, and it is the operator's own
responsibility. The owner decided on 2026-12-06 to provide this path as an opt-in experiment.

ChromeLLM never copies, bundles, uploads, redistributes or commits `weights.bin`,
`optimization_guide_internal.dll` or any other Google binary. The backend uses them where they
are on the operator's own machine, after checking them against SHA-256 values the operator
supplies. The runner is built from source on that machine, and the Dawn library comes from the
operator's own build of open-source Dawn.

## Restored from history

| Restored here | Removed by | Source commit | How it reached Chrome's model |
| --- | --- | --- | --- |
| `native/ChromeMLBareRunner.cpp`, `native/generated_dawn_proc_names*.inc`, `native/tag_148_headers/dawn/*.h`, `native/build_runner.ps1` | PR #19 (merge `ce831edf76`, 2026-11-02) | `17a27eaeee` (`runtime/` and `scripts/`) | It loads Chrome's ML library **directly** (`LoadLibraryW`, `GetChromeMLAPI`). It passes a Dawn proc table taken from a separate `webgpu_dawn.dll` and opens `weights.bin` as a file handle. It needs no other file beside `weights.bin`. It found its inputs at hard-coded repository paths (`runtime\optimization_guide_internal.dll`, `runtime\webgpu_dawn.dll`, `model\OptGuideOnDeviceModel\2025.8.8.1141\weights.bin`), filled by committing the DLLs and copying the model; `--dll`, `--dawn-dll` and `--weights` overrode those paths. |
| `ChatBridgeBackend`, its 106-check contract test, `--backend bridge`, `--bridge-url`, `--bridge-token-file` | PR #85 (`8a94b5a7e7`, 2026-11-17) | `63874aa944` | Through a **loopback bridge** in front of a Chrome that serves the model; the bridge server itself was never part of ChromeLLM. |
| Not restored: `ChromeAiBackend`, `ChromeAiScript`, `ChromeDevTools`, `ChromeProcess` and their four tests | PR #84 (`e47facbfb1`, 2026-11-17) | `7bfaf4c2fa` | It launched its own Chrome with a dedicated, empty profile and called the Prompt API over the DevTools protocol. It refused personal profiles, so it could never use the installed model in place. Chrome must then provision the model again in that profile, and `e996f1ccf5` records that failing on this machine. |

The Dawn headers and proc-name lists are byte-identical to their historical blobs. The bridge and its
test differ only in package, imports, JSON codec name and the test's entry point. The runner changes
are additive: explicit paths only, `--prompt-file`, `--result-file` and `--cache-file`, and refusal of
`--tmp-weights` and `--rw-weights`. The build script changes only its paths.

## Isolation

- **Opt-in build.** `standalone-chrome-experimental/pom.xml` builds nothing without
  `-Pchrome-experimental`; the enforcer rule `requireActiveProfile` fails the build otherwise. With
  the profile, its reactor builds the unchanged default module, then `provider/`.
- **Separate artifact.** `chromellm-standalone-chrome-experimental` is the Java module
  `io.synexia.chromellm.chrome.experimental`. It `requires io.synexia.chromellm.standalone` and
  `provides io.synexia.chromellm.standalone.ModelBackendProvider`. The default module only declares
  `uses` for that browser-neutral service and registers no provider.
- **Selection.** A provider cannot take a built-in backend name. Its options reach only its own
  backend; a built-in backend refuses them. Without this JAR, `chrome-ml` and `bridge` stay unknown
  backends and their options stay unknown options.
- **Default guards.** The CI guards still scan the default paths and still reject these providers
  there. `standalone/src/test/scripts/browser_free_guard_test.py` proves that the guard rejects this
  module's provider code if it enters a default path. `DefaultRuntimeBrowserFreeContractTestMain`
  proves that the default artifact has no provider.

## The model folder and its verification

Chrome keeps its model in
`%LOCALAPPDATA%\Google\Chrome\User Data\OptGuideOnDeviceModel\<version>\`. For component version
`2025.8.8.1141` the folder holds `weights.bin`, `manifest.json`, `on_device_model_execution_config.pb`,
`_metadata\verified_contents.json`, and the empty `adapter_cache.bin` and `encoder_cache.bin`. The
runner reads only `weights.bin`, read-only and in place. The other files only pin the folder's
identity.

- `--chrome-model-dir <folder>` names Chrome's folder or the operator's own copy of it, for example
  one restored from private storage on another machine. Without it, the newest version folder that
  holds `weights.bin` under the path above is used. A Beta, Dev or Canary profile needs the
  explicit option.
- `--chrome-model-manifest <file>` names the operator's manifest. One line per file:

  ```text
  <sha256>  <bytes>  <relative path>
  ```

  Blank lines and lines starting with `#` are ignored. Paths use `/` (or `\`), stay inside the folder,
  and must include `weights.bin`. A UTF-8 byte-order mark is accepted. Files that the manifest does
  not list are never read. Keep the manifest outside this repository.
- `--chrome-weights-sha256 <hex>` pins `weights.bin` alone. At least one of the two is required.

Before the first model load every listed file is checked for its size and SHA-256. Before each
later load, a file is hashed again whenever its size, times or file identity changed; restart the
process to force a full check. A mismatch stops the request before the runner starts.

To record a manifest on Windows, outside the repository:

```powershell
$m = "$env:LOCALAPPDATA\Google\Chrome\User Data\OptGuideOnDeviceModel\2025.8.8.1141"
New-Item -ItemType Directory -Force "$env:USERPROFILE\chromellm" | Out-Null
Get-ChildItem -Recurse -File $m | ForEach-Object {
  $rel = $_.FullName.Substring($m.Length + 1).Replace('\', '/')
  '{0}  {1}  {2}' -f (Get-FileHash -Algorithm SHA256 $_.FullName).Hash.ToLowerInvariant(), $_.Length, $rel
} | Set-Content -Encoding utf8 "$env:USERPROFILE\chromellm\chrome-OptGuideOnDeviceModel-2025.8.8.1141.SHA256SUMS"
```

## Chrome's ML library and Dawn

- `optimization_guide_internal.dll` is loaded only from a local Chrome installation, at
  `...\Application\<version>\` beside `...\Application\chrome.exe`. A copy elsewhere is refused,
  even through a link. Without `--chrome-ml-library`, the newest version among the Stable, Beta,
  Dev and Canary installations under `%ProgramFiles%`, `%ProgramFiles(x86)%` and `%LOCALAPPDATA%` is
  used. Pin it with `--chrome-ml-library-sha256`; a Chrome update then stops the backend until the
  pin is renewed.
- The runner calls `SetDllDirectoryW` on that Chrome version folder, so the library's own
  dependencies also load from the Chrome installation.
- Chrome links Dawn into `chrome.dll` and ships no separate Dawn library. The GPU path
  (`--chrome-ml-compute gpu`, the default) therefore needs `--dawn-library`: a `webgpu_dawn.dll`
  built by the operator from open-source Dawn (BSD-3-Clause). Its exports must match the restored
  proc table (`generated_dawn_proc_names_actual.inc`, generated from a 2026-05-24 Dawn `webgpu.h`).
  `--chrome-ml-compute cpu` without `--dawn-library` passes the runner's stub table (`--dummy-dawn`).
- `--chrome-ml-runner <exe>` names the runner built from `native/`; `--chrome-ml-runner-sha256` and
  `--dawn-library-sha256` pin those files too.

Each request starts the runner as a separate process with a private temporary folder for the
prompt and the reply, deleted afterwards. A deadline or `close()` stops it. The runner's exit status
is mapped to a message; a crash inside Chrome's library usually means an ABI mismatch.

## Build and run on Windows

Neither step below downloads or copies a Google binary.

1. Build the runner with [Zig](https://ziglang.org/), as in the historical build:

   ```powershell
   powershell -ExecutionPolicy Bypass -File standalone-chrome-experimental\native\build_runner.ps1
   ```

   The script writes `standalone-chrome-experimental\native\build\ChromeMLBareRunner.exe`, which Git
   ignores, and prints its SHA-256.
2. Build and test the Java side with JDK 21 and Maven:

   ```powershell
   mvn -f standalone-chrome-experimental/pom.xml -Pchrome-experimental verify
   ```

3. Run one prompt:

   ```powershell
   java --module-path "standalone\target\chromellm-standalone-0.1.0-SNAPSHOT.jar;standalone-chrome-experimental\provider\target\chromellm-standalone-chrome-experimental-0.1.0-SNAPSHOT.jar" `
     --module io.synexia.chromellm.standalone/io.synexia.chromellm.standalone.StandaloneMain `
     --backend chrome-ml `
     --chrome-model-manifest "$env:USERPROFILE\chromellm\chrome-OptGuideOnDeviceModel-2025.8.8.1141.SHA256SUMS" `
     --chrome-ml-runner standalone-chrome-experimental\native\build\ChromeMLBareRunner.exe `
     --dawn-library C:\path\to\your\webgpu_dawn.dll `
     --prompt-file prompt.txt --max-tokens 128 --timeout-seconds 300
   ```

   For the CPU attempt, replace `--dawn-library ...` with `--chrome-ml-compute cpu`. The stdio, MCP
   and agent modes of `StandaloneMain` accept the same backend options.

To see the runner's own trace without Java, run it directly:

```powershell
standalone-chrome-experimental\native\build\ChromeMLBareRunner.exe `
  --dll "C:\Program Files\Google\Chrome\Application\158.0.8127.108\optimization_guide_internal.dll" `
  --weights "$env:LOCALAPPDATA\Google\Chrome\User Data\OptGuideOnDeviceModel\2025.8.8.1141\weights.bin" `
  --dawn-dll C:\path\to\your\webgpu_dawn.dll --gpu --chat-input --no-cache --fast `
  --prompt "Say exactly OK." --max-output 16 --trace-runtime
```

## Known limits and open gates

- **ABI.** The runner hand-codes Chrome's ChromeML structures and API slot numbers. The removed
  `关键数据.md` records text, image and audio inference with an 18,569,880-byte
  `optimization_guide_internal.dll` from an earlier Chrome. Chrome 158.0.8127.108 on the owner's
  machine has a 26,025,624-byte build, and its compatibility with the runner is unverified. Start
  with `--trace-runtime`.
- **Not run.** The runner has not been compiled since its restoration (the build host had no
  Windows C++ toolchain). No inference has run against the real Chrome library and model. The CPU
  path with the stub Dawn table is untested.
- **Not in CI.** No workflow builds or tests this folder.

## The bridge

`--backend bridge --bridge-url http://127.0.0.1:11435/v1/ --bridge-token-file <file> --model chrome-gemini-nano`
behaves as before its removal. It accepts only a loopback `http` URL ending with `/` and sends one
non-streaming message. The reply is `choices[0].message.content`, and the response is read up to
4 MiB. Errors never carry the token, the response body or the transport cause.
