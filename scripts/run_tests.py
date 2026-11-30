#!/usr/bin/env python3
"""Run every automated test suite and print a summary. Standard library only.

    python scripts/run_tests.py              # backend, pose service and web build
    python scripts/run_tests.py api pose     # just some of them

  api   barlog-back: JUnit + Spring integration tests (H2 in-memory, no database or AWS needed)
  pose  barlog-analysis: pytest (synthetic skeletons, local HTTP server; no model or video needed)
  web   barlog-web: production build (catches broken imports and syntax)
"""
from __future__ import annotations

import os
import re
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
WINDOWS = os.name == "nt"


def java_major() -> int:
    try:
        out = subprocess.run(["java", "-version"], capture_output=True, text=True).stderr
        m = re.search(r'version "(\d+)', out)
        return int(m.group(1)) if m else 0
    except OSError:
        return 0


def api() -> list[str]:
    cmd = [str(ROOT / "barlog-back" / ("mvnw.cmd" if WINDOWS else "mvnw")), "-B", "-q", "test"]
    if java_major() >= 25:   # Mockito's Byte Buddy needs this flag on new JDKs
        cmd.append("-DargLine=-Dnet.bytebuddy.experimental=true")
    return cmd


def pose() -> list[str]:
    venv = ROOT / "barlog-analysis" / ".venv"
    py = venv / ("Scripts/python.exe" if WINDOWS else "bin/python")
    return [str(py if py.exists() else sys.executable), "-m", "pytest", "-q", "-p", "no:cacheprovider", "tests"]


def web() -> list[str]:
    return ["npm.cmd" if WINDOWS else "npm", "run", "build"]


SUITES = {"api": (api, "barlog-back"), "pose": (pose, "barlog-analysis"), "web": (web, "barlog-web")}


def main() -> int:
    wanted = sys.argv[1:] or list(SUITES)
    unknown = [w for w in wanted if w not in SUITES]
    if unknown:
        print(f"Unknown suite(s): {', '.join(unknown)}. Choose from: {', '.join(SUITES)}")
        return 2
    results = []
    for name in wanted:
        make_cmd, folder = SUITES[name]
        if name == "web" and not (ROOT / folder / "node_modules" / ".bin" / ("vite.cmd" if WINDOWS else "vite")).exists():
            print("\n=== web: dependencies missing. Run `npm install` in barlog-web first.")
            results.append((name, False, 0.0))
            continue
        cmd = make_cmd()
        print(f"\n=== {name}: {' '.join(Path(cmd[0]).name if i == 0 else c for i, c in enumerate(cmd))}", flush=True)
        started = time.time()
        env = dict(os.environ, PYTHONDONTWRITEBYTECODE="1")
        code = subprocess.run(cmd, cwd=ROOT / folder, env=env).returncode
        results.append((name, code == 0, time.time() - started))

    reports = ROOT / "barlog-back" / "target" / "surefire-reports"
    print("\nSummary")
    for name, ok, took in results:
        extra = ""
        if name == "api" and reports.is_dir():
            runs = [re.search(r"Tests run: (\d+), Failures: (\d+), Errors: (\d+)", p.read_text())
                    for p in reports.glob("*.txt")]
            total = sum(int(m.group(1)) for m in runs if m)
            bad = sum(int(m.group(2)) + int(m.group(3)) for m in runs if m)
            extra = f"  {total - bad}/{total} tests passed"
        print(f"  {'PASS' if ok else 'FAIL'}  {name:<5} {took:6.1f}s{extra}")
    return 0 if all(ok for _, ok, _ in results) else 1


if __name__ == "__main__":
    sys.exit(main())
