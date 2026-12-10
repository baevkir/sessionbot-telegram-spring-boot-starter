package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import io.github.baevkir.sessionbot.TelegramCallException;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

/**
 * Deletes through {@link MessageSender}: a plain chat message through {@code delete(chatId, messageId)}, so a sender
 * that implements only the methods it had before refs, such as a test's mock, still deletes one.
 */
@Slf4j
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

    /**
     * Deletes a message whose caller drops its keyboard when Telegram keeps it (one over 48 hours old): that refusal
     * is logged at DEBUG only, any other failure as the default sender logs it.
     */
    static Mono<Void> deleteOrKeep(MessageSender messageSender, MessageRef message) {
        return delete(ExecutorMessageSender.quietOf(messageSender), message)
            .doOnError(TelegramCallException.class, failure -> {
                if (!(failure instanceof MessageUnavailableException)) {
                    ExecutorMessageSender.report(log, failure, false);
                }
            });
    }
}
