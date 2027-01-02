# Dawn native exact-source CI qualification

The Linux Null-backend check is now proposed for [Dawn commit c2b118f](https://github.com/hsoliwal/dawn/commit/c2b118fdce7bef8a898c6164c4dfaeb42a5b2341), tree `76c70de723c85179898647a9b54848e1e6ed9b23`. The [workflow runs](https://github.com/hsoliwal/ChromeLLM/pull/131/checks) are the sole acceptance evidence for this new source identity; the older run at `393b6651b9123eaee093c7ab8e2ae013411e274b` proved only its pinned revision. This CI pin remains independent of ChromeLLM production dependencies.

## Execution location and locked contracts

The Dawn repository has no observed GitHub Actions runs on its current commit; merged Dawn PR #41 reports HTTP 422 on attempted Actions dispatch. This proposal uses the functioning ChromeLLM GitHub Actions runners as an independent build executor. It does not change Dawn source, either main branch, ChromeLLM's existing Dawn dependency pin, or release publication. The fork retains native WebGPU, Dawn/Tint, CMake, and C/C++/JNI interfaces; Chromium, Node, GN, Emscripten and browser-only texture queue extensions remain retired.

## Mandatory stage order

1. SOURCE/DIFF: Check out the exact commit and compare both HEAD and tree SHAs, then reject restored tracked browser/Chromium runtime paths and browser-only native texture APIs.
2. LINT: Parse the native build and generator Python files with Python's AST without modifying the source tree.
3. COMPILE: On Ubuntu 24.04 configure with pinned native dependencies, native Null backend, monolithic static CMake target, and browser/GPU/windowing targets disabled; compile webgpu_dawn, dawn_unittests and Tint's tint_cmd_test_test_cmd.
4. TEST: Run tools/native_build_test.py, dawn_unittests and tint_unittests without positive-test filtering; capture exit codes, GTest XML and observed skips.
5. RUNTIME: Install the exact newly built native library to a runner-owned prefix and compile and execute an independent C++ consumer using find_package(Dawn CONFIG REQUIRED), dawn::webgpu_dawn, wgpuCreateInstance and wgpuInstanceRelease.
6. PROOF: Save source identity, per-stage admission ledger, compiler/test logs and installed binary SHA-256 hashes as a workflow artifact even on failure. Any failed prerequisite is FAIL; downstream stages cannot become PASS.

A passed run qualifies only one Linux Null-backend configuration; it is not proof of Vulkan/physical GPU, Windows D3D12, Metal, Android JNI, compatibility with a future ChromeLLM pin, performance, rights, or a distributable release. The remaining upstream holds and independent hardware gates are still separate work.

The source-pinned workflow is .github/workflows/dawn-native-qualification.yml. No merge, default-branch edit, or existing native build interface change is authorized by this CI proposal. See Dawn PR #41 and docs/ADR-0001-BROWSER-INDEPENDENCE.md for the existing native/browser boundary.

## Executed CI observations and correction (2026-12-11)

- Exact source commit and tree verification: PASS (job 149899157092).
- Retired browser-path and browser-only queue API refusal: PASS.
- Python AST check: PASS.
- CMake configuration: FAIL during generate. `dawncpp_module` CXX_MODULES scanning was unsupported by the selected Ubuntu 24.04 GCC runner; two native test targets also required `dawn::dawn_glfw` while `DAWN_USE_GLFW=OFF`.
- Compilation: SKIPPED. Native tests: SKIPPED. Consumer runtime: SKIPPED. No successful build proof exists for this revision.
- Workflow-only correction candidate: explicitly opt out of the optional compiler-dependent Dawn C++ module build via `DAWN_SUPPORTS_CXX_MODULES=OFF`, and enable the existing GLFW test infrastructure (`DAWN_USE_GLFW=ON`) without enabling Dawn X11/Wayland integration. The native library, APIs and source pin remain unchanged.
- The follow-up run must independently verify both changes; no inferred build/test PASS is allowed.

## Runner prerequisite follow-up (2026-12-12)

The next exact-source run 48819035342 configured successfully and reached native compilation, then failed in the GLFW test-support target because its header includes `GL/gl.h`. The workflow now provisions the Ubuntu `libgl-dev` prerequisite when absent and verifies package status, C++ header compilation and the header digest before configuration. The Null-only backend configuration, pinned source, native targets and unfiltered tests are unchanged. GLFW test headers do not enable the Dawn OpenGL backends or restore any browser integration. Full hosted compilation, tests, install and consumer execution are still required. Source-pinned scoped verification is recorded in Synexia #21005.

## Release standard-library contract follow-up (2026-12-12)

Run 48917591745 passed source verification, GLFW prerequisite, configuration, native compilation, and 29 Python boundary tests. The unfiltered Dawn unit run executed 2,254 tests: 2,233 passed, 19 skipped, two failed (`ITypArrayDeathTest.OutOfBounds` and `ITypVectorDeathTest.OutOfBounds`), with one additional disabled test. Both tests require the underlying standard-library bounds assertions even in Release. The new GNU/Linux Null qualification configuration explicitly sets `-D_GLIBCXX_ASSERTIONS` for C++ compilation. An independent CMake Release fixture reproduced the four mutable/const array/vector unchecked accesses and verified they abort with assertions under the hardened flag; all valid probes pass. No test filtering, disabling, Dawn source mutation, backend changes or product release flag changes. Re-run the complete existing native compile, Dawn/Tint unit suites, installation and independent consumer before admission. Private exact-source witness: Synexia #21005.

## Generated upstream header prerequisite (2026-12-12)

[GitHub Actions run 48920657849](https://github.com/hsoliwal/ChromeLLM/actions/runs/48920657849), job `linux-null-native` 150458753579, independently checked Dawn source and compiled the pinned native/Tint targets. The recorded Dawn unit suite passed 2,235 tests, skipped 19, with one separately disabled test; the Tint unit suite passed 55,251 tests. The source-bound boundary stage also ran before those tests. **The subsequent CMake install failed**, before the independent C++ consumer, because `gen/include/webgpu_upstream/webgpu/webgpu_cpp.h` was absent. That failure is not an application/driver runtime failure and does not justify changing Dawn's public API or native backend.

Exact source ownership is `hsoliwal/dawn@d5e80c0f:src/dawn/CMakeLists.txt`, which declares `webgpu_headers_gen` and `webgpu_upstream_cpp_headers_gen`. The former depends on all outputs of `DawnJSONGenerator(TARGET "webgpu_headers")`, including the three upstream C++ headers, while the latter depends on the enum-bitmask copy target and on `webgpu_headers_gen`. The existing CI compile list builds only `webgpu_dawn`, `dawn_unittests`, and Tint's `tint_cmd_test_test_cmd` targets. **Candidate correction:** add explicit `webgpu_upstream_cpp_headers_gen` to the build target list before unit tests and installation. This selects the existing source-declared generator dependency; it changes neither the pinned Dawn tree nor its API, native backend, dependency pins, or browser-retirement boundary. Re-run the entire workflow at the resulting CI commit. Report any new install/consumer error as a new failed gate rather than declaring success from this reasoning.

## Installed package and test reports

[Run 48926261514](https://github.com/hsoliwal/ChromeLLM/actions/runs/48926261514) built the upstream C++ headers and installed the static library. Its independent CMake project could not generate a build because the exported target requires `Threads::Threads`. The consumer now resolves the platform thread package before importing Dawn. It still links only the installed Dawn target and must create and release a WebGPU instance.

The same run reported passing Tint tests but emitted invalid UTF-8 in a parameter name. The test-only revision above includes [Dawn #42](https://github.com/hsoliwal/dawn/pull/42). The workflow checks the original XML from both unfiltered suites, including case counts and failures. It retains the original reports even when a stage fails. A successful Null-backend run establishes CPU-side integration only.

## Current Dawn HEAD requalification request (2026-12-25)

The GitHub compare of `393b6651b9123eaee093c7ab8e2ae013411e274b...c2b118fdce7bef8a898c6164c4dfaeb42a5b2341` has exactly **eight additional commits** and reports changed paths only `AGENTS.md` and `.m3/EVIDENCE-PROTOCOL-20261223.md`; no C++/Tint/source-tree equivalence is inferred from this path comparison. The test-only workflow pin names `c2b118fdce7bef8a898c6164c4dfaeb42a5b2341` and tree `76c70de723c85179898647a9b54848e1e6ed9b23`, and retains the existing retired-browser refusal, Python AST lint, GLFW prerequisite, native Null build, unfiltered Dawn/Tint test suites, install, independent C++ consumer and original-GTest XML checks. The source-identity gate must verify both hashes before compiling.

**Admission state: HOLD until the new workflow commit has finished executing on GitHub.** The previously green [run 48930219119](https://github.com/hsoliwal/ChromeLLM/actions/runs/48930219119) remains historical proof only for Dawn `393b6651b9123eaee093c7ab8e2ae013411e274b`. No claim is made for Windows D3D12, macOS Metal, Android JNI, Vulkan, physical GPU, production Maven pin, or full Dawn recursive source census. Evidence and follow-on work are under [Synexia M3 packet PR #21302](https://github.com/hsoliwal/com.synexia/pull/21302).

## R7: export installed static archive bytes for independent custody (2026-12-25)

[Run 51716522710](https://github.com/hsoliwal/ChromeLLM/actions/runs/51716522710) completed **success** for Dawn `c2b118fdce7bef8a898c6164c4dfaeb42a5b2341` (tree `76c70de723c85179898647a9b54848e1e6ed9b23`) on Ubuntu 24.04, Linux Null backend. Its original GTest XML has **57,487 passes, 19 runtime skips, seven disabled, zero failures/errors**, plus 29 passing Python native-boundary tests and a successful independent C++ consumer. The original raw proof, exclusions and CPU verifier are individually deposited in [Synexia R6](https://github.com/hsoliwal/com.synexia/pull/21302). This executed job did **not** export `dawn-install/lib/libwebgpu_dawn.a` binary bytes; it recorded only the runner-computed SHA-256 `8ef8b20c0036191bfbdceec75d633d42791d8835c8e7ee37fe184f5482e35542`.

**R7 workflow-only candidate:** add exactly one `BINARY_EXPORT` step after the existing successful XML validation and before the existing `actions/upload-artifact@v7` step. The new stage copies the installed nonempty, nonsymlinked `libwebgpu_dawn.a` into the already-uploaded `$PROOF_DIR/installed-binary/`, verifies that the original runner checksum and copied bytes agree, writes deterministic relative-path `binary-custody.tsv` and `installed-binary-copy-sha256.txt`, and appends one `BINARY_EXPORT PASS` event only when seven prior gates are PASS. The product source, external APIs, CMake/Java/JNI arguments, Dawn commit/tree, public behavior and Maven production dependency pin do not change. The stage body has 10 passing **synthetic** CPU tests deposited individually in the [R7 Synexia proof](https://github.com/hsoliwal/com.synexia/pull/21302).

**Admission remains HOLD until this revised workflow has executed:** a newly completed GitHub job must successfully compile and run the same source, export the binary artifact bytes, and permit independent downloaded SHA-256/byte-count verification against the captured receipt; zero synthetic failures are insufficient. A size/quota/upload rejection or missing artifact is a failed custody gate, not a Dawn source regression. Cross-platform GPU, Maven pin migration, JNI compatibility, licenses, and universal Dawn release remain HOLD/NOT_RUN. No automated retry of the separate Adoptium HTTP 403 security-provider incident.
