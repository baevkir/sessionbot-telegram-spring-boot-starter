package io.github.baevkir.sessionbot.testing;

import org.telegram.telegrambots.meta.api.objects.ApiResponse;
import org.telegram.telegrambots.meta.api.objects.ResponseParameters;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;

import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.Objects;

/**
 * Telegram's answers as telegrambots throws them, for a test that stubs a {@code TelegramClient} or a
 * {@code MessageExecutor}. Each call makes a new exception.
 */
public final class TelegramResponses {

    private static final int BAD_REQUEST = 400;
    private static final int FORBIDDEN = 403;
    private static final int TOO_MANY_REQUESTS = 429;

    private TelegramResponses() {
    }

    /** 400: the message to edit is gone. */
    public static TelegramApiRequestException messageGone() {
        return refused(BAD_REQUEST, "Bad Request: message to edit not found");
    }

    /** 400: an edit of a message of another kind, here text edited into a photo. */
    public static TelegramApiRequestException kindMismatch() {
        return refused(BAD_REQUEST, "Bad Request: there is no text in the message to edit");
    }

    /** 403: the user blocked the bot. */
    public static TelegramApiRequestException chatGone() {
        return refused(FORBIDDEN, "Forbidden: bot was blocked by the user");
    }

    /** 400: an edit that changes nothing. */
    public static TelegramApiRequestException notModified() {
        return refused(BAD_REQUEST, "Bad Request: message is not modified: "
            + "specified new message content and reply markup are exactly the same");
    }

    /** 400: a delete of a message that is already gone. */
    public static TelegramApiRequestException alreadyDeleted() {
        return refused(BAD_REQUEST, "Bad Request: message to delete not found");
    }

    /** 429 with {@code retry_after}, which Telegram gives in whole seconds. */
    public static TelegramApiRequestException rateLimited(Duration retryAfter) {
        Objects.requireNonNull(retryAfter, "retryAfter");
        if (retryAfter.isZero() || retryAfter.isNegative() || retryAfter.getNano() != 0) {
            throw new IllegalArgumentException("retry_after is a positive whole number of seconds, not " + retryAfter);
        }
        long seconds = retryAfter.toSeconds();
        return answer(TOO_MANY_REQUESTS, "Too Many Requests: retry after " + seconds,
            new ResponseParameters(null, Math.toIntExact(seconds)));
    }

    /** Any other answer. The error code must be positive: one without is read as no answer at all. */
    public static TelegramApiRequestException refused(int errorCode, String description) {
        if (errorCode <= 0) {
            throw new IllegalArgumentException("An error code is positive, not " + errorCode);
        }
        return answer(errorCode, Objects.requireNonNull(description, "description"), null);
    }

    /** No answer: the request timed out, as the HTTP client reports it. */
    public static TelegramApiException noAnswer() {
        return new TelegramApiException("Unable to execute method", new SocketTimeoutException("timeout"));
    }

    private static TelegramApiRequestException answer(int errorCode, String description,
                                                      ResponseParameters parameters) {
        var response = ApiResponse.builder().ok(false).errorCode(errorCode).errorDescription(description)
            .parameters(parameters).build();
        return new TelegramApiRequestException("Error executing query", response);
    }
}
