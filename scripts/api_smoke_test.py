#!/usr/bin/env python3
"""End-to-end checks against a running BarLog API (local or deployed). Standard library only.

    python scripts/api_smoke_test.py --email you@example.com --password '...'
    python scripts/api_smoke_test.py --token <JWT>
    python scripts/api_smoke_test.py --token <JWT> --video ~/Videos/barlog-test/pushups.mp4 --keep

Signing in
  --email/--password  an account with a password (Google accounts can set one on the Profile page)
  --token             any account: sign in on the web app, open the browser console (F12) and run
                      localStorage.getItem('barlog.token')
  Both can also come from BARLOG_EMAIL / BARLOG_PASSWORD / BARLOG_TOKEN.

What it checks: health, that /api needs a JWT, login, the exercise catalogue, the workout session rules, set
logging/editing with validation, ownership (404 for ids that are not yours), progress analytics, and with --video the
whole presigned upload -> pose analysis -> playback flow. Everything it creates is deleted at the end unless --keep
(then the workout is finished, so you can open the set in the web app and watch the skeleton).
Exit code 0 when every check passed.
"""
from __future__ import annotations

import argparse
import json
import mimetypes
import os
import sys
import time
import urllib.error
import urllib.request
import uuid
from pathlib import Path

VIDEO_TYPES = {".mp4": "video/mp4", ".mov": "video/quicktime", ".webm": "video/webm"}
results: list[tuple[bool, str]] = []


def check(ok, name: str, detail: str = "") -> bool:
    ok = bool(ok)
    results.append((ok, name))
    mark = "PASS" if ok else "FAIL"
    if sys.stdout.isatty():
        mark = f"\033[{32 if ok else 31}m{mark}\033[0m"
    print(f"  {mark}  {name}" + (f"  ({detail})" if detail else ""), flush=True)
    return ok


def section(title: str) -> None:
    print(f"\n== {title}", flush=True)


class Api:
    def __init__(self, base: str, token: str | None = None):
        self.base = base.rstrip("/")
        self.token = token

    def call(self, method: str, path: str, body=None, auth: bool = True, raw: bytes | None = None,
             headers: dict | None = None, url: str | None = None):
        """Returns (status, parsed JSON or text). Never raises for HTTP errors."""
        h = dict(headers or {})
        data = raw
        if body is not None:
            data = json.dumps(body).encode()
            h["Content-Type"] = "application/json"
        if auth and self.token and url is None:
            h["Authorization"] = f"Bearer {self.token}"
        req = urllib.request.Request(url or self.base + path, data=data, method=method, headers=h)
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                return r.status, _parse(r.read())
        except urllib.error.HTTPError as e:
            return e.code, _parse(e.read())
        except urllib.error.URLError as e:
            return 0, str(e.reason)


def _parse(b: bytes):
    if not b:
        return None
    try:
        return json.loads(b)
    except ValueError:
        return b[:300].decode("utf-8", "replace")


def msg(body) -> str:
    return body.get("message", "") if isinstance(body, dict) else str(body or "")[:120]


