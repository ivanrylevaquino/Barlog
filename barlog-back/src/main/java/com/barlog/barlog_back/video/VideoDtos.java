package com.barlog.barlog_back.video;

import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.Map;

/** Request and response bodies for the presigned video upload flow (FR-011..FR-014). */
public final class VideoDtos {

    private VideoDtos() {}

    /** POST /api/sets/{id}/video/upload-url: what the browser is about to upload (validated before signing). */
    public record UploadUrlRequest(
            @Size(max = 255, message = "File name must be 255 characters or fewer.")
            String fileName,

            @NotBlank(message = "Use an MP4, MOV or WebM video.")
            String contentType,

            @NotNull(message = "File size is required.")
            Long sizeBytes) {}

    /** The presigned PUT the browser sends the file to, plus the key to confirm afterwards. */
    public record UploadTicket(String key, String uploadUrl, Map<String, String> headers, Instant expiresAt) {}

    /** POST /api/sets/{id}/video/confirm: sent after the PUT to storage succeeded. */
    public record ConfirmUploadRequest(
            @NotBlank(message = "Upload key is required.")
            @Size(max = 200, message = "Upload key is too long.")
            String key,

            @Size(max = 255, message = "File name must be 255 characters or fewer.")
            String fileName,

            @PositiveOrZero(message = "Duration cannot be negative.")
            @Max(value = 3600, message = "Video cannot be longer than an hour.")
            Double durationSeconds) {}
}
