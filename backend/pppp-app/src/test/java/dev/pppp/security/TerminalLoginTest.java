package dev.pppp.security;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pppp.TestRedis;
import dev.pppp.model.Role;
import dev.pppp.service.AllowlistService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@DirtiesContext
@AutoConfigureMockMvc
@Import(TestRedis.class)
class TerminalLoginTest {
    @Autowired MockMvc mvc;
    @Autowired AllowlistService allowlist;
    @Autowired StringRedisTemplate redis;
    @Autowired ObjectMapper json;

    @Test
    void aBrowserApprovesACodeAndTheTerminalPlaysWithTheToken() throws Exception {
        allowlist.put("pib@x.com", Role.PLAYER);
        JsonNode start = json.readTree(mvc.perform(post("/api/v1/public/terminal/codes"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String code = start.get("code").asText();
        String claim = json.writeValueAsString(new Claim(code, start.get("secret").asText()));

        mvc.perform(post("/api/v1/public/terminal/token").contentType(MediaType.APPLICATION_JSON).content(claim))
                .andExpect(status().isAccepted());
        mvc.perform(post("/api/v1/public/terminal/token").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new Claim(code, "guess")))).andExpect(status().isNotFound());

        // typed lower-case and without the dash
        mvc.perform(post("/api/v1/terminal/approve").with(user("pib@x.com").roles("PLAYER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code.replace("-", "").toLowerCase() + "\"}"))
                .andExpect(status().isNoContent());

        String token = json.readTree(mvc.perform(post("/api/v1/public/terminal/token")
                        .contentType(MediaType.APPLICATION_JSON).content(claim))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("token").asText();
        mvc.perform(post("/api/v1/public/terminal/token").contentType(MediaType.APPLICATION_JSON).content(claim))
                .andExpect(status().isNotFound()); // only once

        String bearer = "Bearer " + token;
        mvc.perform(get("/api/v1/me").header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value("pib@x.com"))
                .andExpect(jsonPath("$.roles[0]").value("PLAYER"));
        // no CSRF token needed with a bearer token
        mvc.perform(post("/api/v1/chat/messages").header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"hi from the terminal\"}"))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/v1/admin/sessions/pib@x.com").header("Authorization", bearer)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/scoreboard").header("Authorization", "Bearer nope")).andExpect(status().isUnauthorized());

        redis.opsForSet().add("bans", "pib@x.com");
        mvc.perform(get("/api/v1/scoreboard").header("Authorization", bearer)).andExpect(status().isUnauthorized());
        redis.opsForSet().remove("bans", "pib@x.com");

        mvc.perform(delete("/api/v1/terminal/token").header("Authorization", bearer)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/me").header("Authorization", bearer)).andExpect(status().isNoContent());
    }

    @Test
    void anUnknownCodeCannotBeApproved() throws Exception {
        mvc.perform(post("/api/v1/terminal/approve").with(user("pib@x.com").roles("PLAYER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"BBBB-2222\"}"))
                .andExpect(status().isNotFound());
    }

    record Claim(String code, String secret) {}
}
