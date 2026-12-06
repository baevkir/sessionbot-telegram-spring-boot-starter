package io.github.baevkir.sessionbot;

import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.message.SendMessageResult;

import java.util.Objects;
import java.util.Optional;

/** What a send gave: the message sent, or a callback-only success (a reply only the tapper sees), which has none. */
@EqualsAndHashCode
@ToString
public final class SentMessage {

    private final Message message;

    private SentMessage(Message message) {
        this.message = message;
    }

    public static SentMessage of(SendMessageResult result) {
        return new SentMessage(Objects.requireNonNull(result, "result").getMessage());
    }

    public static SentMessage of(Message message) {
        return new SentMessage(Objects.requireNonNull(message, "message"));
    }

    /** Whether Telegram answered with no message: a reply only the tapper sees. */
    public boolean callbackOnly() {
        return message == null;
    }

    public Optional<Message> message() {
        return Optional.ofNullable(message);
    }

    /** The sent message's ref; empty for a callback-only reply. */
    public Optional<MessageRef> ref() {
        return message().map(MessageRef::of);
    }
}
