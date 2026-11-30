#!/usr/bin/env python3
"""Run clips straight through the pose service and print what it found. Standard library only.

    python scripts/analyze_videos.py ~/Videos/barlog-test/*.mp4
    python scripts/analyze_videos.py ~/Videos/barlog-test --exercise SQUAT --json results.json

Useful for trying many clips quickly (no sign-in, no workout logging). The files are served from a temporary
web server on this machine, so the pose service must run here too (python scripts/run_local.py, or just its
[pose] part on :8001). Folders are expanded to the .mp4/.mov/.webm files inside them.

--exercise AUTO (default) lets the service detect the exercise; give PUSH_UP, PULL_UP, SQUAT, DIP, PLANK,
DEAD_HANG or L_SIT to force one. --api-key (or ANALYSIS_API_KEY) if the service requires a key.
"""
from __future__ import annotations

import argparse
import json
import os
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

EXTS = {".mp4", ".mov", ".webm"}


def collect(paths: list[str]) -> list[Path]:
    files: list[Path] = []
    for p in map(lambda s: Path(s).expanduser(), paths):
        if p.is_dir():
            files += sorted(f for f in p.iterdir() if f.suffix.lower() in EXTS)
        elif p.is_file():
            files.append(p)
        else:
            print(f"skipping {p}: not found")
    return files


def serve(files: list[Path]) -> tuple[ThreadingHTTPServer, str]:
    """Serve exactly these files as /0/<name>, /1/<name>, ... on a random local port."""
    table = {f"/{i}/{urllib.parse.quote(f.name)}": f for i, f in enumerate(files)}

    class Handler(SimpleHTTPRequestHandler):
        def translate_path(self, path):
            f = table.get(urllib.parse.urlsplit(path).path)
            return str(f) if f else "/nonexistent"

        def log_message(self, *args):
            pass

    httpd = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    threading.Thread(target=httpd.serve_forever, daemon=True).start()
    return httpd, f"http://127.0.0.1:{httpd.server_address[1]}"


def analyze(service: str, video_url: str, exercise: str, api_key: str | None, timeout: int):
    req = urllib.request.Request(service.rstrip("/") + "/analyze", method="POST",
                                 data=json.dumps({"videoUrl": video_url, "exercise": exercise}).encode(),
                                 headers={"Content-Type": "application/json", **({"X-Api-Key": api_key} if api_key else {})})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, json.load(r)
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "replace")[:300]
    except urllib.error.URLError as e:
        return 0, f"cannot reach the pose service at {service}: {e.reason}"


def main() -> int:
    ap = argparse.ArgumentParser(description="Analyze clips with the BarLog pose service.")
    ap.add_argument("paths", nargs="+", help="video files and/or folders")
    ap.add_argument("--exercise", default="AUTO")
    ap.add_argument("--service", default="http://127.0.0.1:8001")
    ap.add_argument("--api-key", default=os.environ.get("ANALYSIS_API_KEY"))
    ap.add_argument("--timeout", type=int, default=600, help="seconds per clip")
    ap.add_argument("--json", help="also save the full results (without skeleton tracks) to this file")
    args = ap.parse_args()

    files = collect(args.paths)
    if not files:
        print("No .mp4/.mov/.webm files found.")
        return 1
    httpd, base = serve(files)
    saved, rows = [], []
    try:
        for i, f in enumerate(files):
            print(f"\n[{i + 1}/{len(files)}] {f.name} ({f.stat().st_size / 1e6:.1f} MB)", flush=True)
            started = time.time()
            status, r = analyze(args.service, f"{base}/{i}/{urllib.parse.quote(f.name)}", args.exercise.upper(),
                                args.api_key, args.timeout)
            took = time.time() - started
            if status != 200:
                print(f"  error: HTTP {status} {r}")
                rows.append((f.name, "ERROR", "", "", f"{took:.0f}s"))
                if status == 0:
                    break
                continue
            frames = (r.get("track") or {}).get("frames") or []
            seen = sum(1 for fr in frames if fr.get("k"))
            held = r.get("holdSeconds")
            count = f"{held:.1f}s held" if held is not None else f"{r.get('repsDetected')} reps" + (
                f" +{r['partialReps']} partial" if r.get("partialReps") else "")
            result = r.get("overall") if r.get("status") == "COMPLETED" else f"FAILED: {r.get('failureReason')}"
            print(f"  exercise  {r.get('exercise')}  (detected {r.get('detectedExercise')}, "
                  f"confidence {r.get('detectionConfidence')})")
            print(f"  result    {result}, {count}")
            print(f"  person    in {seen}/{len(frames)} sampled frames; analysis took {took:.1f}s")
            print(f"  summary   {r.get('summary')}")
            for item in r.get("items", []):
                print(f"    {item.get('type'):<8} {item.get('t', ''):>5}  {item.get('text')}")
            rows.append((f.name, result, r.get("exercise"), count, f"{took:.0f}s"))
            r.pop("track", None)
            saved.append({"file": str(f), **r})
    finally:
        httpd.shutdown()

    print("\nSummary")
    width = max(len(r[0]) for r in rows) if rows else 10
    for name, result, ex, count, took in rows:
        print(f"  {name:<{width}}  {str(ex):<10} {result:<28} {count:<18} {took}")
    if args.json:
        Path(args.json).write_text(json.dumps(saved, indent=2), encoding="utf-8")
        print(f"\nFull results saved to {args.json}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
