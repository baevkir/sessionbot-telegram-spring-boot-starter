package io.github.baevkir.sessionbot;

import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;

import java.time.Duration;

/**
 * A Telegram call that failed: the method, its chat, and Telegram's answer when there was one. A failure Telegram
 * never answered (a network error, a timeout) has no error code or description.
 */
public class TelegramCallException extends RuntimeException {

    private final transient PartialBotApiMethod<?> method;
    private final String chatId;
    private final Integer errorCode;
    private final String description;
    private final Duration retryAfter;

    public TelegramCallException(PartialBotApiMethod<?> method, String chatId, Integer errorCode, String description,
                                 Duration retryAfter, Throwable cause) {
        super(messageOf(method, chatId, description), cause);
        this.method = method;
        this.chatId = chatId;
        this.errorCode = errorCode;
        this.description = description;
        this.retryAfter = retryAfter;
    }

    public PartialBotApiMethod<?> getMethod() {
        return method;
    }

    public String getChatId() {
        return chatId;
    }

    public Integer getErrorCode() {
        return errorCode;
    }

    public String getDescription() {
        return description;
    }

    /** How long Telegram asked to wait before the next call (a 429), or {@code null}. */
    public Duration getRetryAfter() {
        return retryAfter;
    }

    private static String messageOf(PartialBotApiMethod<?> method, String chatId, String description) {
        var message = new StringBuilder(method == null ? "Telegram call" : method.getMethod()).append(" failed");
        if (chatId != null) {
            message.append(" in chat ").append(chatId);
        }
        if (description != null) {
            message.append(": ").append(description);
        }
        return message.toString();
    }
}
