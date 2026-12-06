package io.github.baevkir.sessionbot;

import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.objects.message.SendMessageResult;

import static io.github.baevkir.sessionbot.fixtures.Fixtures.CHAT_ID;
import static org.assertj.core.api.Assertions.assertThat;

class SentMessageTest {

    private static final String CHAT = String.valueOf(CHAT_ID);

    @DisplayName("a sent message has its message and its ref")
    @Test
    void aSentMessageHasItsMessageAndRef() {
        var message = Fixtures.message(CHAT_ID, 5, "x");

        var sent = SentMessage.of(SendMessageResult.message(message));

        assertThat(sent.callbackOnly()).isFalse();
        assertThat(sent.message()).contains(message);
        assertThat(sent.ref()).contains(MessageRef.chat(CHAT, 5));
    }

    @DisplayName("a callback-only reply has neither a message nor a ref")
    @Test
    void aCallbackOnlyReplyHasNeitherMessageNorRef() {
        var sent = SentMessage.of(SendMessageResult.callbackSuccess());

        assertThat(sent.callbackOnly()).isTrue();
        assertThat(sent.message()).isEmpty();
        assertThat(sent.ref()).isEmpty();
    }

    @DisplayName("an ephemeral message gives an ephemeral ref")
    @Test
    void anEphemeralMessageGivesAnEphemeralRef() {
        var sent = SentMessage.of(Fixtures.ephemeralMessage(CHAT_ID, 9, Fixtures.user(8L, "member")));

        assertThat(sent.ref()).contains(MessageRef.ephemeral(CHAT, 8L, 9));
    }

    @DisplayName("results of the same message are equal")
    @Test
    void resultsOfTheSameMessageAreEqual() {
        var message = Fixtures.message(CHAT_ID, 5, "x");

        assertThat(SentMessage.of(message)).isEqualTo(SentMessage.of(SendMessageResult.message(message)));
    }
}
