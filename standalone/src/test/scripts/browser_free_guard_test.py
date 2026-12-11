#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
# SPDX-License-Identifier: Apache-2.0
"""Exercise the CI browser-removal boundary, including retired opt-in paths."""
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[4]
WORKFLOWS = ROOT / ".github" / "workflows"
WORKFLOW = WORKFLOWS / "standalone-core.yml"
RETIRED_MODULE = "standalone-chrome-experimental"
GUARD = re.compile(r"git grep -nE '([^']+)' -- ([^;\r\n]+); then\r?\n\s+echo 'Browser-dependent source reintroduced")
TRACKED_GUARD = re.compile(r"git ls-files -- ([^|\r\n]+)\| tee /tmp/legacy-browser-tracked\.txt")


def guard():
    found = GUARD.search(WORKFLOW.read_text(encoding="utf-8"))
    if found is None:
        raise AssertionError("browser source guard step not found in standalone-core.yml")
    return re.compile(found.group(1)), found.group(2).split()


def tracked_guard_paths():
    found = TRACKED_GUARD.search(WORKFLOW.read_text(encoding="utf-8"))
    if found is None:
        raise AssertionError("browser tracked-file guard step not found in standalone-core.yml")
    return found.group(1).split()


def tracked_paths(root, paths):
    result = subprocess.run(["git", "ls-files", "-z", "--", *paths],
                            cwd=root, check=True, stdout=subprocess.PIPE)
    return [p.decode("utf-8", "surrogateescape") for p in result.stdout.split(b"\0") if p]


class BrowserFreeGuardTest(unittest.TestCase):
    def test_default_paths_pass_the_guard(self):
        pattern, paths = guard()
        for required in ("src/main", "standalone/src/main", "native",
                         "standalone/native", ".github/actions/build-ai"):
            self.assertIn(required, paths)
            self.assertTrue((ROOT / required).is_dir(), required)
        for path in tracked_paths(ROOT, paths):
            text = (ROOT / path).read_text(encoding="utf-8", errors="replace")
            self.assertIsNone(pattern.search(text), f"guard match in production path {path}")

    def test_guard_rejects_retired_provider_signatures(self):
        pattern, _ = guard()
        for token in ("ChromeAiBackend", "ChromeDevTools", "ChromeProcess", "ChatBridgeBackend",
                      "ChatBridgeProvider", "ChromeModelBackend", "ChromeMlProvider", "ChromeModelDirectory",
                      "ChromeMlBackend", "ChromeMLBareRunner", "--backend chrome-ml", "--backend bridge",
                      "ChromeInstallation", "optimization_guide_internal.dll", "OptGuideOnDeviceModel",
                      "GetChromeMLAPI", "WebMcpBridge", "document.modelContext", "chrome.runtime",
                      "chrome.tabs", "chrome.scripting", "--backend=bridge", "--chrome-base"):
            with self.subTest(token=token):
                self.assertIsNotNone(pattern.search(token))
        for token in ("LlamaCppCliBackend", "LlamaCppJniBackend", "GeminiApiBackend",
                      "ModelBackendProvider", "McpStdioServer", "Dawn/WebGPU", "webgpu_dawn",
                      "--backend cli", "--backend jni", "--backend gemini"):
            with self.subTest(token=token):
                self.assertIsNone(pattern.search(token))

    def test_retired_module_and_tracked_paths_are_absent(self):
        paths = tracked_guard_paths()
        self.assertIn(RETIRED_MODULE, paths)
        self.assertFalse((ROOT / RETIRED_MODULE).exists() or (ROOT / RETIRED_MODULE).is_symlink(), "retired browser module exists")
        self.assertEqual([], tracked_paths(ROOT, paths))

    def test_guard_rejects_a_restored_opt_in_module(self):
        paths = tracked_guard_paths()
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            subprocess.run(["git", "init", "-q"], cwd=root, check=True)
            files = [f"{RETIRED_MODULE}/provider/src/main/java/Provider.java",
                     f"{RETIRED_MODULE}/native/ChromeMLBareRunner.cpp",
                     f"{RETIRED_MODULE}/pom.xml", "runtime/legacy.cpp", "webmcp/bridge.js"]
            for name in files + ["standalone/src/main/java/LocalProvider.java"]:
                path = root / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text("fixture\n", encoding="utf-8")
            subprocess.run(["git", "add", "."], cwd=root, check=True)
            self.assertEqual(sorted(files), sorted(tracked_paths(root, paths)))

    def test_retired_module_is_not_built(self):
        for build in [ROOT / "pom.xml", ROOT / "standalone" / "pom.xml", *sorted(WORKFLOWS.glob("*.yml"))]:
            for line in build.read_text(encoding="utf-8").splitlines():
                if "chrome-experimental" not in line:
                    continue
                # Only the removal guard and workflow triggers may name the retired path.
                if build == WORKFLOW and (line.strip().startswith("paths: [")
                        or TRACKED_GUARD.search(line)):
                    continue
                self.fail(f"{build} references the retired module: {line}")
        workflow = WORKFLOW.read_text(encoding="utf-8")
        triggers = [line for line in workflow.splitlines() if line.strip().startswith("paths: [")]
        self.assertEqual(2, len(triggers))
        for trigger in triggers:
            self.assertIn("'standalone/**'", trigger)
            self.assertIn(f"'{RETIRED_MODULE}/**'", trigger)

    def test_default_module_registers_no_provider(self):
        services = ROOT / "standalone" / "src" / "main" / "resources" / "META-INF" / "services"
        self.assertFalse(services.exists() and any(services.iterdir()))
        descriptor = (ROOT / "standalone" / "src" / "main" / "java" / "module-info.java").read_text(encoding="utf-8")
        self.assertNotRegex(descriptor, r"(?m)^\s*provides\s")

    def test_removed_provider_files_stay_listed_by_the_tracked_file_guard(self):
        paths = tracked_guard_paths()
        for removed in ("ChromeAiBackend.java", "ChatBridgeBackend.java", "ChromeModelBackend.java"):
            self.assertIn("standalone/src/main/java/io/synexia/chromellm/standalone/" + removed, paths)


if __name__ == "__main__":
    sys.exit(0 if unittest.main(exit=False).result.wasSuccessful() else 1)
