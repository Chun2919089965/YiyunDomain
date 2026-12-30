/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.SERVER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.core.id.UuidV7;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.network.OutboxMessage;
import cn.chlchun.yiyundomain.network.EnvelopeCodec.RejectedException;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class EnvelopeCodecTest {

    private static final ServerId OTHER = new ServerId("other");
    private final EnvelopeCodec codec = new EnvelopeCodec("0123456789abcdef");
    private final Envelope envelope = new Envelope(UuidV7.next(), SERVER, null, NOW, new Message.DirectoryRequest());

    @Test
    void onlyTheHoldersOfTheSecretCanSend() throws RejectedException {
        String text = codec.encode(envelope);
        assertEquals(envelope, codec.decode(text, OTHER));
        assertNull(codec.decode(text, SERVER), "自己发出的");
        assertThrows(RejectedException.class, () -> new EnvelopeCodec("0123456789abcdeF").decode(text, OTHER));
        assertThrows(RejectedException.class, () -> codec.decode(text.replace("survival", "survivaI"), OTHER));
        assertThrows(RejectedException.class, () -> codec.decode("", OTHER));
        assertThrows(IllegalArgumentException.class, () -> new EnvelopeCodec("short"));
    }

    @Test
    void messagesForOthersAndOtherVersionsAreNotHandled() throws RejectedException {
        assertEquals(1, EnvelopeCodec.PROTOCOL);
        assertNull(codec.decode(codec.encode(new Envelope(ALICE, SERVER, new ServerId("third"), NOW, envelope.body())), OTHER));
        String body = codec.encode(envelope).substring(64).replace("\"v\":" + EnvelopeCodec.PROTOCOL, "\"v\":" + (EnvelopeCodec.PROTOCOL + 1));
        assertThrows(RejectedException.class, () -> codec.decode(codec.sign(body) + body, OTHER));
    }

    @Test
    void oldSignedMessagesCannotBeMistakenForTheNewBaseline() throws RejectedException {
        var current = new OutboxMessage(envelope.id(), SERVER, codec.encode(envelope), NOW);
        codec.validateForPublish(current);
        assertEquals(envelope, codec.decodeStored(current, OTHER));
        String json = current.payload().substring(64);
        String marker = "\"format\":\"yiyundomain:v1/network\",";
        assertTrue(json.contains(marker));
        String previous = json.replace("yiyundomain:v1/network", "yiyundomain");
        for (String invalid : java.util.List.of(json.replace(marker, ""), json.replace("yiyundomain:v1/network", "yiyundomain:beta9/network"), json.replace("yiyundomain:v1/network", "yiyundomain:network"), previous, previous.replace("\"v\":1", "\"v\":2"),
                json.replace("\"v\":1", "\"v\":2"), json.replace("\"v\":1", "\"v\":1.5"), json.replace("\"v\":1", "\"v\":\"1\""))) {
            var message = new OutboxMessage(envelope.id(), SERVER, codec.sign(invalid) + invalid, NOW);
            assertThrows(RejectedException.class, () -> codec.decode(message.payload(), OTHER));
            assertThrows(RejectedException.class, () -> codec.validateForPublish(message));
            assertThrows(RejectedException.class, () -> codec.decodeStored(message, OTHER));
        }
        assertThrows(RejectedException.class, () -> codec.validateForPublish(new OutboxMessage(ALICE, SERVER, current.payload(), NOW)));
        assertThrows(RejectedException.class, () -> codec.validateForPublish(new OutboxMessage(envelope.id(), SERVER, current.payload() + " ", NOW)));
    }

    @Test
    void replaysAreRefusedForLongerThanTheClockWindow() {
        MovingClock clock = new MovingClock(NOW);
        ReplayGuard guard = new ReplayGuard(clock);
        assertTrue(guard.isTimely(envelope));
        assertTrue(guard.accept(envelope.id()));
        assertFalse(guard.accept(envelope.id()));
        clock.advance(ReplayGuard.WINDOW);
        assertTrue(guard.isTimely(envelope));
        assertFalse(guard.accept(envelope.id()));
        clock.advance(Duration.ofSeconds(1));
        assertFalse(guard.isTimely(envelope));
    }
}
