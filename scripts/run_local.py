#!/usr/bin/env python3
"""Start BarLog locally: pose service (:8001), Spring Boot API (:8080) and web app (:5173).

    python scripts/run_local.py                 # everything
    python scripts/run_local.py --no-analysis   # skip the pose service (videos get "analysis offline")
    python scripts/run_local.py --no-api        # e.g. when you run the API from your IDE

Output from each part is prefixed with [pose], [api] or [web]. Ctrl+C stops everything.
If one part crashes (e.g. the API cannot reach the database), the launcher shows its error and stops the rest.

Configuration
  API       barlog-back/.env, plus the repo-root .env if present (real environment variables win)
  web app   barlog-web/.env (VITE_API_URL, VITE_GOOGLE_CLIENT_ID)
  pose      barlog-analysis/.venv (see barlog-analysis/README.md), or pass --analysis-python
Standard library only; works on Linux, macOS and Windows.
"""
from __future__ import annotations

import argparse
import os
import shutil
import signal
import socket
import subprocess
import sys
import threading
import time
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
WINDOWS = os.name == "nt"
COLOR = {"pose": "35", "api": "36", "web": "32", "launcher": "33"}
USE_COLOR = sys.stdout.isatty() and not WINDOWS or os.environ.get("FORCE_COLOR")
print_lock = threading.Lock()


def say(name: str, line: str) -> None:
    tag = f"[{name}]".ljust(10)
    if USE_COLOR:
        tag = f"\033[{COLOR.get(name, '0')}m{tag}\033[0m"
    with print_lock:
        print(f"{tag} {line}", flush=True)


def load_env_file(path: Path) -> dict[str, str]:
    """KEY=VALUE lines; comments, blank lines and an optional 'export ' prefix are ignored, quotes stripped."""
    values: dict[str, str] = {}
    if not path.is_file():
        return values
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.removeprefix("export ").split("=", 1)
        value = value.strip()
        if len(value) >= 2 and value[0] == value[-1] and value[0] in "'\"":
            value = value[1:-1]
        values[key.strip()] = value
    return values


def port_in_use(port: int) -> bool:
    for host in ("127.0.0.1", "::1"):
        try:
            with socket.create_connection((host, port), timeout=0.5):
                return True
        except OSError:
            pass
    return False


def healthy(url: str) -> bool:
    try:
        with urllib.request.urlopen(url, timeout=3) as r:
            return 200 <= r.status < 300
    except Exception:
        return False


