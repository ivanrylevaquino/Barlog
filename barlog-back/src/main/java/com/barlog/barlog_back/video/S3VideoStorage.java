package com.barlog.barlog_back.video;

import com.barlog.barlog_back.shared.ServiceUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;

import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * AWS S3 video storage (FR-013, NFR-006, NFR-016). The bucket stays private: every read and write goes through a
 * short-lived presigned URL. Enabled with {@code barlog.storage.type=s3}.
 */
@Component
@ConditionalOnProperty(name = "barlog.storage.type", havingValue = "s3")
public class S3VideoStorage implements VideoStorage {

    private static final Logger log = LoggerFactory.getLogger(S3VideoStorage.class);

    private final String bucket;
    private final S3Client s3;
    private final S3Presigner presigner;

    /** Defaults used by tests: 5 s to connect, 30 s for a whole S3 call. */
    public S3VideoStorage(String bucket, String region, String accessKey, String secretKey, String endpoint) {
        this(bucket, region, accessKey, secretKey, endpoint, 5000, 30000);
    }

    @Autowired
    public S3VideoStorage(@Value("${barlog.s3.bucket}") String bucket,
                          @Value("${barlog.s3.region}") String region,
                          @Value("${barlog.s3.access-key:}") String accessKey,
                          @Value("${barlog.s3.secret-key:}") String secretKey,
                          @Value("${barlog.s3.endpoint:}") String endpoint,
                          @Value("${barlog.s3.connect-timeout-ms:5000}") int connectTimeoutMs,
                          @Value("${barlog.s3.call-timeout-ms:30000}") int callTimeoutMs) {
        if (bucket == null || bucket.isBlank()) {
            throw new IllegalStateException("barlog.storage.type=s3 needs S3_BUCKET to be set.");
        }
        this.bucket = bucket;
        AwsCredentialsProvider credentials = accessKey.isBlank() || secretKey.isBlank()
                ? DefaultCredentialsProvider.create()
                : StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey));
        Region r = Region.of(region);

        // Timeouts on every S3 call, so a slow or unreachable S3 fails fast with a 503 instead of hanging a request
        Duration connect = Duration.ofMillis(connectTimeoutMs), call = Duration.ofMillis(callTimeoutMs);
        var client = S3Client.builder().region(r).credentialsProvider(credentials)
                .httpClientBuilder(UrlConnectionHttpClient.builder().connectionTimeout(connect).socketTimeout(call))
                .overrideConfiguration(o -> o.apiCallAttemptTimeout(call).apiCallTimeout(call.multipliedBy(2)));
        var pre = S3Presigner.builder().region(r).credentialsProvider(credentials);
        if (!endpoint.isBlank()) {   // optional S3-compatible endpoint
            client.endpointOverride(URI.create(endpoint)).forcePathStyle(true);
            pre.endpointOverride(URI.create(endpoint))
               .serviceConfiguration(software.amazon.awssdk.services.s3.S3Configuration.builder()
                       .pathStyleAccessEnabled(true).build());
        }
        this.s3 = client.build();
        this.presigner = pre.build();
    }

    @Override
    public PresignedUpload presignUpload(String key, String contentType, long sizeBytes, Duration ttl) {
        PutObjectRequest put = PutObjectRequest.builder()
                .bucket(bucket).key(key).contentType(contentType).contentLength(sizeBytes).build();
        PresignedPutObjectRequest p = aws(() -> presigner.presignPutObject(b -> b.signatureDuration(ttl).putObjectRequest(put)));
        return new PresignedUpload(p.url().toString(), browserHeaders(p.signedHeaders()), p.expiration());
    }

    /** Headers the browser must send. Host and Content-Length are set by the browser itself. */
    static Map<String, String> browserHeaders(Map<String, List<String>> signed) {
        Map<String, String> out = new LinkedHashMap<>();
        signed.forEach((name, values) -> {
            String n = name.toLowerCase();
            if (!n.equals("host") && !n.equals("content-length") && !values.isEmpty()) out.put(canonical(n), values.get(0));
        });
        return out;
    }

    /** "content-type" -> "Content-Type", so clients see the same names as with local storage. */
    private static String canonical(String lower) {
        StringBuilder b = new StringBuilder(lower.length());
        boolean up = true;
        for (char ch : lower.toCharArray()) {
            b.append(up ? Character.toUpperCase(ch) : ch);
            up = ch == '-';
        }
        return b.toString();
    }

    @Override
    public String presignDownload(String key, Duration ttl) {
        return aws(() -> presigner.presignGetObject(b -> b.signatureDuration(ttl)
                .getObjectRequest(g -> g.bucket(bucket).key(key))).url().toString());
    }

    @Override
    public Optional<StoredObject> head(String key) {
        return aws(() -> {
            try {
                HeadObjectResponse h = s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build());
                return Optional.of(new StoredObject(h.contentLength(), h.contentType()));
            } catch (NoSuchKeyException e) {
                return Optional.<StoredObject>empty();
            } catch (S3Exception e) {
                if (e.statusCode() == 404) return Optional.<StoredObject>empty();
                throw e;
            }
        });
    }

    @Override
    public void delete(String key) {
        try {
            s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
        } catch (SdkException e) {
            // A leftover object is harmless; the database row is what the app reads.
            log.warn("Could not delete s3://{}/{}: {}", bucket, key, e.getMessage());
        }
    }

    @Override
    public List<StoredFile> list(String prefix) {
        return aws(() -> s3.listObjectsV2Paginator(ListObjectsV2Request.builder().bucket(bucket).prefix(prefix).build())
                .contents().stream()
                .map(o -> new StoredFile(o.key(), o.lastModified()))
                .toList());
    }

    /** Missing credentials, a wrong bucket or a network problem become a clear 503 instead of a 500. */
    private <T> T aws(Supplier<T> call) {
        try {
            return call.get();
        } catch (SdkException e) {
            log.error("S3 request to bucket {} failed: {} ({})", bucket, e.getMessage(), e.getClass().getSimpleName());
            throw new ServiceUnavailableException("Video storage is unavailable right now. Try again in a minute.", e);
        }
    }

    @Override
    public String bucket() {
        return bucket;
    }
}