def main() -> int:
    ap = argparse.ArgumentParser(description="Smoke-test a running BarLog API.")
    ap.add_argument("--api", default=os.environ.get("BARLOG_API", "http://localhost:8080/api"), help="API base URL")
    ap.add_argument("--web", default="http://localhost:5173", help="web app URL (only used in the final hint)")
    ap.add_argument("--email", default=os.environ.get("BARLOG_EMAIL"))
    ap.add_argument("--password", default=os.environ.get("BARLOG_PASSWORD"))
    ap.add_argument("--token", default=os.environ.get("BARLOG_TOKEN"))
    ap.add_argument("--exercise", default="PUSH_UP", help="exercise type for the test set (PUSH_UP, SQUAT, ...)")
    ap.add_argument("--video", help="also upload this clip and wait for the pose analysis")
    ap.add_argument("--timeout", type=int, default=300, help="seconds to wait for the analysis")
    ap.add_argument("--keep", action="store_true", help="keep the test workout instead of deleting it")
    args = ap.parse_args()

    api = Api(args.api)
    created_session = None
    created_sets: list[str] = []

    section(f"API at {api.base}")
    status, body = api.call("GET", "/health", auth=False)
    if not check(status == 200 and isinstance(body, dict) and body.get("database") == "up",
                 "GET /health: API up and database reachable", f"HTTP {status} {body if status else ''}".strip()):
        print("\nThe API is not reachable or not healthy; nothing else can be tested.")
        return 1
    status, _ = api.call("GET", "/sessions", auth=False)
    check(status == 401, "GET /sessions without a token is refused", f"HTTP {status}")

    section("Authentication")
    if args.token:
        api.token = args.token
    elif args.email and args.password:
        status, body = api.call("POST", "/auth/login", {"email": args.email, "password": "definitely-wrong-" + uuid.uuid4().hex[:6]}, auth=False)
        check(status == 401, "wrong password is rejected", f"HTTP {status}")
        status, body = api.call("POST", "/auth/login", {"email": args.email, "password": args.password}, auth=False)
        if check(status == 200 and isinstance(body, dict) and body.get("token"), "POST /auth/login", f"HTTP {status} {msg(body)}"):
            api.token = body["token"]
    else:
        print("  Give --token, or --email and --password (see --help).")
        return 2
    if not api.token:
        return 1
    status, me = api.call("GET", "/auth/me")
    if not check(status == 200, "GET /auth/me", f"HTTP {status} {msg(me)}"):
        print("\nThe token was not accepted (expired? signed out?). Get a fresh one and retry.")
        return 1
    print(f"  signed in as {me.get('displayName') or me.get('email')}")

    try:
        section("Exercise catalogue (FR-006)")
        status, exercises = api.call("GET", "/exercises")
        types = {e["type"] for e in exercises} if status == 200 else set()
        check({"PUSH_UP", "PULL_UP", "SQUAT", "DIP"} <= types, "GET /exercises has push-up, pull-up, squat and dip",
              f"{len(types)} exercises")
        exercise = next((e for e in exercises if e["type"] == args.exercise.upper()), None) if status == 200 else None
        if not check(exercise is not None, f"exercise {args.exercise} exists"):
            return 1

        section("Workout session (FR-005)")
        status, active = api.call("GET", "/sessions/active")
        if status == 200 and active:
            session = active
            print(f"  using your workout already in progress ({session['id']}); only the test's own sets are removed")
        else:
            status, session = api.call("POST", "/sessions", {"notes": "API smoke test"})
            if not check(status == 201, "POST /sessions starts a workout", f"HTTP {status} {msg(session)}"):
                return 1
            created_session = session["id"]
            status, body = api.call("POST", "/sessions", {"notes": "second"})
            check(status == 409, "a second active workout is refused (business rule)", f"HTTP {status} {msg(body)}")
            status, body = api.call("PATCH", f"/sessions/{created_session}/finish")
            check(status == 409, "an empty workout cannot be finished (business rule)", f"HTTP {status} {msg(body)}")
        sid = session["id"]

        section("Set logging and validation (FR-007..FR-009)")
        good = {"exerciseId": exercise["id"], "progression": exercise["progressions"][0], "reps": 8, "sets": 3,
                "weightKg": 0, "rpe": 7, "notes": "smoke test"}
        for name, change, expected in [
            ("negative reps", {"reps": -1}, 400),
            ("RPE 11", {"rpe": 11}, 400),
            ("unknown progression stage", {"progression": "Teleport"}, 400),
            ("unknown exercise", {"exerciseId": 999999}, 404),
        ]:
            status, body = api.call("POST", f"/sessions/{sid}/sets", {**good, **change})
            check(status == expected, f"rejects {name}", f"HTTP {status} {msg(body)}")
        status, s = api.call("POST", f"/sessions/{sid}/sets", good)
        if not check(status == 201, "POST /sessions/{id}/sets logs a set", f"HTTP {status} {msg(s)}"):
            return 1
        set_id = s["id"]
        created_sets.append(set_id)
        status, s = api.call("GET", f"/sets/{set_id}")
        check(status == 200 and s["reps"] == 8 and s["sets"] == 3, "GET /sets/{id} returns it", f"HTTP {status}")
        status, s = api.call("PATCH", f"/sets/{set_id}", {**good, "reps": 10})
        check(status == 200 and s["reps"] == 10, "PATCH /sets/{id} edits it", f"HTTP {status} {msg(s)}")
        status, body = api.call("GET", f"/sets/{uuid.uuid4()}")
        check(status == 404, "someone else's / unknown set id gives 404", f"HTTP {status}")

        if args.video:
            run_video(api, set_id, Path(args.video).expanduser(), args.timeout)

        section("History and progress (FR-021..FR-025)")
        status, page = api.call("GET", "/sessions?page=0&size=100")
        sessions = page["items"] if status == 200 else []
        check(status == 200 and any(x["id"] == sid for x in sessions), "GET /sessions lists the workout",
              f"{page['totalItems'] if status == 200 else '?'} sessions")
        status, _ = api.call("GET", "/sessions?size=500")
        check(status == 400, "rejects a page size over 100", f"HTTP {status}")
        status, prog = api.call("GET", "/progress?range=all")
        check(status == 200 and prog["totals"]["volume"] > 0, "GET /progress?range=all has volume",
              f"totals {prog.get('totals') if status == 200 else msg(prog)}")
        status, body = api.call("GET", "/progress?range=12")
        check(status == 400, "rejects an unknown progress range", f"HTTP {status}")
        status, body = api.call("GET", "/sets?hasVideo=true")
        check(status == 200, "GET /sets?hasVideo=true (Compare list)", f"{len(body) if status == 200 else msg(body)} sets")
    finally:
        cleanup(api, args, created_session, created_sets)

    passed = sum(ok for ok, _ in results)
    print(f"\n{passed}/{len(results)} checks passed.")
    return 0 if passed == len(results) else 1


