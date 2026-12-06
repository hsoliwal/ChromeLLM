#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
# SPDX-License-Identifier: Apache-2.0
"""The CI browser guard still rejects Chrome-model providers in every default path.

The guard's own pattern and scanned paths are read from standalone-core.yml, so this test checks
the guard as CI runs it. It shows that the default tree passes, that every provider source of the
opt-in experimental module would be rejected in a default path, and that no default POM or
workflow builds that module.
"""
from pathlib import Path
import re
import sys
import unittest

ROOT = Path(__file__).resolve().parents[4]
WORKFLOWS = ROOT / ".github" / "workflows"
EXPERIMENTAL = ROOT / "standalone-chrome-experimental"
EXPERIMENTAL_MAIN = EXPERIMENTAL / "provider" / "src" / "main" / "java"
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

    def test_every_experimental_provider_source_would_be_rejected_in_a_default_path(self):
        pattern, _ = guard()
        providers = [path for path in sources(EXPERIMENTAL_MAIN)
                     if path.suffix == ".java" and path.name.startswith(("Chrome", "ChatBridge"))]
        self.assertGreaterEqual(len(providers), 6)
        for path in providers:
            text = path.read_text(encoding="utf-8")
            self.assertIsNotNone(pattern.search(text), f"guard would admit {path.name} into a default path")

    def test_experimental_module_is_outside_guarded_built_and_triggered_paths(self):
        _, paths = guard()
        relative = EXPERIMENTAL.relative_to(ROOT).as_posix()
        for scanned in paths:
            self.assertFalse(relative.startswith(scanned.rstrip("/") + "/"), scanned)
        for build in [ROOT / "pom.xml", ROOT / "standalone" / "pom.xml", *sorted(WORKFLOWS.glob("*.yml"))]:
            text = build.read_text(encoding="utf-8")
            self.assertNotIn("chrome-experimental", text, f"{build} references the experimental module")
        triggers = (WORKFLOWS / "standalone-core.yml").read_text(encoding="utf-8")
        self.assertIn("paths: ['standalone/**'", triggers)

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
