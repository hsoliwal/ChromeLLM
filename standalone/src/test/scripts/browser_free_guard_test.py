#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
# SPDX-License-Identifier: Apache-2.0
"""Exercise the workflow guard without keeping the retired providers as fixtures."""
from pathlib import Path
import re
import sys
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
        for required in ("src/main", "standalone/src/main", "native", "standalone/native", ".github/actions/build-ai"):
            self.assertIn(required, paths)
            self.assertTrue((ROOT / required).is_dir(), required)
        for scanned in paths:
            for path in sources(ROOT / scanned):
                text = path.read_text(encoding="utf-8", errors="replace")
                self.assertIsNone(pattern.search(text), f"guard match in default path {path}")

    def test_retired_providers_and_native_loader_are_rejected(self):
        pattern, _ = guard()
        for probe in ("ChromeAiBackend", "ChromeDevTools", "ChromeProcess", "ChatBridgeBackend",
                      "ChatBridgeProvider", "ChromeModelBackend", "ChromeMlBackend", "ChromeMlProvider",
                      "ChromeModelDirectory", "ChromeInstallation", "ChromeMLBareRunner",
                      "optimization_guide_internal.dll", "OptGuideOnDeviceModel", "GetChromeMLAPI",
                      "WebMcpBridge", "document.modelContext", "chrome.runtime", "chrome.tabs",
                      "chrome.scripting", "--backend chrome-ml", "--backend=bridge", "--chrome-base"):
            with self.subTest(probe=probe):
                self.assertRegex(probe, pattern)
        for allowed in ("--backend cli", "--backend jni", "--backend gemini", "webgpu_dawn", "McpStdioServer"):
            self.assertNotRegex(allowed, pattern)

    def test_retired_module_is_absent_and_reintroduction_triggers_ci(self):
        self.assertFalse(EXPERIMENTAL.exists() or EXPERIMENTAL.is_symlink())
        for build in [ROOT / "pom.xml", ROOT / "standalone" / "pom.xml", *sorted(WORKFLOWS.glob("*.yml"))]:
            text = build.read_text(encoding="utf-8")
            self.assertNotIn("chrome-experimental", text, f"{build} references the retired module")
        workflow = (WORKFLOWS / "standalone-core.yml").read_text(encoding="utf-8")
        for event in ("push", "pull_request"):
            self.assertRegex(workflow, rf"(?m)^  {event}:\n    paths: .*'standalone-\*/\*\*'")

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
