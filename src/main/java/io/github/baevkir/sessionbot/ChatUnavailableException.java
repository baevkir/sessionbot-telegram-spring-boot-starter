package io.github.baevkir.sessionbot;

import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;

import java.time.Duration;

/** Telegram refused the chat itself: the bot is blocked or removed, or the chat does not exist. */
public class ChatUnavailableException extends TelegramCallException {

    public ChatUnavailableException(PartialBotApiMethod<?> method, String chatId, Integer errorCode,
                                    String description, Duration retryAfter, Throwable cause) {
        super(method, chatId, errorCode, description, retryAfter, cause);
    }
}
