package dev.pppp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.pppp.TestRedis;
import dev.pppp.emulator.TestRom;
import dev.pppp.exception.ConsolesFullException;
import dev.pppp.model.Role;
import dev.pppp.service.AllowlistService;
import dev.pppp.service.PlayerConsoles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** pppp.consoles.max caps the consoles awake at once; pppp.people.access=open lets strangers in as players. */
@SpringBootTest(properties = {"pppp.consoles.max=1", "pppp.people.access=open"})
@DirtiesContext
@AutoConfigureMockMvc
@Import(TestRedis.class)
class CapAndAccessTest {
    static final Path DATA;
    static {
        try {
            DATA = Files.createTempDirectory("ppp-cap-test");
            TestRom.write(Files.createDirectories(DATA.resolve("roms"))); // cartridge "test"
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void dataDir(DynamicPropertyRegistry r) {
        r.add("pppp.data-dir", DATA::toString);
    }

    @Autowired MockMvc mvc;
    @Autowired PlayerConsoles consoles;
    @Autowired AllowlistService allowlist;

    private void pick(String userId) throws Exception {
        mvc.perform(put("/api/v1/me/game").with(user(userId).roles("PLAYER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"cartridgeId\":\"test\"}")).andExpect(status().isOk());
    }

    @Test
    void theNextPlayerWaitsUntilAConsolePauses() throws Exception {
        pick("first@x.y");
        pick("second@x.y");
        consoles.open("first@x.y");
        consoles.open("first@x.y"); // their own, already awake: no new slot needed
        assertThatThrownBy(() -> consoles.open("second@x.y")).isInstanceOf(ConsolesFullException.class);
        consoles.idle("first@x.y");
        consoles.open("second@x.y");
        assertThat(consoles.awake()).containsExactly("second@x.y");
        assertThatThrownBy(() -> consoles.open("first@x.y")).isInstanceOf(ConsolesFullException.class); // waking counts too
        consoles.close("second@x.y");
    }

    @Test
    void anOpenDoorAddsStrangersAsPlayers() {
        assertThat(allowlist.role("new@x.y")).isNull();
        assertThat(allowlist.letIn("New@X.y")).isTrue();
        assertThat(allowlist.role("new@x.y")).isEqualTo(Role.PLAYER);
    }
}
