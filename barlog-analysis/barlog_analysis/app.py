"""BarLog pose-analysis microservice (SRS FR-015..FR-020).

POST /analyze {"videoUrl": "https://...", "exercise": "AUTO" | "PUSH_UP" | ..., "hint": "PUSH_UP"}
-> detected exercise, rep count / hold time, form feedback and a skeleton track for playback.
The Spring Boot API calls this asynchronously after a video upload, passing a short-lived presigned URL to the
clip in S3; failures here never break workout logging.
"""
from __future__ import annotations

import hmac
import logging
import os
import threading
import time
from contextlib import asynccontextmanager
from typing import Optional

from fastapi import Depends, FastAPI, Header, HTTPException
from pydantic import BaseModel

from . import fetch, pose
from .detect import detect
from .rules import SUPPORTED, analyze

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
log = logging.getLogger("barlog.analysis")

# One clip at a time: a YOLO model must not be shared across threads, and on a 2-vCPU host running clips one after
# another is as fast overall as running them side by side.
_model_lock = threading.Lock()


@asynccontextmanager
async def lifespan(_app):
    if not os.getenv("ANALYSIS_API_KEY"):
        log.warning("ANALYSIS_API_KEY is not set: /analyze is open to anyone who can reach this service.")
    if os.getenv("PRELOAD_MODEL") == "1":   # set in the Docker image so the first analysis is not slowed down
        pose.model()
        log.info("Pose model %s loaded.", pose.MODEL_NAME)
    yield


app = FastAPI(title="BarLog pose analysis", version="0.3.0", lifespan=lifespan)


def require_api_key(x_api_key: Optional[str] = Header(default=None)):
    """Only the BarLog API may call /analyze when ANALYSIS_API_KEY is set (it is, when deployed)."""
    expected = os.getenv("ANALYSIS_API_KEY", "")
    if expected and not hmac.compare_digest((x_api_key or "").encode(), expected.encode()):
        raise HTTPException(401, "Missing or invalid API key.")


class AnalyzeRequest(BaseModel):
    videoUrl: str
    exercise: str = "AUTO"
    hint: Optional[str] = None


@app.get("/health")
def health():
    return {"status": "ok", "model": pose.MODEL_NAME, "exercises": SUPPORTED}


def track(frames, size) -> dict:
    """Compact keypoint track for drawing the skeleton over the video (ints, 2 decimals for time)."""
    return {"width": size[0], "height": size[1],
            "frames": [{"t": round(f.t, 2),
                        "k": None if f.kpts is None else [[round(x), round(y), round(c, 2)] for x, y, c in f.kpts]}
                       for f in frames]}


@app.post("/analyze", dependencies=[Depends(require_api_key)])
def analyze_video(req: AnalyzeRequest):
    wanted = req.exercise.upper()
    if wanted != "AUTO" and wanted not in SUPPORTED:
        raise HTTPException(400, f"Unsupported exercise '{req.exercise}'.")
    started = time.time()
    try:
        path = fetch.download(req.videoUrl)
    except fetch.DownloadError as e:
        # Storage problem, not the user's video: 502 lets the API mark it SERVICE_UNAVAILABLE with a retry.
        log.warning("Download failed: %s", e)
        raise HTTPException(502, str(e))
    try:
        with _model_lock:
            frames, fps, brightness, size = pose.extract(path)
    except ValueError as e:
        return {"status": "FAILED", "failureReason": "DETECTION_FAILED", "overall": "FAILED", "repsDetected": 0,
                "partialReps": 0, "holdSeconds": None, "summary": str(e), "items": [], "repEvents": [], "metrics": {}}
    finally:
        os.unlink(path)

    detected, confidence, features = detect(frames)
    if wanted == "AUTO":
        exercise = detected if detected and confidence >= 0.5 else (req.hint or detected or "PUSH_UP")
    else:
        exercise = wanted
    result = analyze(frames, exercise, brightness)
    result.update(exercise=exercise, detectedExercise=detected, detectionConfidence=round(confidence, 2),
                  track=track(frames, size))
    result["metrics"].update(videoFps=round(fps, 2), brightness=round(brightness, 1), detection=features,
                             seconds=round(time.time() - started, 2), model=pose.MODEL_NAME)
    log.info("Analyzed clip as %s (detected %s @ %.2f) in %.1fs: %s", exercise, detected, confidence,
             result["metrics"]["seconds"], result["summary"])
    return result