class Part:
    def __init__(self, name: str, cmd: list[str], cwd: Path, health: str, env: dict[str, str] | None = None):
        self.name, self.cmd, self.cwd, self.health = name, cmd, cwd, health
        self.env = env or os.environ.copy()
        self.proc: subprocess.Popen | None = None
        self.ready = False

    def start(self) -> None:
        kwargs = dict(cwd=self.cwd, env=self.env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                      text=True, encoding="utf-8", errors="replace", bufsize=1)
        if WINDOWS:
            kwargs["creationflags"] = subprocess.CREATE_NEW_PROCESS_GROUP
        else:
            kwargs["start_new_session"] = True   # own process group, so stop() also ends child processes
        self.proc = subprocess.Popen(self.cmd, **kwargs)
        threading.Thread(target=self._pump, daemon=True).start()

    def _pump(self) -> None:
        for line in self.proc.stdout:
            say(self.name, line.rstrip())

    def stop(self) -> None:
        if not self.proc or self.proc.poll() is not None:
            return
        if WINDOWS:
            subprocess.run(["taskkill", "/T", "/F", "/PID", str(self.proc.pid)], capture_output=True)
            return
        try:
            os.killpg(self.proc.pid, signal.SIGTERM)
            self.proc.wait(timeout=15)
        except (ProcessLookupError, subprocess.TimeoutExpired):
            try:
                os.killpg(self.proc.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass


def analysis_python(override: str | None) -> Path | None:
    if override:
        return Path(override)
    venv = ROOT / "barlog-analysis" / ".venv"
    candidate = venv / ("Scripts/python.exe" if WINDOWS else "bin/python")
    return candidate if candidate.exists() else None


def main() -> int:
    ap = argparse.ArgumentParser(description="Run BarLog locally (pose service, API, web app).")
    ap.add_argument("--no-analysis", action="store_true", help="do not start the pose service")
    ap.add_argument("--no-api", action="store_true", help="do not start the API")
    ap.add_argument("--no-web", action="store_true", help="do not start the web app")
    ap.add_argument("--analysis-python", help="Python interpreter that has the pose service's packages installed")
    ap.add_argument("--timeout", type=int, default=240, help="seconds to wait for everything to become healthy")
    args = ap.parse_args()

    parts: list[Part] = []

    # Pose service
    if not args.no_analysis:
        py = analysis_python(args.analysis_python)
        if port_in_use(8001):
            say("launcher", "Port 8001 is in use: assuming the pose service is already running.")
        elif py is None:
            say("launcher", "No barlog-analysis/.venv found, so the pose service is skipped (videos will show "
                            "'analysis offline'). Set it up as in barlog-analysis/README.md, or use --analysis-python.")
        else:
            env = dict(os.environ, PRELOAD_MODEL="1", YOLO_OFFLINE=os.environ.get("YOLO_OFFLINE", "1"),
                       PYTHONDONTWRITEBYTECODE="1")
            if not (ROOT / "barlog-analysis" / "yolo11n-pose.pt").exists():
                env.pop("YOLO_OFFLINE")   # first run: let Ultralytics download the weights
            parts.append(Part("pose", [str(py), "-m", "uvicorn", "barlog_analysis.app:app", "--host", "127.0.0.1",
                                       "--port", "8001"], ROOT / "barlog-analysis", "http://127.0.0.1:8001/health", env))

    # API (real environment variables win over the root .env, like Spring's own .env import)
    if args.no_api:
        pass
    elif port_in_use(8080):
        say("launcher", "Port 8080 is in use: assuming the API is already running.")
    else:
        env = {**load_env_file(ROOT / ".env"), **os.environ}
        mvnw = str(ROOT / "barlog-back" / ("mvnw.cmd" if WINDOWS else "mvnw"))
        parts.append(Part("api", [mvnw, "-q", "spring-boot:run"], ROOT / "barlog-back",
                          "http://127.0.0.1:8080/api/health", env))

    # Web app
    if not args.no_web:
        web = ROOT / "barlog-web"
        npm = shutil.which("npm.cmd" if WINDOWS else "npm")
        if port_in_use(5173):
            say("launcher", "Port 5173 is in use: assuming the web app is already running.")
        elif npm is None:
            say("launcher", "npm was not found, so the web app is skipped. Install Node.js 18+.")
        else:
            if not (web / "node_modules" / ".bin" / ("vite.cmd" if WINDOWS else "vite")).exists():
                say("launcher", "Installing web dependencies (npm install)...")
                if subprocess.run([npm, "install"], cwd=web).returncode != 0:
                    say("launcher", "npm install failed.")
                    return 1
            parts.append(Part("web", [npm, "run", "dev", "--", "--port", "5173", "--strictPort"], web,
                              "http://localhost:5173/"))

    if not parts:
        say("launcher", "Nothing to start.")
        return 0

    def stop_all() -> None:
        for p in reversed(parts):
            p.stop()

    # Ctrl+C, closing the terminal or a plain `kill` all stop the children (they run in their own process groups,
    # so nothing else would). SIGINT is reset too, in case the launcher was started with it ignored.
    def interrupted(*_):
        raise KeyboardInterrupt
    signal.signal(signal.SIGINT, interrupted)
    signal.signal(signal.SIGTERM, interrupted)
    if hasattr(signal, "SIGHUP"):
        signal.signal(signal.SIGHUP, interrupted)

    try:
        for p in parts:
            say("launcher", f"Starting {p.name}: {' '.join(Path(p.cmd[0]).name if i == 0 else c for i, c in enumerate(p.cmd))}")
            p.start()

        deadline = time.time() + args.timeout
        while not all(p.ready for p in parts):
            for p in parts:
                if p.proc.poll() is not None:
                    say("launcher", f"{p.name} stopped (exit code {p.proc.returncode}). Its error is above; "
                                    "stopping everything.")
                    stop_all()
                    return 1
                if not p.ready and healthy(p.health):
                    p.ready = True
                    say("launcher", f"{p.name} is up ({p.health})")
            if time.time() > deadline:
                waiting = ", ".join(p.name for p in parts if not p.ready)
                say("launcher", f"Still waiting for {waiting} after {args.timeout}s. Check the output above.")
                deadline = float("inf")
            time.sleep(1)

        say("launcher", "BarLog is running. Open http://localhost:5173  (Ctrl+C to stop)")
        while True:
            for p in parts:
                if p.proc.poll() is not None:
                    say("launcher", f"{p.name} stopped (exit code {p.proc.returncode}); stopping everything.")
                    stop_all()
                    return 1
            time.sleep(1)
    except KeyboardInterrupt:
        say("launcher", "Stopping...")
        stop_all()
        return 0


if __name__ == "__main__":
    sys.exit(main())
