package com.barlog.barlog_back.video;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

import java.util.UUID;

/**
 * Runs pose analysis off the request thread (FR-015 asynchronous dispatch). A free-tier analysis host sleeps when
 * idle, so connection errors and 5xx answers are retried a few times before the video is marked
 * SERVICE_UNAVAILABLE (NFR-010). 4xx answers are not retried: sending the same request again would not help.
 */
@Component
public class AnalysisRunner {

    private static final Logger log = LoggerFactory.getLogger(AnalysisRunner.class);

    private final VideoService videos;
    private final AnalysisClient client;
    private final long[] retryDelaysMs;

    public AnalysisRunner(VideoService videos, AnalysisClient client,
                          @Value("${barlog.analysis.retry-delays-ms:20000,60000}") long[] retryDelaysMs) {
        this.videos = videos;
        this.client = client;
        this.retryDelaysMs = retryDelaysMs;
    }

    @Async
    public void run(UUID videoId) {
        videos.startJob(videoId).ifPresent(job -> {
            for (int attempt = 0; ; attempt++) {
                try {
                    videos.recordResult(videoId, client.analyze(job.videoUrl(), "AUTO", job.exercise()));
                    return;
                } catch (HttpClientErrorException e) {
                    videos.recordServiceFailure(videoId, e.getStatusCode() + " " + e.getResponseBodyAsString());
                    return;
                } catch (Exception e) {
                    if (attempt >= retryDelaysMs.length || !pause(retryDelaysMs[attempt])) {
                        videos.recordServiceFailure(videoId, e.getMessage());
                        return;
                    }
                    log.info("Analysis service not reachable for video {} ({}); retry {} of {}",
                            videoId, e.getMessage(), attempt + 1, retryDelaysMs.length);
                }
            }
        });
    }

    private static boolean pause(long ms) {
        try {
            Thread.sleep(ms);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
