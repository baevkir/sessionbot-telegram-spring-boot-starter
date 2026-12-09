package io.github.baevkir.sessionbot.testing;

import io.github.baevkir.sessionbot.ChatUnavailableException;
import io.github.baevkir.sessionbot.MessageKindMismatchException;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import io.github.baevkir.sessionbot.TelegramCallException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.methods.GetMe;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;

import java.net.SocketTimeoutException;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TelegramFailuresTest {

    private final SendMessage card = SendMessage.builder().chatId("42").text("card").build();
    private final EditMessageText edit = EditMessageText.builder().chatId("42").messageId(7).text("x").build();
    private final DeleteMessage delete = DeleteMessage.builder().chatId("42").messageId(7).build();

    @DisplayName("a gone message is a MessageUnavailableException with Telegram's answer, in the method's chat")
    @Test
    void aGoneMessage() {
        MessageUnavailableException failure = TelegramFailures.messageGone(edit);

        assertThat(failure).isExactlyInstanceOf(MessageUnavailableException.class)
            .hasCauseInstanceOf(TelegramApiRequestException.class);
        assertThat(failure.getMethod()).isSameAs(edit);
        assertThat(failure.getChatId()).isEqualTo("42");
        assertThat(failure.getErrorCode()).isEqualTo(400);
        assertThat(failure.getDescription()).isEqualTo("Bad Request: message to edit not found");
        assertThat(failure.getRetryAfter()).isNull();
    }

    @DisplayName("a message of another kind is a MessageKindMismatchException, a MessageUnavailableException")
    @Test
    void aMessageOfAnotherKind() {
        MessageKindMismatchException failure = TelegramFailures.kindMismatch(edit);

        assertThat(failure).isInstanceOf(MessageUnavailableException.class)
            .hasCauseInstanceOf(TelegramApiRequestException.class);
        assertThat(failure.getMethod()).isSameAs(edit);
        assertThat(failure.getChatId()).isEqualTo("42");
        assertThat(failure.getErrorCode()).isEqualTo(400);
        assertThat(failure.getDescription()).isEqualTo("Bad Request: there is no text in the message to edit");
    }

    @DisplayName("a gone chat is a ChatUnavailableException: the user blocked the bot")
    @Test
    void aGoneChat() {
        ChatUnavailableException failure = TelegramFailures.chatGone(card);

        assertThat(failure).isExactlyInstanceOf(ChatUnavailableException.class);
        assertThat(failure.getChatId()).isEqualTo("42");
        assertThat(failure.getErrorCode()).isEqualTo(403);
        assertThat(failure.getDescription()).isEqualTo("Forbidden: bot was blocked by the user");
    }

    @DisplayName("no answer is a plain TelegramCallException with no code, description or delay")
    @Test
    void noAnswer() {
        TelegramCallException failure = TelegramFailures.noAnswer(card);

        assertThat(failure).isExactlyInstanceOf(TelegramCallException.class);
        assertThat(failure.getCause()).isExactlyInstanceOf(TelegramApiException.class)
            .hasCauseInstanceOf(SocketTimeoutException.class);
        assertThat(failure.getChatId()).isEqualTo("42");
        assertThat(failure.getErrorCode()).isNull();
        assertThat(failure.getDescription()).isNull();
        assertThat(failure.getRetryAfter()).isNull();
    }

    @DisplayName("a rate limit is a plain TelegramCallException that says how long to wait")
    @Test
    void aRateLimit() {
        TelegramCallException failure = TelegramFailures.rateLimited(card, Duration.ofSeconds(7));

        assertThat(failure).isExactlyInstanceOf(TelegramCallException.class);
        assertThat(failure.getErrorCode()).isEqualTo(429);
        assertThat(failure.getDescription()).isEqualTo("Too Many Requests: retry after 7");
        assertThat(failure.getRetryAfter()).isEqualTo(Duration.ofSeconds(7));
    }

    @DisplayName("any other answer gets the type the sender gives it, not the one its maker assumed")
    @Test
    void anyOtherAnswer() {
        TelegramCallException chatNotFound = TelegramFailures.refused(card, 400, "Bad Request: chat not found");
        TelegramCallException badFile = TelegramFailures.refused(card, 400, "Bad Request: wrong file identifier");

        assertThat(chatNotFound).isExactlyInstanceOf(ChatUnavailableException.class);
        assertThat(badFile).isExactlyInstanceOf(TelegramCallException.class);
        assertThat(badFile.getErrorCode()).isEqualTo(400);
        assertThat(badFile.getDescription()).isEqualTo("Bad Request: wrong file identifier");
    }

    @DisplayName("an unchanged edit and a delete of a message already gone are plain refusals, as execute gets them")
    @Test
    void doneAlready() {
        TelegramCallException notModified = TelegramFailures.notModified(edit);
        TelegramCallException alreadyDeleted = TelegramFailures.alreadyDeleted(delete);

        assertThat(notModified).isExactlyInstanceOf(TelegramCallException.class);
        assertThat(notModified.getDescription()).startsWith("Bad Request: message is not modified");
        assertThat(alreadyDeleted).isExactlyInstanceOf(TelegramCallException.class);
        assertThat(alreadyDeleted.getDescription()).isEqualTo("Bad Request: message to delete not found");
        assertThat(alreadyDeleted.getMethod()).isSameAs(delete);
    }

    @DisplayName("a method with no chat gives a failure with no chat id")
    @Test
    void aMethodWithNoChat() {
        var getMe = new GetMe();

        assertThat(TelegramFailures.noAnswer(getMe).getChatId()).isNull();
        assertThat(TelegramFailures.noAnswer(getMe).getMethod()).isSameAs(getMe);
    }

    @DisplayName("a failure needs its method")
    @Test
    void aFailureNeedsItsMethod() {
        assertThatThrownBy(() -> TelegramFailures.messageGone(null)).isInstanceOf(NullPointerException.class);
    }
}
