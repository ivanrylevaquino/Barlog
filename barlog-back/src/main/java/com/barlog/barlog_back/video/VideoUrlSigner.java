package com.barlog.barlog_back.video;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

/**
 * HMAC-SHA256 signatures for {@link LocalVideoStorage}'s presigned URLs, the local stand-in for S3's own URL
 * signing. A {@code <video>} tag or a plain PUT cannot send the JWT header, so the URL carries its own proof.
 */
@Component
public class VideoUrlSigner {

    private final byte[] key;

    public VideoUrlSigner(@Value("${barlog.jwt.secret}") String secret) {
        this.key = ("video-url:" + secret).getBytes(StandardCharsets.UTF_8);
    }

    public String sign(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] h = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(h);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public boolean verify(String payload, String sig) {
        return sig != null && MessageDigest.isEqual(sign(payload).getBytes(StandardCharsets.UTF_8),
                sig.getBytes(StandardCharsets.UTF_8));
    }
}
