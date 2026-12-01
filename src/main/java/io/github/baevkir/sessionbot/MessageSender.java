package io.github.baevkir.sessionbot;

import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMediaGroup;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import reactor.core.publisher.Mono;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;

/**
 * Sends, edits and deletes messages and says what happened. Each {@code Mono} is cold (nothing is sent until it is
 * subscribed), runs on {@code boundedElastic}, completes on success and fails with a {@link TelegramCallException}
 * or one of its subtypes. There is no timeout of its own beyond the HTTP client's.
 */
public interface MessageSender {

    /** Sends a message of any kind that answers with a Message: text, photo, document, video, ... */
    Mono<Message> send(PartialBotApiMethod<Message> method);

    /** Sends an album; one Message per item, in order. */
    Mono<List<Message>> sendMediaGroup(SendMediaGroup group);

    /** Edits a message: text, caption, reply markup, media, ... "Not modified" completes normally. */
    Mono<Void> edit(PartialBotApiMethod<? extends Serializable> edit);

    /** Deletes one message. One that is already gone completes normally; a {@code null} id makes no call. */
    Mono<Void> delete(String chatId, Integer messageId);

    /** Deletes several messages of one chat with deleteMessages, 100 per call. Empty: no call. */
    Mono<Void> delete(String chatId, Collection<Integer> messageIds);

    /** Any other method, with the same failure types and no success remapping. */
    <T extends Serializable> Mono<T> execute(PartialBotApiMethod<T> method);
}
