package org.poscompiler.liverflow.shared.core.model;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;

/**
 * Core (domain) record of an incoming Pub/Sub message handed to the ingestion use case.
 * Carries only the raw bytes plus delivery metadata — no GCP-specific wrapper, no ack handle,
 * no infrastructure dependency.
 *
 * <p><strong>Coexistence with {@code pubsub.PubSubIncomingMessage}</strong> (design D4):
 * Fase 1 of the hexagonal refactor leaves the pubsub framework (invariant #1) intact —
 * {@code PubSubIncomingMessage} remains the type that the framework hands to each handler.
 * This core type is isomorphic (same four fields, same {@code payloadAsUtf8()} semantics)
 * but lives in the domain so {@code core.port.in.IngestEventUseCase} can be depended on
 * from anywhere without pulling in {@code pubsub/*}. The thin handler of Fase 4 translates
 * {@code PubSubIncomingMessage → IncomingMessage} at the edge (one line) and the duplicate
 * disappears when the pubsub record is removed.
 *
 * @param messageId   Pub/Sub-assigned unique id of this delivery attempt.
 * @param publishTime moment the message was accepted by the Pub/Sub broker.
 * @param payload     raw bytes of the message body; may be {@code null} or empty.
 * @param attributes  user-attached key/value headers; never {@code null} but may be empty.
 */
public record IncomingMessage(
        String messageId,
        Instant publishTime,
        byte[] payload,
        Map<String, String> attributes) {

    /**
     * Lossless UTF-8 rendering of {@link #payload}. Returns {@code "0x" + <hex>} as a
     * defensive fallback when the bytes are not valid UTF-8 (binary payloads, truncated
     * frames, encoding bugs upstream), never throws. Mirrors {@code PubSubIncomingMessage}
     * exactly so the two can coexist until Fase 4 collapses them into one.
     */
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