def run_video(api: Api, set_id: str, path: Path, timeout: int) -> None:
    section(f"Video upload and pose analysis (FR-011..FR-020): {path.name}")
    if not check(path.is_file(), "video file exists", str(path)):
        return
    ctype = VIDEO_TYPES.get(path.suffix.lower()) or mimetypes.guess_type(path.name)[0]
    size = path.stat().st_size
    base = f"/sets/{set_id}/video"

    status, body = api.call("POST", base + "/upload-url", {"contentType": "text/plain", "sizeBytes": 10})
    check(status == 400, "rejects a non-video file type", f"HTTP {status} {msg(body)}")
    status, body = api.call("POST", base + "/upload-url", {"contentType": "video/mp4", "sizeBytes": 0})
    check(status == 400, "rejects an empty file", f"HTTP {status} {msg(body)}")

    status, ticket = api.call("POST", base + "/upload-url", {"fileName": path.name, "contentType": ctype, "sizeBytes": size})
    if not check(status == 200, "POST upload-url returns a presigned PUT", f"HTTP {status} {msg(ticket)}"):
        return
    storage = "S3" if "amazonaws.com" in ticket["uploadUrl"] or "X-Amz-" in ticket["uploadUrl"] else "local storage"
    started = time.time()
    status, body = api.call("PUT", "", raw=path.read_bytes(), headers=ticket["headers"], url=ticket["uploadUrl"])
    if not check(status == 200, f"PUT the clip straight to {storage}", f"HTTP {status} {size / 1e6:.1f} MB "
                                                                       f"in {time.time() - started:.1f}s"):
        return
    status, video = api.call("POST", base + "/confirm", {"key": ticket["key"], "fileName": path.name})
    if not check(status == 202, "POST confirm links it and starts the analysis", f"HTTP {status} {msg(video)}"):
        return

    print(f"  waiting for the analysis (up to {timeout}s)...", flush=True)
    started = time.time()
    video = None
    while time.time() - started < timeout:
        status, s = api.call("GET", f"/sets/{set_id}")
        video = s.get("video") if status == 200 else None
        if video and video["status"] in ("COMPLETED", "FAILED"):
            break
        time.sleep(3)
    took = time.time() - started
    if not check(video is not None and video["status"] in ("COMPLETED", "FAILED"),
                 "analysis finished", f"{video['status'] if video else 'no video'} after {took:.0f}s"):
        return
    a = video.get("analysis") or {}
    if video["status"] == "FAILED":
        reason = a.get("failureReason")
        check(reason != "SERVICE_UNAVAILABLE", "pose service reachable",
              "analysis offline: is the pose service running?" if reason == "SERVICE_UNAVAILABLE" else reason)
        print(f"  result: FAILED ({reason}): {a.get('summary')}")
    else:
        frames = (a.get("track") or {}).get("frames") or []
        with_person = sum(1 for f in frames if f.get("k"))
        check(bool(frames), "skeleton track returned", f"{with_person}/{len(frames)} frames with a person")
        held = a.get("holdSeconds")
        print(f"  exercise: {a.get('exercise')} (detected {a.get('detectedExercise')}, "
              f"confidence {a.get('detectionConfidence')})")
        print(f"  result:   {a.get('overall')}, " + (f"held {held:.1f}s" if held is not None else
                                                       f"{a.get('repsDetected')} reps (+{a.get('partialReps', 0)} partial)"))
        print(f"  summary:  {a.get('summary')}")
        for item in a.get("items", []):
            print(f"    {item.get('type'):<8} {item.get('t', ''):>5}  {item.get('text')}")

    status, _ = api.call("GET", "", url=video["url"], headers={"Range": "bytes=0-1023"})
    check(status in (200, 206), "presigned playback URL serves the clip", f"HTTP {status}")


def cleanup(api: Api, args, created_session: str | None, created_sets: list[str]) -> None:
    section("Clean-up")
    if args.keep:
        if created_session:
            status, body = api.call("PATCH", f"/sessions/{created_session}/finish")
            check(status == 200, "kept the workout and finished it", f"HTTP {status} {msg(body)}")
        if created_sets:
            print(f"  open it in the web app: {args.web.rstrip('/')}/sets/{created_sets[0]}")
        return
    for set_id in created_sets:
        status, _ = api.call("DELETE", f"/sets/{set_id}")
        check(status == 204, "DELETE /sets/{id}", f"HTTP {status}")
    if created_session:
        status, _ = api.call("DELETE", f"/sessions/{created_session}")
        check(status == 204, "DELETE /sessions/{id} (and its sets, videos)", f"HTTP {status}")
    if created_sets:
        status, _ = api.call("GET", f"/sets/{created_sets[0]}")
        check(status == 404, "deleted set is gone", f"HTTP {status}")


if __name__ == "__main__":
    sys.exit(main())
