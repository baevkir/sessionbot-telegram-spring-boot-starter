package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.TelegramCallException;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.methods.send.SendMediaGroup;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.media.InputMediaPhoto;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class TimedMessageSenderTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Duration JUST_BEFORE = TIMEOUT.minusMillis(1);

    private final SendMessage card = SendMessage.builder().chatId("42").text("card").build();
    private final EditMessageText edit = EditMessageText.builder().chatId("42").messageId(7).text("x").build();
    private final MessageSender hanging = mock(MessageSender.class, invocation -> Mono.never());

    @DisplayName("a call with no answer in time fails as one Telegram never answered")
    @Test
    void aCallWithNoAnswerInTimeFails() {
        StepVerifier.withVirtualTime(() -> new TimedMessageSender(hanging, TIMEOUT).send(card))
            .expectSubscription()
            .expectNoEvent(JUST_BEFORE)
            .thenAwait(Duration.ofMillis(1))
            .expectErrorSatisfies(error -> {
                assertThat(error).isExactlyInstanceOf(TelegramCallException.class)
                    .hasCauseInstanceOf(TimeoutException.class);
                var failure = (TelegramCallException) error;
                assertThat(failure.getMethod()).isSameAs(card);
                assertThat(failure.getChatId()).isEqualTo("42");
                assertThat(failure.getErrorCode()).isNull();
                assertThat(failure.getDescription()).isNull();
            })
            .verify();
    }

    @DisplayName("an answer in time goes through")
    @Test
    void anAnswerInTimeGoesThrough() {
        var sent = Fixtures.message(42, 500, "card");
        var sender = mock(MessageSender.class);
        when(sender.send(card)).thenReturn(Mono.defer(() -> Mono.just(sent).delayElement(JUST_BEFORE)));

        StepVerifier.withVirtualTime(() -> new TimedMessageSender(sender, TIMEOUT).send(card))
            .thenAwait(JUST_BEFORE)
            .expectNext(sent)
            .verifyComplete();
    }

    @DisplayName("a refusal in time goes through unchanged")
    @Test
    void aRefusalGoesThroughUnchanged() {
        var refusal = new TelegramCallException(card, "42", 400, "Bad Request: chat not found", null, null);
        var sender = mock(MessageSender.class);
        when(sender.send(card)).thenReturn(Mono.error(refusal));

        StepVerifier.create(new TimedMessageSender(sender, TIMEOUT).send(card))
            .expectErrorSatisfies(error -> assertThat(error).isSameAs(refusal))
            .verify();
    }

    @DisplayName("every call is bounded and names its chat")
    @Test
    void everyCallIsBounded() {
        var group = SendMediaGroup.builder().chatId("42")
            .medias(List.of(new InputMediaPhoto("photo-a"), new InputMediaPhoto("photo-b"))).build();
        List<Function<MessageSender, Mono<?>>> calls = List.of(
            sender -> sender.send(card),
            sender -> sender.sendWithResult(card),
            sender -> sender.sendMediaGroup(group),
            sender -> sender.edit(edit),
            sender -> sender.delete("42", 7),
            sender -> sender.delete("42", List.of(7, 8)),
            sender -> sender.delete(MessageRef.ephemeral("42", 8L, 9)),
            sender -> sender.execute(edit));

        for (var call : calls) {
            StepVerifier.withVirtualTime(() -> call.apply(new TimedMessageSender(hanging, TIMEOUT)))
                .expectSubscription()
                .thenAwait(TIMEOUT)
                .expectErrorSatisfies(error -> assertThat(((TelegramCallException) error).getChatId()).isEqualTo("42"))
                .verify();
        }
    }

    @DisplayName("each call goes to the sender's own method, not to the defaults over send and delete")
    @Test
    void eachCallGoesToTheSendersOwnMethod() {
        var sender = mock(MessageSender.class, invocation -> Mono.empty());
        var timed = new TimedMessageSender(sender, TIMEOUT);
        var ref = MessageRef.chat("42", 7);

        StepVerifier.create(timed.sendWithResult(card)).verifyComplete();
        StepVerifier.create(timed.delete(ref)).verifyComplete();

        verify(sender).sendWithResult(card);
        verify(sender).delete(ref);
        verifyNoMoreInteractions(sender);
    }

    @DisplayName("a new timeout replaces the old one rather than nesting in it")
    @Test
    void aNewTimeoutReplacesTheOldOne() {
        StepVerifier.withVirtualTime(() -> new TimedMessageSender(hanging, Duration.ofSeconds(1)).withTimeout(TIMEOUT)
                .send(card))
            .expectSubscription()
            .expectNoEvent(JUST_BEFORE)
            .thenAwait(Duration.ofMillis(1))
            .expectError(TelegramCallException.class)
            .verify();
    }

    @DisplayName("a timeout must be positive")
    @Test
    void aTimeoutMustBePositive() {
        assertThatThrownBy(() -> new TimedMessageSender(hanging, Duration.ZERO))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TimedMessageSender(hanging, Duration.ofSeconds(-1)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TimedMessageSender(hanging, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new OfflineMessageSender().withTimeout(Duration.ZERO))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @DisplayName("the offline sender, which sends nothing, stays itself")
    @Test
    void theOfflineSenderStaysItself() {
        var offline = new OfflineMessageSender();

        assertThat(offline.withTimeout(TIMEOUT)).isSameAs(offline);
        assertThat(offline.quiet()).isSameAs(offline);
    }
}
