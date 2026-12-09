package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.ChatUnavailableException;
import io.github.baevkir.sessionbot.MessageKindMismatchException;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import io.github.baevkir.sessionbot.TelegramCallException;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

/**
 * Turns a failed Telegram call into the {@link TelegramCallException} type that says what happened. Telegram has no
 * structured reasons beyond the error code, so its description is matched case-insensitively as a substring.
 */
public final class TelegramCallClassifier {

    private static final int FORBIDDEN = 403;
    private static final List<String> KIND_MISMATCH = List.of(
        "there is no text in the message to edit", "there is no caption in the message to edit",
        "there is no live location in the message to edit", "message media can't be edited",
        "can't change media type in the album");
    private static final List<String> MESSAGE_UNAVAILABLE = List.of(
        "message to edit not found", "message can't be edited", "message can't be deleted", "message_id_invalid");
    private static final String CHAT_NOT_FOUND = "chat not found";
    private static final String NOT_MODIFIED = "message is not modified";
    private static final String ALREADY_DELETED = "message to delete not found";

    private TelegramCallClassifier() {
    }

    public static TelegramCallException classify(PartialBotApiMethod<?> method, String chatId, Throwable error) {
        if (error instanceof TelegramCallException classified) {
            return classified;
        }
        Integer errorCode = null;
        String description = null;
        Duration retryAfter = null;
        if (error instanceof TelegramApiRequestException answer && answer.getErrorCode() != null
            && answer.getErrorCode() != 0) {
            errorCode = answer.getErrorCode();
            description = answer.getApiResponse();
            if (answer.getParameters() != null && answer.getParameters().getRetryAfter() != null) {
                retryAfter = Duration.ofSeconds(answer.getParameters().getRetryAfter());
            }
        }
        String text = lowerCase(description);
        if (KIND_MISMATCH.stream().anyMatch(text::contains)) {
            return new MessageKindMismatchException(method, chatId, errorCode, description, retryAfter, error);
        }
        if (MESSAGE_UNAVAILABLE.stream().anyMatch(text::contains)) {
            return new MessageUnavailableException(method, chatId, errorCode, description, retryAfter, error);
        }
        if (Integer.valueOf(FORBIDDEN).equals(errorCode) || text.contains(CHAT_NOT_FOUND)) {
            return new ChatUnavailableException(method, chatId, errorCode, description, retryAfter, error);
        }
        return new TelegramCallException(method, chatId, errorCode, description, retryAfter, error);
    }

    public static String chatIdOf(PartialBotApiMethod<?> method) {
        try {
            Object chatId = method.getClass().getMethod("getChatId").invoke(method);
            return chatId == null ? null : String.valueOf(chatId);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
    }

    static boolean isNotModified(TelegramCallException failure) {
        return lowerCase(failure.getDescription()).contains(NOT_MODIFIED);
    }

    static boolean isAlreadyDeleted(TelegramCallException failure) {
        return lowerCase(failure.getDescription()).contains(ALREADY_DELETED);
    }

    private static String lowerCase(String description) {
        return description == null ? "" : description.toLowerCase(Locale.ROOT);
    }
}
