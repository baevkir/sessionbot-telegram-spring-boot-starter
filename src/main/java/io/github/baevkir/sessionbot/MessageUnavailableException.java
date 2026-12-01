package io.github.baevkir.sessionbot;

import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;

import java.time.Duration;

/** Telegram said the message is gone or can no longer be edited or deleted; sending a fresh one is safe. */
public class MessageUnavailableException extends TelegramCallException {

    public MessageUnavailableException(PartialBotApiMethod<?> method, String chatId, Integer errorCode,
                                       String description, Duration retryAfter, Throwable cause) {
        super(method, chatId, errorCode, description, retryAfter, cause);
    }
}
