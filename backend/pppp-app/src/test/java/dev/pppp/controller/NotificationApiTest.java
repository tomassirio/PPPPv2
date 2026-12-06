package dev.pppp.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.pppp.TestRedis;
import dev.pppp.model.Role;
import dev.pppp.repository.WeeklyMailRepository;
import dev.pppp.service.AllowlistService;
import dev.pppp.service.mail.Mailer;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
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
    @Autowired AllowlistService people;
    @MockitoSpyBean Mailer mailer;

    @Test
    void mailsEachSubscriberOncePerSunday() throws Exception {
        mailOn();
        for (String u : new String[] {"one@x.y", "two@x.y"}) {
            people.put(u, Role.PLAYER);
            repo.subscribe(u, true);
        }
        LocalDate sunday = LocalDate.of(2026, 12, 6);
        assertEquals(2, weeklyMailer.send(sunday));
        assertEquals(0, weeklyMailer.send(sunday)); // a restart or the next hourly run mails nobody twice
    }

    @Test
    void skipsRemovedAndBannedPlayersAndMailOff() throws Exception {
        people.put("stay@x.y", Role.PLAYER);
        people.put("gone@x.y", Role.PLAYER);
        people.put("bad@x.y", Role.PLAYER);
        for (String u : new String[] {"stay@x.y", "gone@x.y", "bad@x.y"}) repo.subscribe(u, true);
        people.remove("gone@x.y");
        people.ban("bad@x.y");
        LocalDate sunday = LocalDate.of(2026, 12, 13);
        assertEquals(0, weeklyMailer.send(sunday)); // mail off: nobody claimed
        mailOn();
        weeklyMailer.send(sunday); // other tests' subscribers may be in the same Redis
        verify(mailer).send(eq("stay@x.y"), any(), any(), any(), any());
        verify(mailer, never()).send(eq("gone@x.y"), any(), any(), any(), any());
        verify(mailer, never()).send(eq("bad@x.y"), any(), any(), any(), any());
    }

    private void mailOn() throws Exception {
        doReturn(true).when(mailer).enabled();
        doReturn(true).when(mailer).send(any(), any(), any(), any(), any());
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
        mvc.perform(post("/api/v1/public/unsubscribe").param("u", "link@x.y").param("t", "nope"))
                .andExpect(status().isForbidden());
        assertTrue(repo.subscribed("link@x.y"));
        mvc.perform(get("/api/v1/public/unsubscribe").param("u", "link@x.y").param("t", tokens.token("link@x.y")))
                .andExpect(status().isOk()).andExpect(content().string(Matchers.containsString("<form method=\"post\" action=\"/api/v1/public/unsubscribe\">")));
        assertTrue(repo.subscribed("link@x.y")); // a GET (a mail scanner's) changes nothing
        mvc.perform(post("/api/v1/public/unsubscribe").param("u", "link@x.y").param("t", tokens.token("link@x.y")))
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
