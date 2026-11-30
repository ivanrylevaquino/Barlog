package com.barlog.barlog_back.video;

import com.barlog.barlog_back.auth.Role;
import com.barlog.barlog_back.auth.User;
import com.barlog.barlog_back.auth.UserRepository;
import com.barlog.barlog_back.journal.JournalEntryRepository;
import com.barlog.barlog_back.security.JwtTokenProvider;
import com.barlog.barlog_back.workout.WorkoutSessionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.net.URI;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Presigned upload -> confirm -> async analysis -> presigned playback, with the Python service mocked and the
 * local (disk) storage standing in for S3. The flow is the same one the web app runs against S3.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(locations = "classpath:application-test.properties")
class VideoControllerIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired WorkoutSessionRepository sessions;
    @Autowired JournalEntryRepository journals;
    @Autowired VideoClipRepository videos;
    @Autowired VideoStorage storage;
    @Autowired JwtTokenProvider jwt;
    @MockBean AnalysisClient analysis;

    static final String RESULT = """
            {"status":"COMPLETED","failureReason":null,"overall":"GOOD","repsDetected":8,"holdSeconds":null,
             "summary":"8 reps counted. Your form held up well.",
             "items":[{"type":"POSITIVE","t":"0:03","text":"Elbows reach about 90° at the bottom of your reps."}],
             "metrics":{}}""";

    static final byte[] CLIP = {0, 0, 0, 24, 'f', 't', 'y', 'p', 'm', 'p', '4', '2'};

    private String tokenA, tokenB;

    @BeforeEach
    void setUp() {
        videos.deleteAll();
        journals.deleteAll();
        sessions.deleteAll();
        tokenA = "Bearer " + jwt.generateToken(newUser("a"));
        tokenB = "Bearer " + jwt.generateToken(newUser("b"));
    }

    private User newUser(String tag) {
        String id = tag + "-" + UUID.randomUUID();
        return users.save(User.builder().googleId("g-" + id).email(id + "@barlog.test")
                .displayName("User " + tag).role(Role.PRACTITIONER).build());
    }

    private MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder b) {
        return b.header("Authorization", token);
    }

    private JsonNode body(MockHttpServletRequestBuilder b, int status) throws Exception {
        String s = mvc.perform(b).andExpect(status().is(status)).andReturn().getResponse().getContentAsString();
        return s.isEmpty() ? null : json.readTree(s);
    }

    private MockHttpServletRequestBuilder jsonPost(String token, String url, Object body) throws Exception {
        return as(token, post(url)).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    /** A new set in the user's active session (one active session per user is a business rule). */
    private String newSet(String token) throws Exception {
        long ex = body(as(token, get("/api/exercises")), 200).get(0).get("id").asLong();
        String active = mvc.perform(as(token, get("/api/sessions/active"))).andReturn().getResponse().getContentAsString();
        String sid = !active.isEmpty() ? json.readTree(active).get("id").asText()
                : body(as(token, post("/api/sessions")).contentType(MediaType.APPLICATION_JSON).content("{}"), 201).get("id").asText();
        return body(as(token, post("/api/sessions/" + sid + "/sets")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"exerciseId\":" + ex + ",\"progression\":\"Standard\",\"reps\":8}"), 201).get("id").asText();
    }

    private JsonNode ticket(String token, String setId, String type, long size) throws Exception {
        return body(jsonPost(token, "/api/sets/" + setId + "/video/upload-url",
                Map.of("fileName", "set.mp4", "contentType", type, "sizeBytes", size)), 200);
    }

    /** PUT to a presigned URL the way the browser does (no JWT). */
    private int putTo(JsonNode ticket, byte[] bytes, String type) throws Exception {
        return mvc.perform(put(URI.create(ticket.get("uploadUrl").asText())).contentType(type).content(bytes))
                .andReturn().getResponse().getStatus();
    }

    private JsonNode confirm(String token, String setId, String key, int status) throws Exception {
        return body(jsonPost(token, "/api/sets/" + setId + "/video/confirm",
                Map.of("key", key, "fileName", "set.mp4", "durationSeconds", 12.5)), status);
    }

    /** Full browser flow: ask for a URL, PUT the bytes, confirm. */
    private JsonNode upload(String setId) throws Exception {
        JsonNode t = ticket(tokenA, setId, "video/mp4", CLIP.length);
        assertEquals(200, putTo(t, CLIP, "video/mp4"));
        return confirm(tokenA, setId, t.get("key").asText(), 202);
    }

    private JsonNode waitForVideo(String setId, String wanted) throws Exception {
        for (int i = 0; i < 50; i++) {
            JsonNode v = body(as(tokenA, get("/api/sets/" + setId)), 200).get("video");
            if (v != null && wanted.equals(v.get("status").asText())) return v;
            Thread.sleep(100);
        }
        fail("Video never reached " + wanted);
        return null;
    }

    @Test
    void presignedUploadConfirmAnalyzePlayAndDelete() throws Exception {
        when(analysis.analyze(anyString(), eq("AUTO"), eq("PUSH_UP"))).thenReturn(RESULT);
        String setId = newSet(tokenA);

        JsonNode t = ticket(tokenA, setId, "video/mp4", CLIP.length);
        String key = t.get("key").asText();
        assertTrue(key.startsWith("videos/"));
        assertEquals("video/mp4", t.get("headers").get("Content-Type").asText());

        // confirming before the bytes arrived is refused (NFR-016)
        confirm(tokenA, setId, key, 400);
        assertEquals(200, putTo(t, CLIP, "video/mp4"));

        JsonNode up = confirm(tokenA, setId, key, 202);
        assertTrue(Map.of("UPLOADED", 1, "PROCESSING", 1).containsKey(up.get("status").asText()));
        assertEquals(12.5, up.get("durationSeconds").asDouble());

        JsonNode v = waitForVideo(setId, "COMPLETED");
        assertEquals(8, v.get("analysis").get("repsDetected").asInt());
        assertEquals("GOOD", v.get("analysis").get("overall").asText());

        // the analysis service got a presigned download URL, not a file path
        verify(analysis).analyze(argThat(u -> u.contains("/api/storage/object?key=") && u.contains("sig=")), eq("AUTO"), eq("PUSH_UP"));

        // presigned playback works without a JWT and returns the uploaded bytes; a tampered one does not
        URI play = URI.create(v.get("url").asText());
        assertArrayEquals(CLIP, mvc.perform(get(play)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        mvc.perform(get(URI.create(play.toString().replaceAll("sig=.", "sig=X")))).andExpect(status().isForbidden());

        // a retried confirm is accepted but does not start a second analysis
        confirm(tokenA, setId, key, 202);
        verify(analysis, times(1)).analyze(anyString(), anyString(), anyString());

        // shows up for Compare
        assertEquals(1, body(as(tokenA, get("/api/sets?hasVideo=true")), 200).size());

        // deleting the set removes the video row and the stored object
        VideoClip clip = videos.findBySet_SetId(UUID.fromString(setId)).orElseThrow();
        assertEquals("local", clip.getStorageBucket());
        body(as(tokenA, delete("/api/sets/" + setId)), 204);
        assertTrue(videos.findById(clip.getVideoId()).isEmpty());
        assertTrue(storage.head(key).isEmpty());
    }

    @Test
    void putMustMatchTheSignedTypeAndSize() throws Exception {
        String setId = newSet(tokenA);
        JsonNode t = ticket(tokenA, setId, "video/mp4", CLIP.length);
        assertEquals(403, putTo(t, CLIP, "video/webm"));                                  // other content type
        assertEquals(403, putTo(t, new byte[CLIP.length + 5], "video/mp4"));             // bigger than signed
        String tampered = t.get("uploadUrl").asText().replaceAll("sig=.", "sig=X");
        mvc.perform(put(URI.create(tampered)).contentType("video/mp4").content(CLIP)).andExpect(status().isForbidden());
        assertTrue(storage.head(t.get("key").asText()).isEmpty());
    }

    @Test
    void uploadingAgainReplacesTheVideo() throws Exception {
        when(analysis.analyze(anyString(), anyString(), anyString())).thenReturn(RESULT);
        String setId = newSet(tokenA);
        upload(setId);
        waitForVideo(setId, "COMPLETED");
        String firstKey = videos.findBySet_SetId(UUID.fromString(setId)).orElseThrow().getStorageKey();

        upload(setId);
        waitForVideo(setId, "COMPLETED");
        assertEquals(1, videos.count());
        assertNotEquals(firstKey, videos.findBySet_SetId(UUID.fromString(setId)).orElseThrow().getStorageKey());
        assertTrue(storage.head(firstKey).isEmpty());
    }

    @Test
    void analysisServiceDownMarksFailedThenRetryWorks() throws Exception {
        when(analysis.analyze(anyString(), anyString(), anyString())).thenThrow(new RuntimeException("Connection refused"));
        String setId = newSet(tokenA);
        upload(setId);

        JsonNode v = waitForVideo(setId, "FAILED");
        assertEquals("SERVICE_UNAVAILABLE", v.get("analysis").get("failureReason").asText());
        // the set itself is untouched (NFR-010)
        assertEquals(8, body(as(tokenA, get("/api/sets/" + setId)), 200).get("reps").asInt());

        reset(analysis);
        when(analysis.analyze(anyString(), anyString(), anyString())).thenReturn(RESULT);
        body(as(tokenA, post("/api/videos/" + v.get("id").asText() + "/reanalyze")), 202);
        waitForVideo(setId, "COMPLETED");
    }

    @Test
    void analysisIsRetriedWhileTheServiceWakesUp() throws Exception {
        when(analysis.analyze(anyString(), anyString(), anyString()))
                .thenThrow(new ResourceAccessException("Connection refused"))
                .thenReturn(RESULT);
        String setId = newSet(tokenA);
        upload(setId);
        waitForVideo(setId, "COMPLETED");
        verify(analysis, times(2)).analyze(anyString(), anyString(), anyString());
    }

    @Test
    void clientErrorsFromTheServiceAreNotRetried() throws Exception {
        when(analysis.analyze(anyString(), anyString(), anyString())).thenThrow(HttpClientErrorException.create(
                HttpStatus.UNAUTHORIZED, "Unauthorized", HttpHeaders.EMPTY, "{\"detail\":\"bad key\"}".getBytes(), null));
        String setId = newSet(tokenA);
        upload(setId);
        assertEquals("SERVICE_UNAVAILABLE", waitForVideo(setId, "FAILED").get("analysis").get("failureReason").asText());
        verify(analysis, times(1)).analyze(anyString(), anyString(), anyString());
    }

    @Test
    void validationAndOwnership() throws Exception {
        String setId = newSet(tokenA);
        String url = "/api/sets/" + setId + "/video/upload-url";

        // FR-012 on the server: type, empty, size limit, missing fields
        body(jsonPost(tokenA, url, Map.of("contentType", "text/plain", "sizeBytes", 10)), 400);
        body(jsonPost(tokenA, url, Map.of("contentType", "video/mp4", "sizeBytes", 0)), 400);
        body(jsonPost(tokenA, url, Map.of("contentType", "video/mp4", "sizeBytes", 101L * 1024 * 1024)), 400);
        body(jsonPost(tokenA, url, Map.of("contentType", "video/mp4")), 400);
        body(as(tokenA, post(url)).contentType(MediaType.APPLICATION_JSON), 400);

        // another user's set, and no token at all
        body(jsonPost(tokenB, url, Map.of("contentType", "video/mp4", "sizeBytes", 10)), 404);
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"contentType\":\"video/mp4\",\"sizeBytes\":10}"))
                .andExpect(status().isUnauthorized());

        // a key issued for one set cannot be confirmed on another set, or by another user
        JsonNode t = ticket(tokenA, setId, "video/mp4", CLIP.length);
        assertEquals(200, putTo(t, CLIP, "video/mp4"));
        String otherSet = newSet(tokenA);
        confirm(tokenA, otherSet, t.get("key").asText(), 400);
        confirm(tokenB, setId, t.get("key").asText(), 404);
        confirm(tokenA, setId, "videos/../../etc/passwd", 400);
        assertTrue(videos.findBySet_SetId(UUID.fromString(setId)).isEmpty());
    }
}
