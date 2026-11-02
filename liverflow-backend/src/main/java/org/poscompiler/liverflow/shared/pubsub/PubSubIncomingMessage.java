package org.poscompiler.liverflow.shared.pubsub;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;

/**
 * Immutable snapshot of a Pub/Sub message delivered to a {@link PubSubMessageHandler}.
 *
 * <p>Carries the raw payload bytes verbatim; use {@link #payloadAsUtf8()} to get a lossless
 * UTF-8 rendering (or a hex fallback when the bytes are not valid UTF-8).
 */
public record PubSubIncomingMessage(
        String messageId,
        Instant publishTime,
        byte[] payload,
        Map<String, String> attributes) {

    public String payloadAsUtf8() {
        if (payload == null || payload.length == 0) {
            return "";
        }
        var decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return decoder.decode(ByteBuffer.wrap(payload)).toString();
        } catch (CharacterCodingException ex) {
            return "0x" + HexFormat.of().formatHex(payload);
        }
    }
}
