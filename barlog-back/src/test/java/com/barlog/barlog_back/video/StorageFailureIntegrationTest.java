package com.barlog.barlog_back.video;

import com.barlog.barlog_back.auth.Role;
import com.barlog.barlog_back.auth.User;
import com.barlog.barlog_back.auth.UserRepository;
import com.barlog.barlog_back.security.JwtTokenProvider;
import com.barlog.barlog_back.shared.ServiceUnavailableException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * External system 1 (video storage, AWS S3 in production) is down: the API answers with a clear 503 JSON message,
 * never a 500 or a stack trace, and the logged set is untouched.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(locations = "classpath:application-test.properties")
class StorageFailureIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider jwt;
    @SpyBean LocalVideoStorage storage;

    private String token;

    @BeforeEach
    void setUp() {
        String id = UUID.randomUUID().toString();
        User u = users.save(User.builder().googleId("g-" + id).email(id + "@barlog.test")
                .displayName("Storage").role(Role.PRACTITIONER).build());
        token = "Bearer " + jwt.generateToken(u);
    }

    @AfterEach
    void restore() {
        reset(storage);
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b) {
        return b.header("Authorization", token).contentType(MediaType.APPLICATION_JSON);
    }

    private JsonNode body(MockHttpServletRequestBuilder b, int status) throws Exception {
        String s = mvc.perform(b).andExpect(status().is(status)).andReturn().getResponse().getContentAsString();
        return s.isEmpty() ? null : json.readTree(s);
    }

    private String newSet() throws Exception {
        long ex = body(as(get("/api/exercises")), 200).get(0).get("id").asLong();
        String sid = body(as(post("/api/sessions")).content("{}"), 201).get("id").asText();
        return body(as(post("/api/sessions/" + sid + "/sets"))
                .content("{\"exerciseId\":" + ex + ",\"progression\":\"Standard\",\"reps\":8}"), 201).get("id").asText();
    }

    @Test
    void videoUpload_storageUnavailable_returns503WithMessage() throws Exception {
        String setId = newSet();
        doThrow(new ServiceUnavailableException("Video storage is unavailable right now. Try again in a minute.", null))
                .when(storage).presignUpload(anyString(), anyString(), anyLong(), any());

        mvc.perform(as(post("/api/sets/" + setId + "/video/upload-url"))
                        .content("{\"fileName\":\"set.mp4\",\"contentType\":\"video/mp4\",\"sizeBytes\":1000}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.message").value("Video storage is unavailable right now. Try again in a minute."))
                .andExpect(content().string(not(containsString("Exception"))));

        // the set the practitioner logged is still there and unchanged (NFR-010)
        mvc.perform(as(get("/api/sets/" + setId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reps").value(8))
                .andExpect(jsonPath("$.video").doesNotExist());
    }

    @Test
    void confirmUpload_storageUnavailable_returns503WithMessage() throws Exception {
        String setId = newSet();
        String key = body(as(post("/api/sets/" + setId + "/video/upload-url"))
                .content("{\"fileName\":\"set.mp4\",\"contentType\":\"video/mp4\",\"sizeBytes\":1000}"), 200).get("key").asText();
        doThrow(new ServiceUnavailableException("Video storage is unavailable right now. Try again in a minute.", null))
                .when(storage).head(anyString());

        mvc.perform(as(post("/api/sets/" + setId + "/video/confirm"))
                        .content("{\"key\":\"" + key + "\",\"durationSeconds\":10}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503));
    }
}
