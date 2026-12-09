package com.barlog.barlog_back.video;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.*;

class OrphanVideoCleanupTest {

    private static final Instant NOW = Instant.parse("2026-12-09T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @TempDir
    Path dir;

    private LocalVideoStorage storageWith(String... keysAndAgesHours) throws Exception {
        LocalVideoStorage storage = new LocalVideoStorage(dir.toString(), null, "http://localhost:8080");
        for (int i = 0; i < keysAndAgesHours.length; i += 2) {
            Path f = dir.resolve(keysAndAgesHours[i]);
            Files.createDirectories(f.getParent());
            Files.writeString(f, "video");
            long hours = Long.parseLong(keysAndAgesHours[i + 1]);
            Files.setLastModifiedTime(f, FileTime.from(NOW.minus(Duration.ofHours(hours))));
        }
        return storage;
    }

    @SuppressWarnings("unchecked")
    private static VideoClipRepository referencing(String... keys) {
        VideoClipRepository repo = mock(VideoClipRepository.class);
        when(repo.findStorageKeysIn(anyCollection())).thenAnswer(inv ->
                ((Collection<String>) inv.getArgument(0)).stream().filter(List.of(keys)::contains).toList());
        return repo;
    }

    @Test
    void deletesOnlyOldUploadsWithoutAVideoRecord() throws Exception {
        String kept = "videos/u/s/kept.mp4", orphan = "videos/u/s/orphan.mp4", fresh = "videos/u/s/fresh.mp4",
                other = "exports/old.csv";
        LocalVideoStorage storage = storageWith(kept, "48", orphan, "48", fresh, "1", other, "48");

        int deleted = new OrphanVideoCleanup(storage, referencing(kept), Duration.ofHours(24), CLOCK).run();

        assertEquals(1, deleted);
        assertFalse(Files.exists(dir.resolve(orphan)));
        assertTrue(Files.exists(dir.resolve(kept)), "a video record still points to it");
        assertTrue(Files.exists(dir.resolve(fresh)), "may be an upload that is about to be confirmed");
        assertTrue(Files.exists(dir.resolve(other)), "outside the videos/ prefix");
    }

    @Test
    void emptyStorageDoesNothing() throws Exception {
        VideoClipRepository repo = referencing();
        assertEquals(0, new OrphanVideoCleanup(storageWith(), repo, Duration.ofHours(24), CLOCK).run());
        verify(repo, never()).findStorageKeysIn(anyCollection());
    }

    @Test
    void refusesAMinimumAgeShorterThanTheUploadWindow() throws Exception {
        LocalVideoStorage storage = storageWith();
        assertThrows(IllegalStateException.class,
                () -> new OrphanVideoCleanup(storage, referencing(), Duration.ofMinutes(10), CLOCK));
    }

    @Test
    void storageFailureIsLoggedNotThrown() {
        VideoStorage broken = mock(VideoStorage.class);
        when(broken.list(anyString())).thenThrow(new IllegalStateException("bucket unreachable"));
        assertDoesNotThrow(() -> new OrphanVideoCleanup(broken, referencing(), Duration.ofHours(24), CLOCK).scheduledRun());
    }
}
