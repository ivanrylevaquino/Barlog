package com.barlog.barlog_back.video;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Serves {@link LocalVideoStorage}'s presigned URLs, behaving like S3 does for them: a PUT must match the signed
 * content type and size, and anything expired or tampered with gets 403. Not registered when using S3.
 */
@RestController
@RequestMapping(LocalVideoStorage.PATH)
@ConditionalOnProperty(name = "barlog.storage.type", havingValue = "local", matchIfMissing = true)
public class LocalStorageController {

    private final LocalVideoStorage storage;

    public LocalStorageController(LocalVideoStorage storage) {
        this.storage = storage;
    }

    @PutMapping
    public ResponseEntity<Void> put(@RequestParam String key, @RequestParam String type, @RequestParam long size,
                                    @RequestParam long exp, @RequestParam String sig,
                                    HttpServletRequest request) throws IOException {
        if (!storage.verifyPut(key, type, size, exp, sig)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        if (!type.equals(request.getContentType()) || request.getContentLengthLong() != size) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();   // S3: SignatureDoesNotMatch
        }
        storage.write(key, request.getInputStream());
        return ResponseEntity.ok().build();
    }

    /** Range requests are handled by Spring for Resource bodies, so the video can seek. */
    @GetMapping
    public ResponseEntity<Resource> get(@RequestParam String key, @RequestParam long exp, @RequestParam String sig) {
        if (!storage.verifyGet(key, exp, sig)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        Path p = storage.resolve(key);
        if (!Files.isRegularFile(p)) return ResponseEntity.notFound().build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(VideoService.contentTypeOf(key)))
                .header("Cache-Control", "private, max-age=600")
                .body(new FileSystemResource(p));
    }
}
