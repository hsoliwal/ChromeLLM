#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
# SPDX-License-Identifier: Apache-2.0
"""Check the actual CI guard without keeping a copy of the retired browser providers."""
from fnmatch import fnmatchcase
from pathlib import Path
import re
import shlex
import subprocess
import sys
import unittest

ROOT = Path(__file__).resolve().parents[4]
WORKFLOWS = ROOT / ".github" / "workflows"
RETIRED = "standalone-chrome-experimental"
GUARD = re.compile(r"git grep -nE '([^']+)' -- ([^;\r\n]+); then\r?\n\s+echo 'Browser-dependent source reintroduced")


def guard():
    found = GUARD.search((WORKFLOWS / "standalone-core.yml").read_text(encoding="utf-8"))
    if found is None:
        raise AssertionError("browser guard step not found in standalone-core.yml")
    return re.compile(found.group(1)), found.group(2).split()


def tracked_files(*paths):
    result = subprocess.check_output(["git", "ls-files", "-z", "--", *paths], cwd=ROOT)
    return [path for path in result.decode("utf-8").split("\0") if path]


class BrowserFreeGuardTest(unittest.TestCase):
    def test_production_paths_pass_the_guard(self):
        pattern, paths = guard()
        for required in ("src/main/java", "standalone/src/main/java", "native",
                         "standalone/native", ".github/actions/build-ai"):
            self.assertIn(required, paths)
        for path in tracked_files(*paths):
            text = (ROOT / path).read_text(encoding="utf-8", errors="replace")
            self.assertIsNone(pattern.search(text), f"guard match in production path {path}")

    def test_guard_rejects_retired_providers_and_runner(self):
        pattern, _ = guard()
        for marker in ("ChromeMlBackend", "ChromeMlProvider", "ChromeModelDirectory", "ChromeInstallation",
                       "ChatBridgeBackend", "ChatBridgeProvider", "ChromeMLBareRunner", "GetChromeMLAPI",
                       "optimization_guide_internal", "OptGuideOnDeviceModel", "--backend chrome-ml",
                       "--backend bridge", "document.modelContext"):
            with self.subTest(marker=marker):
                self.assertRegex(marker, pattern)

    def test_retired_module_is_absent_and_would_trigger_ci(self):
        self.assertEqual([], tracked_files(RETIRED))
        workflow = (WORKFLOWS / "standalone-core.yml").read_text(encoding="utf-8")
        tracked = next(line for line in workflow.splitlines() if "git ls-files -- runtime " in line)
        paths = shlex.split(tracked.split(" -- ", 1)[1].split(" | ", 1)[0])
        triggers = re.findall(r"(?m)^    paths: (.+)$", workflow)
        self.assertEqual(2, len(triggers), "both push and pull_request must check the retired tree")
        for path in (f"{RETIRED}/pom.xml", f"{RETIRED}/native/ChromeMLBareRunner.cpp"):
            self.assertTrue(any(fnmatchcase(path, rule) for rule in paths), path)
            for trigger in triggers:
                self.assertTrue(any(fnmatchcase(path, rule) for rule in re.findall(r"'([^']+)'", trigger)), path)

    def test_no_build_references_the_retired_module(self):
        for build in [ROOT / "pom.xml", ROOT / "standalone" / "pom.xml", *sorted(WORKFLOWS.glob("*.yml"))]:
            self.assertNotIn("chrome-experimental", build.read_text(encoding="utf-8"), str(build))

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
