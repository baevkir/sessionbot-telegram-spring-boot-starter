package io.github.baevkir.sessionbot.testing;

import io.github.baevkir.sessionbot.ChatUnavailableException;
import io.github.baevkir.sessionbot.MessageExecutor;
import io.github.baevkir.sessionbot.MessageKindMismatchException;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import io.github.baevkir.sessionbot.TelegramCallException;
import io.github.baevkir.sessionbot.internal.ExecutorMessageSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;
import reactor.test.StepVerifier;

import java.net.SocketTimeoutException;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

class TelegramResponsesTest {

    private final SendMessage card = SendMessage.builder().chatId("42").text("card").build();
    private final EditMessageText edit = EditMessageText.builder().chatId("42").messageId(7).text("x").build();

    private MessageExecutor executor;
    private MessageSender sender;

    @BeforeEach
    void setUp() {
        executor = Mockito.mock(MessageExecutor.class);
        sender = new ExecutorMessageSender(executor);
    }

    @DisplayName("a refusal carries Telegram's error code and description, as telegrambots throws it")
    @Test
    void aRefusalCarriesTheAnswer() {
        TelegramApiRequestException refusal = TelegramResponses.chatGone();

        assertThat(refusal.getErrorCode()).isEqualTo(403);
        assertThat(refusal.getApiResponse()).isEqualTo("Forbidden: bot was blocked by the user");
        assertThat(refusal.getParameters()).isNull();
    }

    @DisplayName("a rate limit carries retry_after in seconds")
    @Test
    void aRateLimitCarriesItsDelay() {
        TelegramApiRequestException refusal = TelegramResponses.rateLimited(Duration.ofSeconds(7));

        assertThat(refusal.getErrorCode()).isEqualTo(429);
        assertThat(refusal.getApiResponse()).isEqualTo("Too Many Requests: retry after 7");
        assertThat(refusal.getParameters().getRetryAfter()).isEqualTo(7);
    }

    @DisplayName("a rate limit is a positive whole number of seconds, as Telegram's retry_after")
    @Test
    void aRateLimitIsWholeSeconds() {
        assertThatThrownBy(() -> TelegramResponses.rateLimited(Duration.ofMillis(1500)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TelegramResponses.rateLimited(Duration.ZERO))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TelegramResponses.rateLimited(null)).isInstanceOf(NullPointerException.class);
    }

    @DisplayName("a refusal has an error code, or it would read as no answer at all")
    @Test
    void aRefusalHasAnErrorCode() {
        assertThatThrownBy(() -> TelegramResponses.refused(0, "Bad Request: chat not found"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TelegramResponses.refused(400, null)).isInstanceOf(NullPointerException.class);
    }

    @DisplayName("no answer is a client failure, not Telegram's refusal")
    @Test
    void noAnswerIsAClientFailure() {
        TelegramApiException noAnswer = TelegramResponses.noAnswer();

        assertThat(noAnswer).isExactlyInstanceOf(TelegramApiException.class)
            .hasCauseInstanceOf(SocketTimeoutException.class);
    }

    @DisplayName("each call makes a new exception")
    @Test
    void eachCallMakesANewException() {
        assertThat(TelegramResponses.messageGone()).isNotSameAs(TelegramResponses.messageGone());
    }

    @DisplayName("the sender completes an edit answered notModified")
    @Test
    void theSenderCompletesAnUnchangedEdit() throws Exception {
        doThrow(TelegramResponses.notModified()).when(executor).executeOrThrow(any());

        StepVerifier.create(sender.edit(edit)).verifyComplete();
    }

    @DisplayName("the sender completes a delete answered alreadyDeleted")
    @Test
    void theSenderCompletesADeleteOfAGoneMessage() throws Exception {
        doThrow(TelegramResponses.alreadyDeleted()).when(executor).executeOrThrow(any());

        StepVerifier.create(sender.delete("42", 7)).verifyComplete();
    }

    @DisplayName("the sender fails an edit answered messageGone with MessageUnavailableException")
    @Test
    void theSenderFailsAnEditOfAGoneMessage() throws Exception {
        doThrow(TelegramResponses.messageGone()).when(executor).executeOrThrow(any());

        StepVerifier.create(sender.edit(edit)).expectError(MessageUnavailableException.class).verify();
    }

    @DisplayName("the sender fails an edit answered kindMismatch with MessageKindMismatchException")
    @Test
    void theSenderFailsAnEditOfAMessageOfAnotherKind() throws Exception {
        doThrow(TelegramResponses.kindMismatch()).when(executor).executeOrThrow(any());

        StepVerifier.create(sender.edit(edit)).expectError(MessageKindMismatchException.class).verify();
    }

    @DisplayName("the sender fails a send answered chatGone with ChatUnavailableException")
    @Test
    void theSenderFailsASendToAGoneChat() throws Exception {
        doThrow(TelegramResponses.chatGone()).when(executor).executeOrThrow(any());

        StepVerifier.create(sender.send(card)).expectError(ChatUnavailableException.class).verify();
    }

    @DisplayName("the sender fails a send answered noAnswer with a TelegramCallException that has no code")
    @Test
    void theSenderFailsASendWithNoAnswer() throws Exception {
        doThrow(TelegramResponses.noAnswer()).when(executor).executeOrThrow(any());

        StepVerifier.create(sender.send(card))
            .expectErrorSatisfies(error -> {
                assertThat(error).isExactlyInstanceOf(TelegramCallException.class);
                assertThat(((TelegramCallException) error).getErrorCode()).isNull();
            })
            .verify();
    }
}
