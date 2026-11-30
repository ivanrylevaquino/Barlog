package com.barlog.barlog_back.video;

import com.barlog.barlog_back.shared.ResourceNotFoundException;
import com.barlog.barlog_back.workout.ExerciseSet;
import com.barlog.barlog_back.workout.ExerciseSetRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

/** Presigned upload, storage and analysis bookkeeping for set videos (FR-011..FR-015, FR-018..FR-020). */
@Service
public class VideoService {

    private static final Logger log = LoggerFactory.getLogger(VideoService.class);
    static final Map<String, String> TYPES = Map.of("video/mp4", "mp4", "video/quicktime", "mov", "video/webm", "webm");
    static final Duration UPLOAD_TTL = Duration.ofMinutes(15);
    static final Duration PLAYBACK_TTL = Duration.ofMinutes(15);   // NFR-006
    static final Duration ANALYSIS_TTL = Duration.ofMinutes(30);
    private static final Pattern KEY = Pattern.compile(
            "videos/[0-9a-f-]{36}/[0-9a-f-]{36}/[0-9a-f-]{36}\\.(mp4|mov|webm)");

    private final VideoClipRepository videos;
    private final ExerciseSetRepository sets;
    private final VideoStorage storage;
    private final ObjectMapper json;
    private final long maxBytes;

    public VideoService(VideoClipRepository videos, ExerciseSetRepository sets, VideoStorage storage,
                        ObjectMapper json,
                        @Value("${barlog.video.max-mb:100}") long maxMb) {
        this.videos = videos;
        this.sets = sets;
        this.storage = storage;
        this.json = json;
        this.maxBytes = maxMb * 1024 * 1024;
    }

    /** What the API returns as {@code set.video}. {@code url} is a presigned GET valid for 15 minutes. */
    public record VideoDto(UUID id, String url, VideoStatus status, JsonNode analysis, String fileName,
                           Double durationSeconds) {}

    /** Input the analysis runner needs: a presigned GET the analysis service downloads the clip from. */
    public record AnalysisJob(UUID videoId, String videoUrl, String exercise) {}

    // ── Upload: presigned PUT, then confirm (FR-012..FR-014, NFR-016) ────

    /** Validates the file the browser is about to send and returns a presigned PUT for it. */
    public VideoDtos.UploadTicket requestUpload(UUID userId, UUID setId, VideoDtos.UploadUrlRequest req) {
        ownedSet(userId, setId);
        String ext = checkFile(req.contentType(), req.sizeBytes());
        String key = keyPrefix(userId, setId) + UUID.randomUUID() + "." + ext;
        VideoStorage.PresignedUpload p = storage.presignUpload(key, req.contentType(), req.sizeBytes(), UPLOAD_TTL);
        return new VideoDtos.UploadTicket(key, p.url(), p.headers(), p.expiresAt());
    }

    /** Result of a confirm: {@code created} is false when the same upload was already confirmed (client retry). */
    public record Confirmed(VideoClip clip, boolean created) {}

    /**
     * Links an uploaded object to the set once storage confirms it exists (NFR-016: the record only becomes
     * UPLOADED after the object is really there). Replaces the set's previous video, if any.
     */
    @Transactional
    public Confirmed confirmUpload(UUID userId, UUID setId, VideoDtos.ConfirmUploadRequest req) {
        ExerciseSet set = ownedSet(userId, setId);
        String key = req.key();
        if (!key.startsWith(keyPrefix(userId, setId)) || !KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("That upload does not belong to this set.");
        }
        Optional<VideoClip> previous = videos.findBySet_SetId(setId);
        if (previous.isPresent() && previous.get().getStorageKey().equals(key)) {
            return new Confirmed(previous.get(), false);
        }
        VideoStorage.StoredObject obj = storage.head(key).orElseThrow(() ->
                new IllegalArgumentException("We could not find the uploaded video. Try uploading it again."));
        String contentType = contentTypeOf(key);
        try {
            checkFile(contentType, obj.sizeBytes());
        } catch (IllegalArgumentException e) {
            storage.delete(key);
            throw e;
        }

        previous.ifPresent(old -> {   // one video per set: replace
            storage.delete(old.getStorageKey());
            videos.delete(old);
            videos.flush();
        });

        VideoClip clip = new VideoClip();
        clip.setSet(set);
        clip.setStorageKey(key);
        clip.setStorageBucket(storage.bucket());
        clip.setOriginalName(req.fileName() == null || req.fileName().isBlank() ? null : req.fileName().strip());
        clip.setContentType(contentType);
        clip.setSizeBytes(obj.sizeBytes());
        clip.setDurationSeconds(req.durationSeconds());
        clip.setStatus(VideoStatus.UPLOADED);
        return new Confirmed(videos.saveAndFlush(clip), true);
    }

