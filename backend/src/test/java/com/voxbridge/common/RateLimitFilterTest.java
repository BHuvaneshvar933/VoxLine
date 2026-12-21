package com.voxbridge.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voxbridge.auth.RegisterRequest;
import com.voxbridge.user.UserRepository;
import com.voxbridge.video.VideoFileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "voxbridge.rate-limit.enabled=true",
        "voxbridge.rate-limit.upload-requests-per-minute=2",
        "voxbridge.rate-limit.job-create-requests-per-minute=2"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RateLimitFilterTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RateLimitService rateLimitService;

    @Autowired
    private VideoFileRepository videoFileRepository;

    @Autowired
    private UserRepository userRepository;

    @BeforeEach
    void reset() {
        rateLimitService.reset();
        videoFileRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void enforcesPerUserRateLimitOnUploadEndpoint() throws Exception {
        MvcResult reg = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("RateUser", "rate@voxbridge.dev", "StrongPass123!")
                        )))
                .andExpect(status().isCreated())
                .andReturn();
        String token = objectMapper.readTree(reg.getResponse().getContentAsString()).get("accessToken").asText();

        for (int i = 0; i < 2; i++) {
            MockMultipartFile file = new MockMultipartFile("file", "v" + i + ".mp4", "video/mp4", "bytes".getBytes());
            mockMvc.perform(multipart("/api/v1/videos/upload")
                            .file(file)
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isCreated());
        }

        MockMultipartFile thirdFile = new MockMultipartFile("file", "v3.mp4", "video/mp4", "bytes".getBytes());
        mockMvc.perform(multipart("/api/v1/videos/upload")
                        .file(thirdFile)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(jsonPath("$.status").value(429));
    }
}
