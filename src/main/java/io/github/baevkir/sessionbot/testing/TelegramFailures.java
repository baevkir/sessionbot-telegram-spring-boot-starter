package io.github.baevkir.sessionbot.testing;

import io.github.baevkir.sessionbot.ChatUnavailableException;
import io.github.baevkir.sessionbot.MessageKindMismatchException;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import io.github.baevkir.sessionbot.TelegramCallException;
import io.github.baevkir.sessionbot.internal.TelegramCallClassifier;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import java.time.Duration;
import java.util.Objects;

/**
 * The failures a {@link MessageSender} call ends with, for a test that stubs one: each is a {@link TelegramResponses}
 * answer read by the sender's own rules, in the method's chat.
 */
public final class TelegramFailures {

    private TelegramFailures() {
    }

    /** The message is gone, so sending a fresh one is safe. */
    public static MessageUnavailableException messageGone(PartialBotApiMethod<?> method) {
        return (MessageUnavailableException) failure(method, TelegramResponses.messageGone());
    }

    /** An edit of a message of another kind, which stays as it was, so sending a fresh one is safe. */
    public static MessageKindMismatchException kindMismatch(PartialBotApiMethod<?> method) {
        return (MessageKindMismatchException) failure(method, TelegramResponses.kindMismatch());
    }

    /** The user blocked the bot. */
    public static ChatUnavailableException chatGone(PartialBotApiMethod<?> method) {
        return (ChatUnavailableException) failure(method, TelegramResponses.chatGone());
    }

    /** Telegram never answered: no error code, and the call may still have landed. */
    public static TelegramCallException noAnswer(PartialBotApiMethod<?> method) {
        return failure(method, TelegramResponses.noAnswer());
    }

    /** A 429 whose {@link TelegramCallException#getRetryAfter} is {@code retryAfter}, in whole seconds. */
    public static TelegramCallException rateLimited(PartialBotApiMethod<?> method, Duration retryAfter) {
        return failure(method, TelegramResponses.rateLimited(retryAfter));
    }

    /** Any other answer, as the sender types it: a 403 is a {@link ChatUnavailableException}, for one. */
    public static TelegramCallException refused(PartialBotApiMethod<?> method, int errorCode, String description) {
        return failure(method, TelegramResponses.refused(errorCode, description));
    }

    /** An edit that changes nothing, as {@code execute} fails; {@code edit} completes instead. */
    public static TelegramCallException notModified(PartialBotApiMethod<?> method) {
        return failure(method, TelegramResponses.notModified());
    }

    /** A delete of a message already gone, as {@code execute} fails; {@code delete} completes instead. */
    public static TelegramCallException alreadyDeleted(PartialBotApiMethod<?> method) {
        return failure(method, TelegramResponses.alreadyDeleted());
    }

    private static TelegramCallException failure(PartialBotApiMethod<?> method, TelegramApiException response) {
        Objects.requireNonNull(method, "method");
        return TelegramCallClassifier.classify(method, TelegramCallClassifier.chatIdOf(method), response);
    }
}
