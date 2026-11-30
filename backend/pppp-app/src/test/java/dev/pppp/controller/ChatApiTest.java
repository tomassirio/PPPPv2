package dev.pppp.controller;

import dev.pppp.model.ChatMessage;
import dev.pppp.service.AllowlistService;
import dev.pppp.service.ChatService;
import dev.pppp.model.Role;
import dev.pppp.model.User;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pppp.TestRedis;
import dev.pppp.realtime.EventPublisher;
import dev.pppp.service.game.Ghosts;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@DirtiesContext
@AutoConfigureMockMvc
@Import(TestRedis.class)
class ChatApiTest {
    @Autowired MockMvc mvc;
    @Autowired StringRedisTemplate redis;
    @Autowired ChatService chat;
    @Autowired AllowlistService allowlist;
    @Autowired ObjectMapper json;
    @MockitoSpyBean EventPublisher events;
    @MockitoSpyBean Ghosts ghosts;

    @BeforeEach
    void clean() {
        redis.delete(redis.keys("chat:*"));
        redis.delete(redis.keys("ratelimit:*"));
    }

    ResultActions send(String userId, String text) throws Exception {
        return mvc.perform(post("/api/v1/chat/messages").with(user(userId).roles("PLAYER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("text", text))));
    }

    @Test
    void sendThenPageHistoryNewestFirst() throws Exception {
        for (int i = 0; i < 3; i++) {
            send("u" + i + "@y.z", "  hello " + i + " ").andExpect(status().isCreated())
                    .andExpect(jsonPath("$.text").value("hello " + i))
                    .andExpect(jsonPath("$.user").value("u" + i + "@y.z"))
                    .andExpect(jsonPath("$.name").value("u" + i + "@y.z"))
                    .andExpect(jsonPath("$.kind").value("USER"))
                    .andExpect(jsonPath("$.at").isNumber());
        }
        verify(events).publish(eq("CHAT_MESSAGE"), argThat(m -> ((ChatMessage) m).text().equals("hello 2")));

        String page1 = mvc.perform(get("/api/v1/chat/messages?limit=2").with(user("x@y.z").roles("PLAYER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].text").value("hello 2"))
                .andExpect(jsonPath("$[1].text").value("hello 1"))
                .andReturn().getResponse().getContentAsString();
        String oldest = json.readTree(page1).get(1).get("id").asText();
        mvc.perform(get("/api/v1/chat/messages?before=" + oldest).with(user("x@y.z").roles("PLAYER")))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].text").value("hello 0"));
        mvc.perform(get("/api/v1/chat/messages?limit=101").with(user("x@y.z").roles("PLAYER")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void lengthAndBlankLimits() throws Exception {
        send("a@y.z", "x".repeat(301)).andExpect(status().isBadRequest());
        send("b@y.z", "   ").andExpect(status().isBadRequest());
        send("c@y.z", "<b>" + "x".repeat(293) + "</b>").andExpect(status().isCreated())
                .andExpect(jsonPath("$.text").value("<b>" + "x".repeat(293) + "</b>"));
    }

    @Test
    void onePerSecondPerUser() throws Exception {
        send("fast@y.z", "one").andExpect(status().isCreated());
        send("fast@y.z", "two").andExpect(status().isTooManyRequests());
        send("other@y.z", "three").andExpect(status().isCreated());
        Thread.sleep(1100);
        send("fast@y.z", "four").andExpect(status().isCreated());
    }

    @Test
    void mutedUserRejectedUntilExpiry() throws Exception {
        mvc.perform(post("/api/v1/admin/users/Loud@Y.Z/mute").with(user("p@y.z").roles("PLAYER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"minutes\":5}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/users/Loud@Y.Z/mute").with(user("a@y.z").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"minutes\":5}"))
                .andExpect(status().isNoContent());
        send("loud@y.z", "hi").andExpect(status().isForbidden());

        redis.opsForHash().put("chat:mutes", "loud@y.z", Long.toString(System.currentTimeMillis() - 1));
        send("loud@y.z", "hi").andExpect(status().isCreated());
        assertThat(redis.opsForHash().hasKey("chat:mutes", "loud@y.z")).isFalse();
    }

    @Test
    void unmuteLiftsMuteAndUserListShowsIt() throws Exception {
        allowlist.put("loud@y.z", Role.PLAYER);
        mvc.perform(post("/api/v1/admin/users/loud@y.z/mute").with(user("a@y.z").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"minutes\":5}"))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/admin/users").with(user("a@y.z").roles("ADMIN")))
                .andExpect(jsonPath("$[?(@.id=='loud@y.z')].mutedUntil").isNotEmpty());

        mvc.perform(delete("/api/v1/admin/users/Loud@Y.Z/mute").with(user("a@y.z").roles("ADMIN")).with(csrf()))
                .andExpect(status().isNoContent());
        send("loud@y.z", "hi").andExpect(status().isCreated());
        assertThat(allowlist.list()).filteredOn(u -> u.id().equals("loud@y.z")).extracting(User::mutedUntil).containsOnlyNulls();
        allowlist.remove("loud@y.z");
    }

    @Test
    void adminDeletesPlayerCannot() throws Exception {
        String body = send("d@y.z", "oops").andReturn().getResponse().getContentAsString();
        String id = json.readTree(body).get("id").asText();
        mvc.perform(delete("/api/v1/admin/chat/messages/" + id).with(user("p@y.z").roles("PLAYER")).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/admin/chat/messages/" + id).with(user("a@y.z").roles("ADMIN")).with(csrf()))
                .andExpect(status().isNoContent());
        verify(events).publish("CHAT_DELETED", Map.of("id", id));
        assertThat(chat.history(null, 50, true)).isEmpty();
    }

    @Test
    void adminMessagesOnlyReachAdmins() throws Exception {
        chat.postSystem("Somebody plugged in a link cable");
        for (int i = 0; i < 3; i++) chat.postAdmin("Console reset " + i);
        verify(events, org.mockito.Mockito.times(3)).publishToAdmins(eq("CHAT_MESSAGE"), any());
        mvc.perform(get("/api/v1/chat/messages?limit=2").with(user("p@y.z").roles("PLAYER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].kind").value("SYSTEM"));
        mvc.perform(get("/api/v1/chat/messages?limit=2").with(user("a@y.z").roles("PLAYER", "ADMIN")))
                .andExpect(jsonPath("$[0].kind").value("ADMIN"));
    }

    @Test
    void adminClearsSystemLinesOnly() throws Exception {
        send("p@y.z", "hello");
        chat.postSystem("Somebody pulled the link cable");
        chat.postAdmin("Console reset");
        mvc.perform(delete("/api/v1/admin/chat/system-messages").with(user("p@y.z").roles("PLAYER")).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/admin/chat/system-messages").with(user("a@y.z").roles("ADMIN")).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.removed").value(2));
        verify(events).publish(eq("CHAT_CLEARED"), any());
        assertThat(chat.history(null, 50, true)).extracting(ChatMessage::text)
                .containsExactly("a@y.z cleared 2 system messages", "hello");
    }

    @Test
    void systemMessagesAreStoredAndNeverThrow() {
        chat.postSystem("Console powered on");
        chat.postSystem(null);
        assertThat(chat.history(null, 50, true)).singleElement()
                .satisfies(m -> assertThat(m.kind()).isEqualTo("SYSTEM"));
        verify(events).publish(eq("CHAT_MESSAGE"), any());
    }

    ResultActions react(String userId, String id, String reaction) throws Exception {
        return mvc.perform(put("/api/v1/chat/messages/" + id + "/reaction").with(user(userId).roles("PLAYER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("reaction", reaction))));
    }

    ResultActions cheer(String reaction) throws Exception {
        return mvc.perform(post("/api/v1/watch/Ana@y.z/reactions").with(user("a@y.z").roles("PLAYER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("reaction", reaction))));
    }

    @Test
    void watchReactionsGoLiveRateLimited() throws Exception {
        cheer("wow").andExpect(status().isNoContent());
        verify(events).publish("WATCH_REACTION", Map.of("user", "ana@y.z", "from", "a@y.z", "reaction", "wow"));
        cheer("wow").andExpect(status().isTooManyRequests());
        Thread.sleep(300);
        cheer("😀").andExpect(status().isBadRequest());
    }

    ResultActions wave(String from, String to) throws Exception {
        return mvc.perform(post("/api/v1/wave/" + to).with(user(from).roles("PLAYER")).with(csrf()));
    }

    @Test
    void waveOnlyAtSomeoneOnScreenOncePer5s() throws Exception {
        wave("a@y.z", "b@y.z").andExpect(status().isConflict()); // nobody on a's screen
        doReturn(List.of(new Ghosts.OnScreen("a@y.z", 64, 60), new Ghosts.OnScreen("b@y.z", 80, 60))).when(ghosts).onScreen("a@y.z");
        wave("a@y.z", "a@y.z").andExpect(status().isConflict()); // not at yourself
        wave("a@y.z", "B@y.z").andExpect(status().isNoContent());
        verify(events).publish("WAVE", Map.of("user", "b@y.z", "from", "a@y.z"));
        wave("a@y.z", "b@y.z").andExpect(status().isTooManyRequests());
    }

    @Test
    void reactionsOnePerUserLiveAndInHistory() throws Exception {
        String id = json.readTree(send("p@y.z", "gg").andReturn().getResponse().getContentAsString()).get("id").asText();
        react("a@y.z", id, "like").andExpect(status().isOk()).andExpect(jsonPath("$.like[0]").value("a@y.z"));
        react("b@y.z", id, "like").andExpect(jsonPath("$.like.length()").value(2));
        Thread.sleep(300);
        react("a@y.z", id, "haha").andExpect(status().isOk()) // replaces a's like
                .andExpect(jsonPath("$.like.length()").value(1)).andExpect(jsonPath("$.like[0]").value("b@y.z"))
                .andExpect(jsonPath("$.haha.length()").value(1)).andExpect(jsonPath("$.haha[0]").value("a@y.z"));
        react("a@y.z", id, "haha").andExpect(status().isTooManyRequests());
        verify(events).publish("CHAT_REACTION", Map.of("id", id, "reactions",
                Map.of("haha", List.of("a@y.z"), "like", List.of("b@y.z"))));

        mvc.perform(get("/api/v1/chat/messages").with(user("x@y.z").roles("PLAYER")))
                .andExpect(jsonPath("$[0].reactions.haha[0]").value("a@y.z"));

        mvc.perform(delete("/api/v1/chat/messages/" + id + "/reaction").with(user("b@y.z").roles("PLAYER")).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.like").doesNotExist());

        react("c@y.z", id, "😀").andExpect(status().isBadRequest());
        react("c@y.z", "nope", "like").andExpect(status().isBadRequest());
        react("c@y.z", "1-0", "like").andExpect(status().isNotFound());

        chat.delete(id);
        assertThat(redis.hasKey("chat:reactions:" + id)).isFalse();
    }

    @Test
    void noReactionsOnAdminLinesOrWhenMuted() throws Exception {
        chat.postAdmin("Console reset");
        String id = chat.history(null, 1, true).getFirst().id();
        react("a@y.z", id, "like").andExpect(status().isNotFound());

        chat.postSystem("Caught a PIKACHU");
        String system = chat.history(null, 1, true).getFirst().id();
        chat.mute("loud@y.z", 5);
        react("loud@y.z", system, "angry").andExpect(status().isForbidden());
        react("p@y.z", system, "angry").andExpect(status().isOk());
    }

    ResultActions command(String userId, String text, String role) throws Exception {
        return mvc.perform(post("/api/v1/chat/commands").with(user(userId).roles(role)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("text", text))));
    }

    /** Only the server writes "/" lines; rolls and flips land in the chat, private answers come back, admin ones are guarded. */
    @Test
    void chatCommands() throws Exception {
        send("p@y.z", "/roll 20 d20").andExpect(status().isBadRequest()); // no faking a roll
        command("p@y.z", "/flip", "PLAYER").andExpect(status().isOk()).andExpect(jsonPath("$.reply").doesNotExist());
        Thread.sleep(1100);
        command("p@y.z", "/roll d20", "PLAYER").andExpect(status().isOk());
        List<ChatMessage> lines = chat.history(null, 2, false);
        assertThat(lines.get(0).text()).matches("/roll ([1-9]|1[0-9]|20) d20");
        assertThat(lines.get(1).text()).matches("/flip (heads|tails)");
        command("p@y.z", "/roll d1", "PLAYER").andExpect(status().isBadRequest());
        command("p@y.z", "/nope", "PLAYER").andExpect(status().isBadRequest());
        command("p@y.z", "/announce hi", "PLAYER").andExpect(status().isForbidden());
        command("p@y.z", "/unmute @p", "PLAYER").andExpect(status().isForbidden());
        command("p@y.z", "/help", "PLAYER").andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value(org.hamcrest.Matchers.containsString("/roll")))
                .andExpect(jsonPath("$.reply").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("/god"))));
        command("p@y.z", "/whisper @nobody hi", "PLAYER").andExpect(status().isNotFound());
        allowlist.rememberProfile("pal@y.z", "Pal Friend", null);
        Thread.sleep(1100);
        command("p@y.z", "/w @PalFriend psst", "PLAYER").andExpect(status().isConflict()); // no tab open
    }
}
