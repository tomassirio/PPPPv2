package dev.pppp.config;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.pppp.TestRedis;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Switched-off features answer 404 and are listed for the browser; everything else carries on. */
@SpringBootTest(properties = {"pppp.features.wonder-trade=false", "pppp.features.weekly-report=false",
        "pppp.features.konami=false", "pppp.features.dance=false", "pppp.features.chat=true"})
@DirtiesContext
@AutoConfigureMockMvc
@Import(TestRedis.class)
class FeatureFlagsApiTest {
    static final RequestPostProcessor PIB = user("pib@x.y").roles("PLAYER");

    @Autowired MockMvc mvc;

    @Test
    void theBrowserIsToldWhatIsOff() throws Exception {
        mvc.perform(get("/api/v1/public/config"))
                .andExpect(jsonPath("$.disabled[0]").value("dance"))
                .andExpect(jsonPath("$.disabled[1]").value("konami"))
                .andExpect(jsonPath("$.disabled[2]").value("weekly-report"))
                .andExpect(jsonPath("$.disabled[3]").value("wonder-trade"));
    }

    @Test
    void aSwitchedOffFeaturesEndpointsAre404() throws Exception {
        mvc.perform(get("/api/v1/wonder-trade").with(PIB)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/weekly").with(PIB)).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/me/konami").with(PIB).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/scoreboard").with(PIB)).andExpect(status().isOk()); // the rest carries on
    }

    @Test
    void aSwitchedOffCommandIsNeitherListedNorRun() throws Exception {
        mvc.perform(get("/api/v1/chat/commands").with(PIB))
                .andExpect(jsonPath("$[?(@.usage == '/dance')]").isEmpty())
                .andExpect(jsonPath("$[?(@.usage == '/help')]").isNotEmpty());
        mvc.perform(post("/api/v1/chat/commands").with(PIB).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"/dance\"}"))
                .andExpect(status().isNotFound());
    }
}
