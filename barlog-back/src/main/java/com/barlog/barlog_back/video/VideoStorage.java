package com.barlog.barlog_back.video;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Private object storage for set videos. Clients never stream video bytes through the API: they upload with a
 * presigned PUT URL and play back with a presigned GET URL (FR-013, NFR-006).
 * <p>
 * {@link S3VideoStorage} is the real AWS S3 bucket; {@link LocalVideoStorage} mimics the same presigned-URL flow
 * on the API server's disk for local development and tests.
 */
public interface VideoStorage {

    /** Presigned PUT URL valid for this exact content type and size. {@code headers} must be sent with the PUT. */
    PresignedUpload presignUpload(String key, String contentType, long sizeBytes, Duration ttl);

    /** Presigned GET URL for playback (owner only) or for the analysis service. */
    String presignDownload(String key, Duration ttl);

    /** What is stored under {@code key}, or empty when nothing was uploaded there (NFR-016). */
    Optional<StoredObject> head(String key);

    void delete(String key);

    /** Every object whose key starts with {@code prefix}, used to find uploads no video record points to. */
    List<StoredFile> list(String prefix);

    /** Bucket name recorded with each video (FR-014); "local" for disk storage. */
    String bucket();

    record PresignedUpload(String url, Map<String, String> headers, Instant expiresAt) {}

    record StoredObject(long sizeBytes, String contentType) {}

    record StoredFile(String key, Instant lastModified) {}
}
