package com.barlog.barlog_back.video;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Deletes uploaded videos that no video record points to (NFR-016), e.g. a clip uploaded with a presigned URL
 * whose upload was never confirmed because the tab was closed. Runs in the app, not as a bucket lifecycle rule,
 * so it works the same on AWS S3, Supabase Storage or any other S3-compatible store.
 * <p>
 * Only objects older than {@code min-age-hours} are touched, well past the 15-minute upload window, so an upload
 * that is about to be confirmed is never removed.
 */
@Service
@ConditionalOnProperty(name = "barlog.storage.cleanup.enabled", havingValue = "true", matchIfMissing = true)
public class OrphanVideoCleanup {

    private static final Logger log = LoggerFactory.getLogger(OrphanVideoCleanup.class);
    static final String PREFIX = "videos/";
    private static final int LOOKUP_BATCH = 500;

    private final VideoStorage storage;
    private final VideoClipRepository videos;
    private final Duration minAge;
    private final Clock clock;

    @Autowired
    public OrphanVideoCleanup(VideoStorage storage, VideoClipRepository videos,
                              @Value("${barlog.storage.cleanup.min-age-hours:24}") long minAgeHours) {
        this(storage, videos, Duration.ofHours(minAgeHours), Clock.systemUTC());
    }

    OrphanVideoCleanup(VideoStorage storage, VideoClipRepository videos, Duration minAge, Clock clock) {
        if (minAge.compareTo(VideoService.UPLOAD_TTL.multipliedBy(2)) < 0) {
            throw new IllegalStateException("barlog.storage.cleanup.min-age-hours is too short: uploads in progress could be deleted.");
        }
        this.storage = storage;
        this.videos = videos;
        this.minAge = minAge;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "${barlog.storage.cleanup.initial-delay-ms:600000}",
               fixedDelayString = "${barlog.storage.cleanup.interval-ms:21600000}")
    public void scheduledRun() {
        try {
            int deleted = run();
            if (deleted > 0) log.info("Deleted {} orphaned video upload(s) from {}", deleted, storage.bucket());
        } catch (Exception e) {
            // Storage down or misconfigured: try again next run, never affect requests
            log.warn("Orphaned video cleanup skipped: {}", e.getMessage());
        }
    }

    /** Deletes old objects without a video record and returns how many were deleted. */
    int run() {
        Instant cutoff = clock.instant().minus(minAge);
        List<String> old = storage.list(PREFIX).stream()
                .filter(f -> f.lastModified().isBefore(cutoff))
                .map(VideoStorage.StoredFile::key)
                .toList();

        int deleted = 0;
        for (int i = 0; i < old.size(); i += LOOKUP_BATCH) {
            List<String> batch = old.subList(i, Math.min(i + LOOKUP_BATCH, old.size()));
            Set<String> referenced = new HashSet<>(videos.findStorageKeysIn(batch));
            List<String> orphans = new ArrayList<>();
            for (String key : batch) if (!referenced.contains(key)) orphans.add(key);
            for (String key : orphans) {
                storage.delete(key);
                deleted++;
            }
        }
        return deleted;
    }
}
