package com.barlog.barlog_back.video;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Disk-backed stand-in for S3, used for local development and tests ({@code barlog.storage.type=local}, the
 * default). It issues the same kind of expiring signed PUT/GET URLs, served by {@link LocalStorageController},
 * so the web app and the analysis service use one upload/playback flow whatever the storage.
 */
@Component
@ConditionalOnProperty(name = "barlog.storage.type", havingValue = "local", matchIfMissing = true)
public class LocalVideoStorage implements VideoStorage {

    static final String PATH = "/api/storage/object";

    private final Path root;
    private final VideoUrlSigner signer;
    private final String fallbackBase;

    public LocalVideoStorage(@Value("${barlog.storage.dir:uploads}") String dir, VideoUrlSigner signer,
                             @Value("${barlog.public-base-url:http://localhost:8080}") String fallbackBase) {
        this.root = Path.of(dir).toAbsolutePath().normalize();
        this.signer = signer;
        this.fallbackBase = fallbackBase;
        try {
            Files.createDirectories(root);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create video storage directory " + root, e);
        }
    }

    @Override
    public PresignedUpload presignUpload(String key, String contentType, long sizeBytes, Duration ttl) {
        long exp = Instant.now().plus(ttl).getEpochSecond();
        String sig = signer.sign(putPayload(key, contentType, sizeBytes, exp));
        String url = base() + PATH + "?key=" + enc(key) + "&type=" + enc(contentType) + "&size=" + sizeBytes
                + "&exp=" + exp + "&sig=" + sig;
        return new PresignedUpload(url, Map.of("Content-Type", contentType), Instant.ofEpochSecond(exp));
    }

    @Override
    public String presignDownload(String key, Duration ttl) {
        long exp = Instant.now().plus(ttl).getEpochSecond();
        return base() + PATH + "?key=" + enc(key) + "&exp=" + exp + "&sig=" + signer.sign(getPayload(key, exp));
    }

    @Override
    public Optional<StoredObject> head(String key) {
        Path p = resolve(key);
        try {
            return Files.isRegularFile(p) ? Optional.of(new StoredObject(Files.size(p), VideoService.contentTypeOf(key))) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(resolve(key));
        } catch (IOException ignored) {
            // A leftover file is harmless; the database row is what the app reads.
        }
    }

    @Override
    public List<StoredFile> list(String prefix) {
        if (!Files.isDirectory(root)) return List.of();
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(Files::isRegularFile)
                    .map(f -> new StoredFile(root.relativize(f).toString().replace('\\', '/'), lastModified(f)))
                    .filter(f -> f.key().startsWith(prefix))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not list stored videos.", e);
        }
    }

    private static Instant lastModified(Path f) {
        try {
            return Files.getLastModifiedTime(f).toInstant();
        } catch (IOException e) {
            return Instant.now();   // unknown age: treat as new, so it is never deleted by mistake
        }
    }

    @Override
    public String bucket() {
        return "local";
    }

    // ── Used by LocalStorageController ──────────────────────────────────

    boolean verifyPut(String key, String contentType, long size, long exp, String sig) {
        return exp >= Instant.now().getEpochSecond() && signer.verify(putPayload(key, contentType, size, exp), sig);
    }

    boolean verifyGet(String key, long exp, String sig) {
        return exp >= Instant.now().getEpochSecond() && signer.verify(getPayload(key, exp), sig);
    }

    void write(String key, InputStream in) {
        Path p = resolve(key);
        try {
            Files.createDirectories(p.getParent());
            Files.copy(in, p, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store the video.", e);
        }
    }

    Path resolve(String key) {
        Path p = root.resolve(key).normalize();
        if (!p.startsWith(root) || p.equals(root)) throw new IllegalArgumentException("Invalid storage key.");
        return p;
    }

    private static String putPayload(String key, String contentType, long size, long exp) {
        return "PUT\n" + key + "\n" + contentType + "\n" + size + "\n" + exp;
    }

    private static String getPayload(String key, long exp) {
        return "GET\n" + key + "\n" + exp;
    }

    private String base() {
        try {
            return ServletUriComponentsBuilder.fromCurrentContextPath().toUriString();
        } catch (IllegalStateException noRequest) {   // e.g. the async analysis thread
            return fallbackBase;
        }
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