    private ExerciseSet ownedSet(UUID userId, UUID setId) {
        return sets.findBySetIdAndSession_User_UserId(setId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Set not found."));
    }

    /** FR-012 on the server side too: type and size are checked before signing and again after upload. */
    private String checkFile(String contentType, Long sizeBytes) {
        String ext = contentType == null ? null : TYPES.get(contentType.toLowerCase());
        if (ext == null) throw new IllegalArgumentException("Use an MP4, MOV or WebM video.");
        if (sizeBytes == null || sizeBytes <= 0) throw new IllegalArgumentException("That file is empty.");
        if (sizeBytes > maxBytes) {
            throw new IllegalArgumentException("Video is over " + (maxBytes / 1024 / 1024) + " MB. Trim it and try again.");
        }
        return ext;
    }

    /** Content type for a stored key, from its extension (the extension was derived from the signed type). */
    static String contentTypeOf(String key) {
        String ext = key.substring(key.lastIndexOf('.') + 1).toLowerCase();
        return TYPES.entrySet().stream().filter(e -> e.getValue().equals(ext))
                .map(Map.Entry::getKey).findFirst().orElse("application/octet-stream");
    }

    static String keyPrefix(UUID userId, UUID setId) {
        return "videos/" + userId + "/" + setId + "/";
    }

    @Transactional
    public UUID markForReanalysis(UUID userId, UUID videoId) {
        VideoClip clip = videos.findByVideoIdAndSet_Session_User_UserId(videoId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Video not found."));
        clip.setStatus(VideoStatus.PROCESSING);
        clip.setFailureReason(null);
        clip.setAnalysisJson(null);
        return clip.getVideoId();
    }

    // ── Analysis bookkeeping ────────────────────────────────────────────

    /** Marks the video PROCESSING and returns what the analysis service needs (FR-015). */
    @Transactional
    public Optional<AnalysisJob> startJob(UUID videoId) {
        return videos.findById(videoId).map(c -> {
            c.setStatus(VideoStatus.PROCESSING);
            return new AnalysisJob(c.getVideoId(), storage.presignDownload(c.getStorageKey(), ANALYSIS_TTL),
                    c.getSet().getExercise().getType().name());
        });
    }

    @Transactional
    public void recordResult(UUID videoId, String resultJson) {
        videos.findById(videoId).ifPresent(c -> {
            try {
                JsonNode r = json.readTree(resultJson);
                boolean ok = "COMPLETED".equals(r.path("status").asText());
                c.setStatus(ok ? VideoStatus.COMPLETED : VideoStatus.FAILED);
                c.setFailureReason(ok ? null : r.path("failureReason").asText("DETECTION_FAILED"));
                c.setRepsDetected(r.hasNonNull("repsDetected") ? r.get("repsDetected").asInt() : null);
                c.setHoldSeconds(r.hasNonNull("holdSeconds") ? r.get("holdSeconds").asDouble() : null);
                c.setAnalysisJson(resultJson);
            } catch (Exception e) {
                log.warn("Unreadable analysis result for video {}: {}", videoId, e.getMessage());
                fail(c, "DETECTION_FAILED", "The analysis returned an unreadable result.");
            }
            c.setAnalyzedAt(Instant.now());
        });
    }

    /** NFR-010: analysis problems never touch the set itself; the video is kept and tagged. */
    @Transactional
    public void recordServiceFailure(UUID videoId, String reason) {
        videos.findById(videoId).ifPresent(c -> {
            fail(c, "SERVICE_UNAVAILABLE",
                    "Form analysis is offline right now. Your video is saved; try analyzing it again later.");
            c.setAnalyzedAt(Instant.now());
            log.warn("Analysis service failed for video {}: {}", videoId, reason);
        });
    }

    private void fail(VideoClip c, String reason, String summary) {
        ObjectNode n = json.createObjectNode();
        n.put("status", "FAILED").put("overall", "FAILED").put("failureReason", reason).put("summary", summary)
                .put("repsDetected", 0).putArray("items");
        c.setStatus(VideoStatus.FAILED);
        c.setFailureReason(reason);
        c.setAnalysisJson(n.toString());
    }

    // ── Reading ─────────────────────────────────────────────────────────

    /** Lightweight DTOs for list views: the per-frame skeleton track is left out. */
    @Transactional(readOnly = true)
    public Map<UUID, VideoDto> dtosForUser(UUID userId) {
        Map<UUID, VideoDto> out = new HashMap<>();
        for (VideoClip c : videos.findBySet_Session_User_UserId(userId)) out.put(c.getSet().getSetId(), toDto(c, false));
        return out;
    }

    @Transactional(readOnly = true)
    public VideoDto dtoForSet(UUID setId) {
        return videos.findBySet_SetId(setId).map(this::toDto).orElse(null);
    }

    VideoDto toDto(VideoClip c) {
        return toDto(c, true);
    }

    VideoDto toDto(VideoClip c, boolean withTrack) {
        JsonNode analysis = null;
        if (c.getAnalysisJson() != null) {
            try { analysis = json.readTree(c.getAnalysisJson()); } catch (Exception ignored) { }
        }
        if (!withTrack && analysis instanceof ObjectNode o) o.remove("track");
        return new VideoDto(c.getVideoId(), storage.presignDownload(c.getStorageKey(), PLAYBACK_TTL), c.getStatus(),
                analysis, c.getOriginalName(), c.getDurationSeconds());
    }

    // ── Clean-up when sets or sessions are deleted ──────────────────────

    @Transactional
    public void deleteForSets(Collection<UUID> setIds) {
        if (setIds.isEmpty()) return;
        for (VideoClip c : videos.findBySet_SetIdIn(setIds)) {
            storage.delete(c.getStorageKey());
            videos.delete(c);
        }
        videos.flush();
    }
}
