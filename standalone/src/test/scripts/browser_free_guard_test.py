#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
# SPDX-License-Identifier: Apache-2.0
"""The CI browser guard still rejects Chrome-model providers in every default path.

The guard's own pattern and scanned paths are read from standalone-core.yml. The retired
module must be absent from both the Git index and working tree. Representative forbidden
markers must still be refused; native Dawn/WebGPU and MCP stdio remain independent.
"""
from pathlib import Path
import re
import sys
import subprocess
import unittest

ROOT = Path(__file__).resolve().parents[4]
WORKFLOWS = ROOT / ".github" / "workflows"
EXPERIMENTAL = ROOT / "standalone-chrome-experimental"
GUARD = re.compile(r"git grep -nE '([^']+)' -- ([^;\r\n]+); then\r?\n\s+echo 'Browser-dependent source reintroduced")


def guard():
    found = GUARD.search((WORKFLOWS / "standalone-core.yml").read_text(encoding="utf-8"))
    if found is None:
        raise AssertionError("browser guard step not found in standalone-core.yml")
    return re.compile(found.group(1)), found.group(2).split()


def sources(folder):
    return sorted(path for path in folder.rglob("*") if path.is_file())


class BrowserFreeGuardTest(unittest.TestCase):
    def test_default_paths_pass_the_guard(self):
        pattern, paths = guard()
        self.assertIn("standalone/src/main/java", paths)
        for scanned in paths:
            for path in sources(ROOT / scanned):
                text = path.read_text(encoding="utf-8", errors="replace")
                self.assertIsNone(pattern.search(text), f"guard match in default path {path}")

    def test_retired_provider_markers_refused_and_native_markers_retained(self):
        pattern, _ = guard()
        for marker in ("ChromeAiBackend", "ChatBridgeBackend", "ChromeMlBackend",
                       "ChromeModelDirectory", "ChromeInstallation", "optimization_guide_internal",
                       "OptGuideOnDeviceModel", "GetChromeMLAPI", "document.modelContext",
                       "chrome.tabs", "--backend chrome-ml", "--backend bridge"):
            with self.subTest(marker=marker):
                self.assertIsNotNone(pattern.search(marker))
        for marker in ("Dawn", "WebGPU", "WGSL", "LlamaCppJniBackend", "McpStdioServer",
                       "ModelBackendProvider", "GeminiApiBackend"):
            with self.subTest(marker=marker):
                self.assertIsNone(pattern.search(marker))

    def test_retired_module_absent_and_not_referenced_by_builds(self):
        self.assertFalse(EXPERIMENTAL.exists() or EXPERIMENTAL.is_symlink())
        result = subprocess.run(["git", "ls-files", "-z", "--",
                                 EXPERIMENTAL.relative_to(ROOT).as_posix()],
                                cwd=ROOT, check=True, capture_output=True)
        self.assertEqual(b"", result.stdout)
        for build in [ROOT / "pom.xml", ROOT / "standalone" / "pom.xml",
                      *sorted(WORKFLOWS.glob("*.yml"))]:
            text = build.read_text(encoding="utf-8")
            self.assertNotIn("chrome-experimental", text, f"{build} references the retired module")
        workflow = (WORKFLOWS / "standalone-core.yml").read_text(encoding="utf-8")
        self.assertIn("paths: ['standalone*/**'", workflow)
        self.assertIn(":(glob)standalone-chrome[-]experimental/**", workflow)

    def test_default_module_registers_no_provider(self):
        services = ROOT / "standalone" / "src" / "main" / "resources" / "META-INF" / "services"
        self.assertFalse(services.exists() and any(services.iterdir()))
        descriptor = (ROOT / "standalone" / "src" / "main" / "java" / "module-info.java").read_text(encoding="utf-8")
        self.assertNotRegex(descriptor, r"(?m)^\s*provides\s")

    def test_removed_provider_files_stay_listed_by_the_tracked_file_guard(self):
        workflow = (WORKFLOWS / "standalone-core.yml").read_text(encoding="utf-8")
        for removed in ("ChromeAiBackend.java", "ChatBridgeBackend.java", "ChromeModelBackend.java"):
            self.assertIn("standalone/src/main/java/io/synexia/chromellm/standalone/" + removed, workflow)


if __name__ == "__main__":
    sys.exit(0 if unittest.main(exit=False).result.wasSuccessful() else 1)
