package org.poscompiler.liverflow.shared.pubsub;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;

class PubSubIncomingMessageTest {

    @Test
    void payloadAsUtf8_decodesValidUtf8() {
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "m1",
                Instant.EPOCH,
                "hola mundo".getBytes(StandardCharsets.UTF_8),
                Map.of());

        assertThat(msg.payloadAsUtf8()).isEqualTo("hola mundo");
    }

    @Test
    void payloadAsUtf8_invalidUtf8_returnsHexFallback() {
        byte[] invalidUtf8 = new byte[]{(byte) 0xC3, (byte) 0x28};

        PubSubIncomingMessage msg = new PubSubIncomingMessage("m2", Instant.EPOCH, invalidUtf8, Map.of());

        String rendered = msg.payloadAsUtf8();
        assertThat(rendered).isEqualTo("0xc328");
    }

    @Test
    void payloadAsUtf8_emptyPayload_returnsEmptyString() {
        PubSubIncomingMessage msg = new PubSubIncomingMessage("m3", Instant.EPOCH, new byte[0], Map.of());

        assertThat(msg.payloadAsUtf8()).isEmpty();
    }

    @Test
    void payloadAsUtf8_nullPayload_returnsEmptyString() {
        PubSubIncomingMessage msg = new PubSubIncomingMessage("m4", Instant.EPOCH, null, Map.of());

        assertThat(msg.payloadAsUtf8()).isEmpty();
    }
}
