package io.github.baevkir.sessionbot;

import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import java.io.Serializable;

/**
 * Executes a single outbound Telegram method and returns its API result (e.g. the sent
 * {@link org.telegram.telegrambots.meta.api.objects.message.Message}). The likeliest
 * custom-override point for a consuming app, hence an interface.
 *
 * <p>Contract: {@link #execute} never throws. The implementation reports a failure (the default logs
 * it) and returns {@code null}, so one rejected message cannot break a chat's conversation.
 * {@link #executeOrThrow} throws instead, so the reason reaches the caller. An implementation that
 * {@link MessageSender} uses should override both and let Telegram's exception through: the default
 * {@code executeOrThrow} can only say that there was no result.
 */
public interface MessageExecutor {
    <T extends Serializable> T execute(PartialBotApiMethod<T> message);

    /** Like {@link #execute}, but a failure is thrown, so its reason reaches the caller; never returns {@code null}. */
    default <T extends Serializable> T executeOrThrow(PartialBotApiMethod<T> method) throws TelegramApiException {
        T result = execute(method);
        if (result == null) {
            throw new TelegramApiException("No result for " + method.getMethod());
        }
        return result;
    }

    /**
     * Sends a message and says what it gave: the message, or a callback-only success without one (a reply only the
     * tapper sees). The default goes through {@link #executeOrThrow}, which cannot send a callback-only reply.
     */
    default SentMessage sendOrThrow(PartialBotApiMethod<Message> method) throws TelegramApiException {
        return SentMessage.of(executeOrThrow(method));
    }
}
