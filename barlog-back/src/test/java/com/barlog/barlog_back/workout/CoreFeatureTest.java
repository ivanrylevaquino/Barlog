package com.barlog.barlog_back.workout;

import com.barlog.barlog_back.auth.Role;
import com.barlog.barlog_back.auth.User;
import com.barlog.barlog_back.auth.UserRepository;
import com.barlog.barlog_back.security.JwtTokenProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * The core feature (workout logging) one rule per test, named method_condition_expectedResult so each row of the
 * Hardening Report's test table maps to exactly one test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(locations = "classpath:application-test.properties")
class CoreFeatureTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider jwt;

    private String alice;
    private String bob;

    @BeforeEach
    void setUp() {
        alice = token("alice");
        bob = token("bob");
    }

    private String token(String name) {
        String id = name + "-" + UUID.randomUUID();
        User u = users.save(User.builder().googleId("g-" + id).email(id + "@barlog.test")
                .displayName(name).role(Role.PRACTITIONER).build());
        return "Bearer " + jwt.generateToken(u);
    }

    private MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder b) {
        return b.header("Authorization", token).contentType(MediaType.APPLICATION_JSON);
    }

    private JsonNode body(MockHttpServletRequestBuilder b, int status) throws Exception {
        String s = mvc.perform(b).andExpect(status().is(status)).andReturn().getResponse().getContentAsString();
        return s.isEmpty() ? null : json.readTree(s);
    }

    private long pushUpId() throws Exception {
        for (JsonNode e : body(as(alice, get("/api/exercises")), 200)) {
            if (e.get("type").asText().equals("PUSH_UP")) return e.get("id").asLong();
        }
        throw new AssertionError("Push-up not seeded");
    }

    private String startSession(String token) throws Exception {
        return body(as(token, post("/api/sessions")).content("{\"notes\":\"test\"}"), 201).get("id").asText();
    }

    private String setJson(long exerciseId, String progression, int reps) {
        return "{\"exerciseId\":" + exerciseId + ",\"progression\":\"" + progression + "\",\"reps\":" + reps
                + ",\"weightKg\":0,\"rpe\":7}";
    }

    private String logSet(String token, String sessionId) throws Exception {
        return body(as(token, post("/api/sessions/" + sessionId + "/sets")).content(setJson(pushUpId(), "Standard", 10)), 201)
                .get("id").asText();
    }

    // ── valid requests ────────────────────────────────────────────────

    @Test
    void createSession_validRequest_returns201() throws Exception {
        mvc.perform(as(alice, post("/api/sessions")).content("{\"notes\":\"Pull day\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.notes").value("Pull day"))
                .andExpect(jsonPath("$.endedAt").doesNotExist());
    }

    @Test
    void logSet_validRequest_returns201() throws Exception {
        String sid = startSession(alice);
        mvc.perform(as(alice, post("/api/sessions/" + sid + "/sets")).content(setJson(pushUpId(), "Standard", 12)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.exerciseName").exists())
                .andExpect(jsonPath("$.progression").value("Standard"))
                .andExpect(jsonPath("$.reps").value(12));
    }

    // ── validation (400) ──────────────────────────────────────────────

    @Test
    void logSet_repsOver500_returns400() throws Exception {
        String sid = startSession(alice);
        mvc.perform(as(alice, post("/api/sessions/" + sid + "/sets")).content(setJson(pushUpId(), "Standard", 501)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Reps cannot exceed 500."));
    }

    @Test
    void logSet_missingExercise_returns400() throws Exception {
        String sid = startSession(alice);
        mvc.perform(as(alice, post("/api/sessions/" + sid + "/sets")).content("{\"progression\":\"Standard\",\"reps\":5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Choose an exercise."));
    }

    @Test
    void logSet_unknownProgression_returns400() throws Exception {
        String sid = startSession(alice);
        mvc.perform(as(alice, post("/api/sessions/" + sid + "/sets")).content(setJson(pushUpId(), "Moon Push-up", 5)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    // ── authentication (401) ──────────────────────────────────────────

    @Test
    void getSessions_noToken_returns401() throws Exception {
        mvc.perform(get("/api/sessions")).andExpect(status().isUnauthorized());
    }

    @Test
    void getSessions_tamperedToken_returns401() throws Exception {
        mvc.perform(get("/api/sessions").header("Authorization", alice + "x")).andExpect(status().isUnauthorized());
    }

    // ── another user's records (404: their ids are not even confirmed to exist) ──

    @Test
    void getSet_otherUser_returns404() throws Exception {
        String setId = logSet(alice, startSession(alice));
        mvc.perform(as(bob, get("/api/sets/" + setId))).andExpect(status().isNotFound());
    }

    @Test
    void deleteSession_otherUser_returns404AndKeepsIt() throws Exception {
        String sid = startSession(alice);
        mvc.perform(as(bob, delete("/api/sessions/" + sid))).andExpect(status().isNotFound());
        mvc.perform(as(alice, get("/api/sessions/" + sid))).andExpect(status().isOk());
    }

    @Test
    void logSet_intoOtherUsersSession_returns404() throws Exception {
        String sid = startSession(alice);
        mvc.perform(as(bob, post("/api/sessions/" + sid + "/sets")).content(setJson(pushUpId(), "Standard", 5)))
                .andExpect(status().isNotFound());
    }

    // ── business rules (409) ──────────────────────────────────────────

    @Test
    void createSession_whileOneInProgress_returns409() throws Exception {
        startSession(alice);
        mvc.perform(as(alice, post("/api/sessions")).content("{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void finishSession_withNoSets_returns409() throws Exception {
        String sid = startSession(alice);
        mvc.perform(as(alice, patch("/api/sessions/" + sid + "/finish")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Log at least one set before finishing the workout."));
    }

    @Test
    void logSet_afterSessionFinished_returns409() throws Exception {
        String sid = startSession(alice);
        logSet(alice, sid);
        body(as(alice, patch("/api/sessions/" + sid + "/finish")), 200);
        mvc.perform(as(alice, post("/api/sessions/" + sid + "/sets")).content(setJson(pushUpId(), "Standard", 5)))
                .andExpect(status().isConflict());
    }
}
