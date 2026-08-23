package com.aiagent.platform.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.auth.dto.RegisterRequest;
import tools.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RegistrationApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    private void register(String username, String email, String password) throws Exception {
        RegisterRequest request = new RegisterRequest(username, email, password);
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());
    }

    @Test
    void successfulRegistrationReturnsCreatedWithoutExposingPasswordOrHash() throws Exception {
        String username = "alice" + UUID.randomUUID();
        String email = username + "@example.com";
        RegisterRequest request = new RegisterRequest(username, email, "password123");

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.username").value(username))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void duplicateUsernameReturnsConflict() throws Exception {
        String username = "bob" + UUID.randomUUID();
        register(username, "bob1" + UUID.randomUUID() + "@example.com", "password123");

        RegisterRequest duplicate =
                new RegisterRequest(username, "bob2" + UUID.randomUUID() + "@example.com", "password123");
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(duplicate)))
                .andExpect(status().isConflict());
    }

    @Test
    void duplicateEmailReturnsConflict() throws Exception {
        String email = "carol" + UUID.randomUUID() + "@example.com";
        register("carol1" + UUID.randomUUID(), email, "password123");

        RegisterRequest duplicate = new RegisterRequest("carol2" + UUID.randomUUID(), email, "password123");
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(duplicate)))
                .andExpect(status().isConflict());
    }

    @Test
    void passwordIsHashedNotStoredInPlaintext() throws Exception {
        String username = "dave" + UUID.randomUUID();
        String rawPassword = "password123";
        register(username, username + "@example.com", rawPassword);

        User saved = userRepository.findByUsernameOrEmail(username).orElseThrow();

        assertThat(saved.getPasswordHash()).isNotEqualTo(rawPassword);
        assertThat(new BCryptPasswordEncoder().matches(rawPassword, saved.getPasswordHash())).isTrue();
    }
}
