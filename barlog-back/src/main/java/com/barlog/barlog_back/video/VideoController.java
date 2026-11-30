package com.barlog.barlog_back.video;

import com.barlog.barlog_back.security.UserPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * Set videos. The browser uploads straight to storage with a presigned PUT, then confirms; video bytes never
 * pass through this API (FR-013).
 */
@RestController
@RequestMapping("/api")
public class VideoController {

    private final VideoService service;
    private final AnalysisRunner runner;

    public VideoController(VideoService service, AnalysisRunner runner) {
        this.service = service;
        this.runner = runner;
    }

    /** FR-012, FR-013: validate the file and return a presigned PUT URL (valid 15 minutes). */
    @PostMapping("/sets/{setId}/video/upload-url")
    public VideoDtos.UploadTicket uploadUrl(@AuthenticationPrincipal UserPrincipal me, @PathVariable UUID setId,
                                            @Valid @RequestBody VideoDtos.UploadUrlRequest req) {
        return service.requestUpload(me.getUserId(), setId, req);
    }

    /** FR-014, FR-015: link the uploaded object to the set and start pose analysis in the background. */
    @PostMapping("/sets/{setId}/video/confirm")
    public ResponseEntity<VideoService.VideoDto> confirm(@AuthenticationPrincipal UserPrincipal me, @PathVariable UUID setId,
                                                         @Valid @RequestBody VideoDtos.ConfirmUploadRequest req) {
        VideoService.Confirmed c = service.confirmUpload(me.getUserId(), setId, req);   // committed when this returns
        if (c.created()) runner.run(c.clip().getVideoId());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(service.toDto(c.clip()));
    }

    /** Try the analysis again, e.g. after the analysis service was offline. */
    @PostMapping("/videos/{id}/reanalyze")
    public ResponseEntity<Void> reanalyze(@AuthenticationPrincipal UserPrincipal me, @PathVariable UUID id) {
        runner.run(service.markForReanalysis(me.getUserId(), id));
        return ResponseEntity.accepted().build();
    }
}
