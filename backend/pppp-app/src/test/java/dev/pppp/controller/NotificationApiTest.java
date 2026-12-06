package dev.pppp.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.pppp.TestRedis;
import dev.pppp.repository.WeeklyMailRepository;
import dev.pppp.service.game.WeeklyMailer;
import dev.pppp.service.mail.UnsubscribeTokens;
import java.time.LocalDate;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@DirtiesContext
@AutoConfigureMockMvc
@Import(TestRedis.class)
class NotificationApiTest {
    static final RequestPostProcessor PIB = user("pib@x.y").roles("PLAYER");

    @Autowired MockMvc mvc;
    @Autowired WeeklyMailRepository repo;
    @Autowired UnsubscribeTokens tokens;
    @Autowired WeeklyMailer weeklyMailer;

    @Test
    void mailsEachSubscriberOncePerSunday() throws Exception {
        repo.subscribe("one@x.y", true);
        repo.subscribe("two@x.y", true);
        LocalDate sunday = LocalDate.of(2026, 12, 6);
        assertTrue(weeklyMailer.send(sunday) >= 2);
        assertEquals(0, weeklyMailer.send(sunday)); // a restart or the next hourly run mails nobody twice
    }

    @Test
    void optsInAndOut() throws Exception {
        mvc.perform(get("/api/v1/me/notifications").with(PIB)).andExpect(status().isOk())
                .andExpect(jsonPath("$.weeklyEmail").value(false)).andExpect(jsonPath("$.email").value("pib@x.y"));
        mvc.perform(put("/api/v1/me/notifications").with(PIB).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"weeklyEmail\":true}")).andExpect(jsonPath("$.weeklyEmail").value(true));
        assertTrue(repo.subscribed("pib@x.y"));
        mvc.perform(put("/api/v1/me/notifications").with(PIB).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"weeklyEmail\":false}")).andExpect(jsonPath("$.weeklyEmail").value(false));
        assertFalse(repo.subscribed("pib@x.y"));
    }

    @Test
    void theUnsubscribeLinkWorksSignedOutWithItsToken() throws Exception {
        repo.subscribe("link@x.y", true);
        mvc.perform(get("/api/v1/public/unsubscribe").param("u", "link@x.y").param("t", "nope"))
                .andExpect(status().isForbidden());
        assertTrue(repo.subscribed("link@x.y"));
        mvc.perform(get("/api/v1/public/unsubscribe").param("u", "link@x.y").param("t", tokens.token("link@x.y")))
                .andExpect(status().isOk()).andExpect(content().string(Matchers.containsString("weekly report")));
        assertFalse(repo.subscribed("link@x.y"));
    }

    @Test
    void oneClickPostNeedsNoCsrf() throws Exception {
        repo.subscribe("post@x.y", true);
        mvc.perform(post("/api/v1/public/unsubscribe").param("u", "post@x.y").param("t", tokens.token("post@x.y")))
                .andExpect(status().isOk());
        assertFalse(repo.subscribed("post@x.y"));
    }

    @Test
    void configSaysWhetherMailIsOn() throws Exception {
        mvc.perform(get("/api/v1/public/config")).andExpect(jsonPath("$.mail").value(false));
    }
}
