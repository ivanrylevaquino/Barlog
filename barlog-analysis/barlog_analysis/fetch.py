"""Download a clip from a presigned URL into a temporary file.

The Spring Boot API sends a short-lived presigned GET URL (S3 in deployment, the API's own signed URL in local
development), so this service never holds storage credentials.
"""
from __future__ import annotations

import os
import tempfile
from urllib.parse import urlparse

import httpx

MAX_BYTES = int(float(os.getenv("ANALYSIS_MAX_MB", "150")) * 1024 * 1024)
TIMEOUT_SECONDS = float(os.getenv("ANALYSIS_DOWNLOAD_TIMEOUT", "120"))
VIDEO_SUFFIXES = (".mp4", ".mov", ".webm")


class DownloadError(Exception):
    """The clip could not be fetched (storage unreachable, link expired, too large...)."""


def download(url: str, max_bytes: int = MAX_BYTES) -> str:
    """Stream the video at ``url`` to a temp file and return its path. The caller deletes the file."""
    parsed = urlparse(url)
    if parsed.scheme not in ("http", "https") or not parsed.netloc:
        raise DownloadError("Only http(s) video URLs are supported.")
    suffix = os.path.splitext(parsed.path)[1].lower()
    fd, path = tempfile.mkstemp(prefix="barlog-", suffix=suffix if suffix in VIDEO_SUFFIXES else ".mp4")
    try:
        size = 0
        with os.fdopen(fd, "wb") as out, httpx.stream("GET", url, timeout=TIMEOUT_SECONDS) as res:
            if res.status_code != 200:
                raise DownloadError(f"Could not download the video (HTTP {res.status_code}).")
            for chunk in res.iter_bytes(1 << 16):
                size += len(chunk)
                if size > max_bytes:
                    raise DownloadError("The video is larger than the analysis limit.")
                out.write(chunk)
        if size == 0:
            raise DownloadError("The downloaded video is empty.")
        return path
    except httpx.HTTPError as e:
        _remove(path)
        raise DownloadError(f"Could not download the video: {e}") from e
    except BaseException:
        _remove(path)
        raise


def _remove(path: str) -> None:
    try:
        os.unlink(path)
    except OSError:
        pass
