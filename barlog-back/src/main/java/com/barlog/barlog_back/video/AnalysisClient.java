package com.barlog.barlog_back.video;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * HTTP client for the Python pose-analysis microservice (barlog-analysis, FR-015). When an API key is configured it
 * is sent as X-Api-Key, so only this API can use the publicly hosted service.
 */
@Component
public class AnalysisClient {

    private final RestClient http;

    public AnalysisClient(@Value("${barlog.analysis.url:http://localhost:8001}") String baseUrl,
                          @Value("${barlog.analysis.connect-timeout-ms:10000}") int connectTimeoutMs,
                          @Value("${barlog.analysis.timeout-ms:300000}") int timeoutMs,
                          @Value("${barlog.analysis.api-key:}") String apiKey) {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(connectTimeoutMs);   // the service is down or asleep
        f.setReadTimeout(timeoutMs);             // analysis of a long clip takes minutes, so this one is generous
        RestClient.Builder b = RestClient.builder().baseUrl(baseUrl).requestFactory(f);
        if (!apiKey.isBlank()) b.defaultHeader("X-Api-Key", apiKey);
        this.http = b.build();
    }

    /**
     * Returns the raw JSON result; throws on network errors or non-2xx responses.
     * videoUrl is a presigned GET the service downloads the clip from (Appendix B: the service reads from S3).
     * exercise "AUTO" lets the service detect it; hint is used when detection is unsure.
     */
    public String analyze(String videoUrl, String exercise, String hint) {
        return http.post().uri("/analyze")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("videoUrl", videoUrl, "exercise", exercise, "hint", hint))
                .retrieve()
                .body(String.class);
    }
}
