package dev.pppp.service.worker;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.ByteBuffer;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WireTest {
    private final Wire wire = new Wire(new ObjectMapper());

    @Test
    void binaryRoundTrip() {
        Wire.Binary b = Wire.binary(ByteBuffer.wrap(Wire.binary(Wire.FRAME, "pib@x.y", new byte[] {1, 2, 3})));
        assertThat(b.kind()).isEqualTo(Wire.FRAME);
        assertThat(b.user()).isEqualTo("pib@x.y");
        assertThat(b.payload()).containsExactly(1, 2, 3);
    }

    @Test
    void textRoundTrip() throws Exception {
        Wire.Call call = new Wire.Call(7, "hold", "pib@x.y", Map.of("button", "A", "down", true, "repeat", 3));
        assertThat(wire.read(wire.text(call))).isEqualTo(call);
        Wire.Reply failed = new Wire.Reply(7, false, null, 409, "Both consoles must be open to link");
        assertThat(wire.read(wire.text(failed))).isEqualTo(failed);
        Wire.Note note = new Wire.Note("away", "pib@x.y", null);
        assertThat(wire.read(wire.text(note))).isEqualTo(note);
    }
}
