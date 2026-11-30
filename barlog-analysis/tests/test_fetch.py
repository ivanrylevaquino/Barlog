"""Download-from-URL tests against a throwaway local HTTP server (no model, no network)."""
import os
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import pytest
from fastapi.testclient import TestClient

from barlog_analysis import app as app_module
from barlog_analysis import fetch
from barlog_analysis.rules import Frame

CLIP = b"\x00\x00\x00\x18ftypmp42" + b"\x00" * 4096


class _Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path.startswith("/clip.mp4"):
            self.send_response(200)
            self.send_header("Content-Length", str(len(CLIP)))
            self.end_headers()
            self.wfile.write(CLIP)
        elif self.path.startswith("/empty.mp4"):
            self.send_response(200)
            self.send_header("Content-Length", "0")
            self.end_headers()
        else:
            self.send_response(403)   # what S3 answers for an expired or tampered presigned URL
            self.end_headers()

    def log_message(self, *args):
        pass


@pytest.fixture(scope="module")
def server():
    httpd = ThreadingHTTPServer(("127.0.0.1", 0), _Handler)
    threading.Thread(target=httpd.serve_forever, daemon=True).start()
    yield f"http://127.0.0.1:{httpd.server_address[1]}"
    httpd.shutdown()


def test_downloads_to_a_temp_file_with_the_video_extension(server):
    path = fetch.download(server + "/clip.mp4?X-Amz-Signature=abc")
    try:
        assert path.endswith(".mp4")
        with open(path, "rb") as f:
            assert f.read() == CLIP
    finally:
        os.unlink(path)


@pytest.mark.parametrize("url, message", [
    ("file:///etc/passwd", r"http\(s\)"),
    ("ftp://example.com/clip.mp4", r"http\(s\)"),
    ("not a url", r"http\(s\)"),
])
def test_rejects_non_http_urls(url, message):
    with pytest.raises(fetch.DownloadError, match=message):
        fetch.download(url)


def test_expired_link_empty_file_and_size_limit(server):
    with pytest.raises(fetch.DownloadError, match="HTTP 403"):
        fetch.download(server + "/expired.mp4")
    with pytest.raises(fetch.DownloadError, match="empty"):
        fetch.download(server + "/empty.mp4")
    with pytest.raises(fetch.DownloadError, match="larger"):
        fetch.download(server + "/clip.mp4", max_bytes=100)


def test_unreachable_storage(tmp_path):
    with pytest.raises(fetch.DownloadError, match="Could not download"):
        fetch.download("http://127.0.0.1:9/clip.mp4")


def test_analyze_endpoint_reads_the_presigned_url_and_cleans_up(server, monkeypatch):
    seen = {}

    def fake_extract(path):
        seen["path"] = path
        with open(path, "rb") as f:
            seen["bytes"] = f.read()
        return [Frame(t=i / 12, kpts=None) for i in range(6)], 30.0, 120.0, (640, 480)

    monkeypatch.setattr(app_module.pose, "extract", fake_extract)
    client = TestClient(app_module.app)

    res = client.post("/analyze", json={"videoUrl": server + "/clip.mp4", "exercise": "PUSH_UP"})
    assert res.status_code == 200
    assert seen["bytes"] == CLIP
    assert not os.path.exists(seen["path"])          # temp file removed
    assert res.json()["status"] == "FAILED"            # nobody in frame -> handled failure, not a crash
    assert res.json()["track"]["width"] == 640

    # storage problems are a 502 so the API offers "Analyze again"
    assert client.post("/analyze", json={"videoUrl": server + "/expired.mp4"}).status_code == 502
    assert client.post("/analyze", json={"videoUrl": server + "/clip.mp4", "exercise": "BURPEE"}).status_code == 400
    assert client.post("/analyze", json={"exercise": "PUSH_UP"}).status_code == 422


def test_api_key_is_required_when_configured(server, monkeypatch):
    monkeypatch.setattr(app_module.pose, "extract", lambda path: ([Frame(t=0, kpts=None)] * 6, 30.0, 120.0, (640, 480)))
    monkeypatch.setenv("ANALYSIS_API_KEY", "test-key-0123456789")
    client = TestClient(app_module.app)
    body = {"videoUrl": server + "/clip.mp4"}

    assert client.post("/analyze", json=body).status_code == 401
    assert client.post("/analyze", json=body, headers={"X-Api-Key": "wrong"}).status_code == 401
    assert client.post("/analyze", json=body, headers={"X-Api-Key": "test-key-0123456789"}).status_code == 200
    assert client.get("/health").status_code == 200   # the uptime pinger needs no key
