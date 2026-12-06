package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.MessageSender;
import reactor.core.publisher.Mono;

/**
 * Deletes through {@link MessageSender}: a plain chat message through {@code delete(chatId, messageId)}, so a sender
 * that implements only the methods it had before refs, such as a test's mock, still deletes one.
 */
final class MessageDeletes {

    private MessageDeletes() {
    }

    static Mono<Void> delete(MessageSender messageSender, MessageRef message) {
        if (message instanceof MessageRef.Chat(var chatId, var messageId, var businessConnectionId)
            && businessConnectionId == null) {
            return messageSender.delete(chatId, messageId);
        }
        return messageSender.delete(message);
    }
}
