package io.github.baevkir.sessionbot;

import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;

import java.time.Duration;

/**
 * Telegram refused the edit because the message is of another kind (a photo edited as text, say), so the message
 * stays as it was; sending a fresh one in its place is safe.
 */
public class MessageKindMismatchException extends MessageUnavailableException {

    public MessageKindMismatchException(PartialBotApiMethod<?> method, String chatId, Integer errorCode,
                                        String description, Duration retryAfter, Throwable cause) {
        super(method, chatId, errorCode, description, retryAfter, cause);
    }
}
