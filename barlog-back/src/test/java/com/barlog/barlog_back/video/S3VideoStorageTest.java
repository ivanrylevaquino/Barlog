package com.barlog.barlog_back.video;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Presigning is done locally with the access key, so these checks run offline against fake credentials. */
class S3VideoStorageTest {

    private final S3VideoStorage s3 = new S3VideoStorage("barlog-test-bucket", "ap-southeast-1",
            "AKIAEXAMPLEEXAMPLE00", "example-secret-key-example-secret-key00", "");

    @Test
    void uploadUrlIsBoundToTypeAndSizeAndExpiresIn15Minutes() {
        VideoStorage.PresignedUpload p = s3.presignUpload("videos/u/s/clip.mp4", "video/mp4", 1234, Duration.ofMinutes(15));
        URI url = URI.create(p.url());
        assertTrue(url.getHost().startsWith("barlog-test-bucket.s3."), url.getHost());
        assertEquals("/videos/u/s/clip.mp4", url.getPath());
        assertTrue(p.url().contains("X-Amz-Expires=900"));
        String signed = url.getQuery().replaceAll(".*X-Amz-SignedHeaders=([^&]*).*", "$1");
        assertTrue(signed.contains("content-type"), signed);
        assertTrue(signed.contains("content-length"), signed);
        assertTrue(p.expiresAt().isAfter(Instant.now().plusSeconds(890)));

        // the browser sends Content-Type itself; Host and Content-Length are not settable from JS
        assertEquals("video/mp4", p.headers().get("Content-Type"));
        assertFalse(p.headers().keySet().stream().anyMatch(h -> h.equalsIgnoreCase("host") || h.equalsIgnoreCase("content-length")));
    }

    @Test
    void downloadUrlIsPrivateAndShortLived() {
        String url = s3.presignDownload("videos/u/s/clip.mp4", Duration.ofMinutes(15));
        assertTrue(url.contains("X-Amz-Signature="));
        assertTrue(url.contains("X-Amz-Expires=900"));   // NFR-006
    }

    @Test
    void browserHeadersDropHostAndContentLength() {
        Map<String, String> h = S3VideoStorage.browserHeaders(Map.of(
                "host", List.of("b.s3.amazonaws.com"), "content-length", List.of("5"), "content-type", List.of("video/webm")));
        assertEquals(Map.of("Content-Type", "video/webm"), h);
    }

    @Test
    void missingBucketFailsFast() {
        assertThrows(IllegalStateException.class, () -> new S3VideoStorage(" ", "ap-southeast-1", "", "", ""));
    }

    /** A server that accepts the connection and then never answers, like a hung S3 endpoint. */
    @Test
    void slowStorage_timesOutWith503InsteadOfHanging() throws Exception {
        try (java.net.ServerSocket silent = new java.net.ServerSocket(0)) {
            Thread accept = new Thread(() -> { try { while (true) silent.accept(); } catch (Exception ignored) { } });
            accept.setDaemon(true);
            accept.start();
            S3VideoStorage slow = new S3VideoStorage("barlog-test-bucket", "ap-southeast-1", "AKIAEXAMPLEEXAMPLE00",
                    "example-secret-key-example-secret-key00", "http://127.0.0.1:" + silent.getLocalPort(), 500, 1000);
            long start = System.nanoTime();
            var ex = assertThrows(com.barlog.barlog_back.shared.ServiceUnavailableException.class, () -> slow.head("videos/u/s/clip.mp4"));
            long ms = (System.nanoTime() - start) / 1_000_000;
            assertEquals("Video storage is unavailable right now. Try again in a minute.", ex.getMessage());
            assertTrue(ms < 5000, "gave up after " + ms + " ms");
        }
    }

    @Test
    void unreachableStorage_returnsServiceUnavailable() {
        S3VideoStorage down = new S3VideoStorage("barlog-test-bucket", "ap-southeast-1", "AKIAEXAMPLEEXAMPLE00",
                "example-secret-key-example-secret-key00", "http://127.0.0.1:1", 500, 1000);
        assertThrows(com.barlog.barlog_back.shared.ServiceUnavailableException.class, () -> down.head("videos/u/s/clip.mp4"));
    }
}
