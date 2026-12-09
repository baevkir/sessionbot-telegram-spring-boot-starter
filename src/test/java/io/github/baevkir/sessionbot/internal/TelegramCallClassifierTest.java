package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.ChatUnavailableException;
import io.github.baevkir.sessionbot.MessageKindMismatchException;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import io.github.baevkir.sessionbot.TelegramCallException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.telegram.telegrambots.meta.api.methods.GetMe;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.ApiResponse;
import org.telegram.telegrambots.meta.api.objects.ResponseParameters;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;

import java.io.IOException;
import java.time.Duration;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class TelegramCallClassifierTest {

    private static final String NOT_MODIFIED =
        "Bad Request: message is not modified: specified new message content and reply markup are exactly the same";

    private final EditMessageText edit = EditMessageText.builder().chatId("42").messageId(7).text("x").build();

    @DisplayName("each Telegram answer becomes the failure type that says what happened")
    @ParameterizedTest(name = "{0} {1} -> {2}")
    @MethodSource("answers")
    void classifiesEachTelegramAnswer(int code, String description, Class<?> expected) {
        TelegramCallException failure = TelegramCallClassifier.classify(edit, "42", answer(code, description, null));

        assertThat(failure).isExactlyInstanceOf(expected);
    }

    @DisplayName("an edit Telegram refuses because the message is of another kind is a kind mismatch")
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"Bad Request: there is no text in the message to edit",
        "Bad Request: there is no caption in the message to edit",
        "Bad Request: there is no live location in the message to edit",
        "Bad Request: message media can't be edited", "Bad Request: can't change media type in the album"})
    void aMessageOfAnotherKindIsAMismatch(String description) {
        TelegramCallException failure = TelegramCallClassifier.classify(edit, "42", answer(400, description, null));

        assertThat(failure).isExactlyInstanceOf(MessageKindMismatchException.class);
    }

    @DisplayName("a message that can't be edited stays unavailable, since Telegram says so of another's message too")
    @Test
    void aMessageThatCannotBeEditedIsNoMismatch() {
        TelegramCallException failure = TelegramCallClassifier.classify(edit, "42",
            answer(400, "Bad Request: message can't be edited", null));

        assertThat(failure).isExactlyInstanceOf(MessageUnavailableException.class);
    }

    @DisplayName("a failure carries the call and Telegram's answer")
    @Test
    void carriesTheAnswer() {
        var cause = answer(429, "Too Many Requests: retry after 7", 7);

        TelegramCallException failure = TelegramCallClassifier.classify(edit, "42", cause);

        assertThat(failure.getErrorCode()).isEqualTo(429);
        assertThat(failure.getDescription()).isEqualTo("Too Many Requests: retry after 7");
        assertThat(failure.getRetryAfter()).isEqualTo(Duration.ofSeconds(7));
        assertThat(failure.getMethod()).isSameAs(edit);
        assertThat(failure.getChatId()).isEqualTo("42");
        assertThat(failure.getCause()).isSameAs(cause);
        assertThat(failure.getMessage()).isEqualTo("editmessagetext failed in chat 42: Too Many Requests: retry after 7");
    }

    @DisplayName("a call Telegram never answered has no code, description or retry delay")
    @Test
    void noAnswerHasNoCodeOrDescription() {
        var timeouts = Stream.of(
            new TelegramApiException("connect timed out", new IOException()),
            new TelegramApiRequestException("Unable to execute", new IOException()));

        timeouts.forEach(timeout -> {
            TelegramCallException failure = TelegramCallClassifier.classify(edit, "42", timeout);

            assertThat(failure).isExactlyInstanceOf(TelegramCallException.class);
            assertThat(failure.getErrorCode()).isNull();
            assertThat(failure.getDescription()).isNull();
            assertThat(failure.getRetryAfter()).isNull();
        });
    }

    @DisplayName("any other throwable is wrapped as a plain TelegramCallException")
    @Test
    void anyOtherThrowableIsWrapped() {
        var boom = new IllegalStateException("boom");

        TelegramCallException failure = TelegramCallClassifier.classify(edit, "42", boom);

        assertThat(failure).isExactlyInstanceOf(TelegramCallException.class);
        assertThat(failure.getCause()).isSameAs(boom);
    }

    @DisplayName("a failure that is already classified passes through unchanged")
    @Test
    void aClassifiedFailurePassesThrough() {
        var classified = new ChatUnavailableException(edit, "42", 403, "Forbidden: bot was blocked by the user", null, null);

        assertThat(TelegramCallClassifier.classify(edit, "42", classified)).isSameAs(classified);
    }

    @DisplayName("the chat id is read from a method that has one")
    @Test
    void chatIdIsReadFromTheMethod() {
        assertThat(TelegramCallClassifier.chatIdOf(SendMessage.builder().chatId("42").text("x").build())).isEqualTo("42");
        assertThat(TelegramCallClassifier.chatIdOf(GetMe.builder().build())).isNull();
    }

    @DisplayName("the two answers that mean the edit or the delete is already done are recognised")
    @Test
    void recognisesTheTwoSuccessAnswers() {
        var notModified = TelegramCallClassifier.classify(edit, "42", answer(400, NOT_MODIFIED, null));
        var alreadyDeleted = TelegramCallClassifier.classify(edit, "42", answer(400, "Bad Request: message to delete not found", null));

        assertThat(TelegramCallClassifier.isNotModified(notModified)).isTrue();
        assertThat(TelegramCallClassifier.isNotModified(alreadyDeleted)).isFalse();
        assertThat(TelegramCallClassifier.isAlreadyDeleted(alreadyDeleted)).isTrue();
        assertThat(TelegramCallClassifier.isAlreadyDeleted(notModified)).isFalse();
    }

    private static Stream<Arguments> answers() {
        return Stream.of(
            Arguments.of(400, "Bad Request: message to edit not found", MessageUnavailableException.class),
            Arguments.of(400, "Bad Request: message can't be edited", MessageUnavailableException.class),
            Arguments.of(400, "Bad Request: message can't be deleted for everyone", MessageUnavailableException.class),
            Arguments.of(400, "Bad Request: MESSAGE_ID_INVALID", MessageUnavailableException.class),
            Arguments.of(400, "bad request: MESSAGE TO EDIT NOT FOUND", MessageUnavailableException.class),
            Arguments.of(403, "Forbidden: bot was blocked by the user", ChatUnavailableException.class),
            Arguments.of(403, "Forbidden: bot can't initiate conversation with a user", ChatUnavailableException.class),
            Arguments.of(400, "Bad Request: chat not found", ChatUnavailableException.class),
            Arguments.of(400, NOT_MODIFIED, TelegramCallException.class),
            Arguments.of(400, "Bad Request: message to delete not found", TelegramCallException.class),
            Arguments.of(500, "Internal Server Error", TelegramCallException.class));
    }

    private static TelegramApiRequestException answer(int code, String description, Integer retryAfter) {
        var response = ApiResponse.builder().ok(false).errorCode(code).errorDescription(description)
            .parameters(retryAfter == null ? null : new ResponseParameters(null, retryAfter)).build();
        return new TelegramApiRequestException("Error executing", response);
    }
}
