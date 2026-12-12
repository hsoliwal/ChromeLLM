# Browser retirement: branch-tip custody and repository metadata

Status: **MAIN_BROWSER_FREE / HISTORICAL_REFS_RETAINED / METADATA_BLOCKED**  
Observed: **2026-12-11 (UTC)**. This is a bounded GitHub ref and source-tree inventory; it is **not** an inception-to-tip git-DAG audit or a release certification.

## Delivered source contract

- Repository: `hsoliwal/ChromeLLM`; protected `main` head: `a560ed184d9a7651f803f56b9d41d49d08517d03`.
- [Merged browser removal #128](https://github.com/hsoliwal/ChromeLLM/pull/128) removed the 26-file experimental ChromeML/browser module and its build/provider integration. A complete recursive `main` Git tree response was **not truncated** and contained **294 tracked blobs**. Neither `standalone-chrome-experimental/` nor `webmcp/` occurs at its root; runtime-related branch removals are guarded by the existing regression suite.
- Intentional browser-word matches on `main`: `docs/ADR-0001-BROWSER-INDEPENDENCE.md`, `src/test/java/io/synexia/chromellm/cli/BrowserlessConditionVectorTest.java`, `standalone/src/test/java/io/synexia/chromellm/standalone/DefaultRuntimeBrowserFreeContractTestMain.java`, and `standalone/src/test/scripts/browser_free_guard_test.py`. Do **not** delete guards or historical license/provenance records.
- Earlier post-merge runs on this SHA: [Standalone inference](https://github.com/hsoliwal/ChromeLLM/actions/runs/48720375801) and [java-native-diffusion-gpu-vision](https://github.com/hsoliwal/ChromeLLM/actions/runs/48720375713), both reported `success`.

## Full current branch-tip root inventory

`GET /repos/hsoliwal/ChromeLLM/branches?per_page=100&page=1,2` listed **147 branch tips**, and all reported `protected=true`. Each branch head was examined via `GET /repos/hsoliwal/ChromeLLM/git/trees/{head_sha}` (root tree; not a recursive inspection of each of the 147 codebases).

| Root-path observation | Count | Disposition |
|---|---:|---|
| `standalone-chrome-experimental/` | 1 | Historical `claude/chrome-model-experimental-20261206`; 26 tracked experimental files. |
| `webmcp/` | 44 | Historical JavaScript WebMCP adapter directories; for three representative tips, a recursive tree confirmed `register-chromellm-tools.mjs`. |
| Neither directory at the inspected root | 102 | Root-tree-only negative; not proof that these branches have no other browser-related source in nested paths. |

For **all 45** browser-directory-bearing tips, exact GitHub compare metadata was read against `main@a560ed18`: **42 have no unique commits relative to cleaned main** (`behind_by=0` when comparing historic tip → clean main). This includes the sole ChromeML experiment branch (the clean main is nine commits ahead). Their objects remain reachable in Git history, but the delivered head no longer exposes that code.

Three **divergent** WebMCP-bearing tips have unmerged contributions. They are **HOLD**, not safe to discard as duplicate history, merge automatically or overwrite merely to make a filename disappear:

| Branch | Unique commits | Source area |
|---|---:|---|
| `enhance/chromeai-java-jni-category-continuation-20261115` | 1 | Coding-agent/JNI contracts |
| `feature/pinned-dawn-artifact-maven-20261115` | 13 | Maven/Dawn artifact provider |
| `m3/qualified-maven-native-20261115-daf8de33` | 1 | Native packaging and smart builds |

### Browser-directory-bearing branch identities

The following **44** branch tips contain a root `webmcp/` directory. Every one was source-identity compared to the pinned clean `main`. Only the three marked `DIVERGED` contain commits absent from `main`; the rest are direct ancestors.

01. `audit/chromellm-full-first-parent-custody-20261115` — ancestor of cleaned main
02. `audit/chromellm-second-parent-custody-20261115` — ancestor of cleaned main
03. `build/maven-model-download-20261115` — ancestor of cleaned main
04. `build/maven-model-download-followup-9182342227` — ancestor of cleaned main
05. `build/native-maven-dist-20261115-002361` — ancestor of cleaned main
06. `ci/chromellm-build-advice-20261115` — ancestor of cleaned main
07. `codex/chromellm-build-context-20261115-2054d8dfa17a` — ancestor of cleaned main
08. `codex/maven-smart-build-provisioning-20261115` — ancestor of cleaned main
09. `codex/mcp-smart-build-recovery-20261115-92d36e` — ancestor of cleaned main
10. `enhance/chromeai-java-jni-category-continuation-20261115` — DIVERGED (1 unique commit; coding-agent/JNI changes)
11. `feat/chrome-ai-agent-workspace-20261115` — ancestor of cleaned main
12. `feat/chrome-ai-build-agent-20261115` — ancestor of cleaned main
13. `feat/chrome-ai-build-hooks-20261115` — ancestor of cleaned main
14. `feat/chromeai-agent-java-qualified-20261115` — ancestor of cleaned main
15. `feat/maven-lazy-dawn-release-20261115` — ancestor of cleaned main
16. `feature/agent-plan-dag-20261115` — ancestor of cleaned main
17. `feature/chrome-ai-native-planner-20261115` — ancestor of cleaned main
18. `feature/lazy-model-artifact-20261115` — ancestor of cleaned main
19. `feature/maven-binary-download-20261115` — ancestor of cleaned main
20. `feature/maven-fork-smart-builder-20261115` — ancestor of cleaned main
21. `feature/native-model-lifecycle-20261115` — ancestor of cleaned main
22. `feature/pinned-dawn-artifact-maven-20261115` — DIVERGED (13 unique commits; Maven/Dawn artifact changes)
23. `fix/chrome-ai-windows-config-origin-20261115` — ancestor of cleaned main
24. `fix/chromellm-cache-path-alias-windows-20261117` — ancestor of cleaned main
25. `fix/chromellm-merged-runtime-20261115-51e8e760` — ancestor of cleaned main
26. `fix/maven-binary-merge-repair-20261115-61a2b0` — ancestor of cleaned main
27. `fix/maven-binary-merge-repair-20261115-5445facb` — ancestor of cleaned main
28. `fix/maven-smart-build-model-download-20261115` — ancestor of cleaned main
29. `fix/native-maven-profile-conflict-20261115` — ancestor of cleaned main
30. `fix/windows-jni-dependent-dll-search-20261115` — ancestor of cleaned main
31. `m3/atom-pattern-chrome-admission-20261115` — ancestor of cleaned main
32. `m3/atom-pattern-first-chrome-20261115` — ancestor of cleaned main
33. `m3/chromellm-superset-20261116` — ancestor of cleaned main
34. `m3/java-jni-agent-cache-recovery-20261115` — ancestor of cleaned main
35. `m3/java-jni-convergence-dcad8ed-20261115` — ancestor of cleaned main
36. `m3/maven-native-artifacts-20261115-5826c42a` — ancestor of cleaned main
37. `m3/native-smart-build-provider-20261115` — ancestor of cleaned main
38. `m3/native-smart-build-receiving-recovery-20261115` — ancestor of cleaned main
39. `m3/qualified-java-jni-merge-repair-20261115` — ancestor of cleaned main
40. `m3/qualified-maven-native-20261115-daf8de33` — DIVERGED (1 unique commit; native packaging and smart-build changes)
41. `recovery/coding-agent-category-selector-20261115` — ancestor of cleaned main
42. `work/bridge-backend-20261117` — ancestor of cleaned main
43. `work/chromellm-advice-profile-20261116` — ancestor of cleaned main
44. `work/chromellm-advice-v2-20261116` — ancestor of cleaned main

The one additional browser-bearing branch is `claude/chrome-model-experimental-20261206`, which contains `standalone-chrome-experimental/` and **is already an ancestor** of cleaned `main`.

## Metadata correction (remote administration)

Observed GitHub repository description: `OpenAI-compatible local API wrapper for Chrome Gemini Nano / ChromeML`.

**Exact desired description:** `Standalone Java 21 inference with llama.cpp CLI/JNI, native Dawn/WebGPU, Gemini API and MCP`.

A repository administrator must change **Settings → General → Description**, then independently read back `GET /repos/hsoliwal/ChromeLLM`. The connected GitHub interface supports repository metadata reads but does not expose repository-description mutation. Attempting to create a tracking issue returned **HTTP 410: Issues has been disabled in this repository**. No description change is claimed.

## Admission, protection and remaining limits

- No mass deletion, force-push, branch-tip reset, browser-runtime resurrection or loss of orphan native/JNI work. All 147 branches are protected. Historic commits should remain auditable; deleting a branch ref cannot erase a commit already merged into `main` history.
- GitHub `main` runtime removal: **PASS (already merged)**. 147 root-tree inspections and 45 branch-compare classifications: **PASS as scoped**. Exhaustive nested source analysis of all 147 historic snapshots: **NOT_RUN**. Three divergent branch semantic equivalence/merge proofs: **HOLD**.
- Metadata update: **BLOCKED (repository administration action unavailable in this interface)**. Local Windows checkout: **UNVERIFIED** (CodexPro workspace connector unavailable). No post-audit build, native runtime, or machine cleanup is claimed.
- This audit is one docs-only proposed addition; it does not change shipped code or the protected default branch. Publication/merge requires the repository's normal review and source-readback gates.
