package io.github.baevkir.sessionbot;

import io.github.baevkir.sessionbot.internal.TimedMessageSender;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMediaGroup;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import reactor.core.publisher.Mono;

import java.io.Serializable;
import java.time.Duration;
import java.util.Collection;
import java.util.List;

/**
 * Sends, edits and deletes messages and says what happened. Each {@code Mono} is cold (nothing is sent until it is
 * subscribed), runs on {@code boundedElastic}, completes on success and fails with a {@link TelegramCallException}
 * or one of its subtypes. There is no timeout beyond the HTTP client's unless {@link #withTimeout} sets one. The
 * starter's sender runs the calls that change one message (an edit, a delete of it, an edit or delete passed to
 * {@link #execute}) one at a time, in the order they are subscribed; a waiting edit that a newer edit of that message
 * replaces completes empty, without a call.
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

    /**
     * Deletes several messages of one chat with deleteMessages, 100 per call. Empty: no call. One Telegram keeps
     * (over 48 hours old) does not stop the others: they are deleted, then it fails with a
     * {@link MessageUnavailableException} whose method is a {@code DeleteMessages} of the ids kept.
     */
    Mono<Void> delete(String chatId, Collection<Integer> messageIds);

    /**
     * Sends a message and says what it gave, so a send without a message (a reply only the tapper sees) works too.
     * The default wraps {@link #send}.
     */
    default Mono<SentMessage> sendWithResult(PartialBotApiMethod<Message> method) {
        return send(method).map(SentMessage::of);
    }

    /** Deletes a message of any kind with its own method. One already gone completes; an inline one makes no call. */
    default Mono<Void> delete(MessageRef ref) {
        if (ref instanceof MessageRef.Chat chat && chat.businessConnectionId() == null) {
            return delete(chat.chatId(), chat.messageId());
        }
        return ref.delete().map(method -> execute(method).then()).orElseGet(Mono::empty);
    }

    /** Any other method, with the same failure types and no success remapping. */
    <T extends Serializable> Mono<T> execute(PartialBotApiMethod<T> method);

    /**
     * This sender with each call bounded by {@code timeout}, which must be positive. A call with no answer by then
     * fails with a plain {@link TelegramCallException}, as one Telegram never answered, and may still have landed.
     */
    default MessageSender withTimeout(Duration timeout) {
        return new TimedMessageSender(this, timeout);
    }

    /**
     * This sender with its failures logged at DEBUG, for a caller that reports them itself; the failures it returns
     * are the same. The default is this sender, whose logging is its own.
     */
    default MessageSender quiet() {
        return this;
    }
}
