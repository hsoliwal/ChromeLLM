# Removed installed-Chrome provider

Copyright 2026 Hitesh Soliwal and Contributors to the Synexia Project.

The installed-Chrome AI provider (`ChromeAiBackend`, `ChromeDevTools`, `ChromeProcess`, `ChromeAiScript`
and their contract tests) was removed on 2026-11-17. Its Apache-2.0 notices are preserved in Git history:
the adapted Synexia CDP transport, and the browser-side session lifecycle adapted from Google's
[web-ai-demos](https://github.com/GoogleChromeLabs/web-ai-demos/tree/2edcaedca4a13913598b6365d3c41b0f96e8d09d/easy-language-model)
(Copyright 2026 Google LLC, Apache License 2.0). No code from those sources remains in this module.
The repository's historical Chrome2api attribution and MIT license remain in LICENSE, NOTICE and THIRD_PARTY.md.

## Historical experimental module (withdrawn 2026-12-11)

The following notice is retained verbatim from the removed module at commit `085e0c5d36cfd49a9aaff178331c9ab3d68d8538`. It describes historical source, not a supported execution path.

# Notices for the experimental Chrome on-device model path

This folder is not part of the default ChromeLLM build or runtime.

## Restored source

- `native/ChromeMLBareRunner.cpp` and `native/build_runner.ps1` are the Chrome2api project's own
  code, restored from `hsoliwal/ChromeLLM` commit `17a27eaeee` and covered by the repository's MIT
  `LICENSE` (Copyright (c) 2026 Chrome2api contributors). ChromeLLM's changes to them are marked in
  the files: explicit paths only, prompt and result files, and refusal of copied or writable weights.
- `native/tag_148_headers/dawn/webgpu_generated.h` keeps its BSD 3-Clause license header
  (Copyright (c) 2019, "WebGPU native" developers). `native/tag_148_headers/dawn/dawn_proc_table_generated.h`
  and the two `native/generated_dawn_proc_names*.inc` lists are generated from Dawn/WebGPU headers,
  which are BSD 3-Clause licensed. They are byte-identical to the historical blobs.
- `ChatBridgeBackend.java`, `ChatBridgeProvider.java` and `ChatBridgeBackendContractTestMain.java`
  restore MIT-licensed ChromeLLM code from commit `63874aa944`. `BridgeJson.java` is a copy of the
  MIT-licensed `GeminiJson.java` in the default module.
- Other files here are first-party Synexia code under Apache-2.0
  (`Copyright © 2026 Hitesh Soliwal and Contributors to the Synexia Project`).

## Not included and not licensed

This folder does not include, and ChromeLLM does not license or redistribute:

- Chrome's on-device model, including `weights.bin` and the files beside it;
- `optimization_guide_internal.dll` or any other Chrome binary;
- any Dawn binary such as `webgpu_dawn.dll`.

The backend uses Chrome's files only in place on the operator's machine. That use is subject to
Chrome's terms and is the operator's own responsibility.
