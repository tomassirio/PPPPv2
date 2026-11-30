package dev.pppp.controller;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pppp.TestRedis;
import dev.pppp.model.Progress;
import dev.pppp.model.ScoreEvent;
import dev.pppp.repository.ProgressRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@DirtiesContext
@AutoConfigureMockMvc
@Import(TestRedis.class)
class FeedReactionsApiTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ProgressRepository progress;

    ResultActions react(String who, String id, String reaction) throws Exception {
        return mvc.perform(post("/api/v1/activity/reactions").with(user(who).roles("PLAYER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("id", id, "reaction", reaction))));
    }

    @Test
    void oneFacePerPibTogglesNotOnYourOwn() throws Exception {
        progress.award("a@y.z", new Progress(Set.of(), Set.of("Pikachu"), Set.of(), 0, false),
                List.of(new ScoreEvent("a@y.z", "CAUGHT", "Pikachu", 10, 1234)));
        String id = "1234|a@y.z|CAUGHT|Pikachu";

        react("a@y.z", id, "love").andExpect(status().isBadRequest()); // your own
        react("b@y.z", id, "😀").andExpect(status().isBadRequest());
        react("b@y.z", "1|x|SEEN|Nope", "love").andExpect(status().isNotFound());
        react("b@y.z", id, "love").andExpect(status().isOk()).andExpect(jsonPath("$.love[0]").value("b@y.z"));
        mvc.perform(get("/api/v1/activity/reactions").with(user("c@y.z").roles("PLAYER")))
                .andExpect(jsonPath("$['" + id + "'].love[0]").value("b@y.z"));
        Thread.sleep(300);
        react("b@y.z", id, "love").andExpect(status().isOk()).andExpect(jsonPath("$.love").doesNotExist()); // taken back
    }
}
