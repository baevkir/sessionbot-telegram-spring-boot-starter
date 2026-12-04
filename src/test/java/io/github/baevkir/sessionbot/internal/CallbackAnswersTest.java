package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageExecutor;
import io.github.baevkir.sessionbot.UpdateWrapper;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import reactor.test.scheduler.VirtualTimeScheduler;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CallbackAnswersTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(3);

    private MessageExecutor messageExecutor;
    private VirtualTimeScheduler scheduler;
    private CallbackAnswers answers;

    @BeforeEach
    void setUp() {
        messageExecutor = Mockito.mock(MessageExecutor.class);
        scheduler = VirtualTimeScheduler.create();
        answers = new CallbackAnswers(messageExecutor, TIMEOUT, scheduler);
    }

    @DisplayName("a tap is answered once when it is settled")
    @Test
    void aTapIsAnsweredOnceWhenSettled() throws Exception {
        var pending = answers.arrived(tap());

        pending.settle();
        pending.settle();

        assertThat(answered()).singleElement().satisfies(answer -> {
            assertThat(answer.getCallbackQueryId()).isEqualTo("cb-1");
            assertThat(answer.getText()).isNull();
        });
    }

    @DisplayName("a slow tap is answered at its deadline, and not again when it is settled")
    @Test
    void aSlowTapIsAnsweredAtTheDeadline() throws Exception {
        var pending = answers.arrived(tap());

        scheduler.advanceTimeBy(TIMEOUT.minusMillis(1));
        verify(messageExecutor, never()).executeOrThrow(any());
        scheduler.advanceTimeBy(Duration.ofMillis(1));
        pending.settle();

        assertThat(answered()).hasSize(1);
    }

    @DisplayName("a claim of the tap by the command stops the automatic answer")
    @Test
    void aClaimOfTheTapStopsTheAutomaticAnswer() throws Exception {
        var pending = answers.arrived(tap());

        assertThat(pending.claim(answerFor("cb-1"))).isTrue();
        pending.settle();
        scheduler.advanceTimeBy(TIMEOUT);

        verify(messageExecutor, never()).executeOrThrow(any());
    }

    @DisplayName("after the deadline answered the tap, the command's claim is refused")
    @Test
    void aClaimAfterTheDeadlineIsRefused() throws Exception {
        var pending = answers.arrived(tap());

        scheduler.advanceTimeBy(TIMEOUT);

        assertThat(pending.claim(answerFor("cb-1"))).isFalse();
        assertThat(answered()).hasSize(1);
    }

    @DisplayName("an answer to another tap is not a claim of this one")
    @Test
    void anotherTapsAnswerIsNotClaimed() throws Exception {
        var pending = answers.arrived(tap());

        assertThat(pending.claim(answerFor("other"))).isTrue();
        pending.settle();

        assertThat(answered()).hasSize(1);
    }

    @DisplayName("a message owes no answer")
    @Test
    void aMessageOwesNoAnswer() throws Exception {
        var pending = answers.arrived(Fixtures.wrap(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "/order")));

        pending.settle();
        scheduler.advanceTimeBy(TIMEOUT);

        verify(messageExecutor, never()).executeOrThrow(any());
    }

    @DisplayName("an answer Telegram refuses does not fail the settle")
    @Test
    void aRefusedAnswerDoesNotThrow() throws Exception {
        when(messageExecutor.executeOrThrow(any())).thenThrow(new TelegramApiException("query is too old"));
        var pending = answers.arrived(tap());

        assertThatCode(pending::settle).doesNotThrowAnyException();
    }

    private static UpdateWrapper tap() {
        return Fixtures.wrap(Fixtures.callbackUpdate(1, Fixtures.CHAT_ID, 100, "/order"));
    }

    private static AnswerCallbackQuery answerFor(String queryId) {
        return AnswerCallbackQuery.builder().callbackQueryId(queryId).text("Saved").build();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private List<AnswerCallbackQuery> answered() throws Exception {
        ArgumentCaptor<PartialBotApiMethod> calls = ArgumentCaptor.forClass(PartialBotApiMethod.class);
        verify(messageExecutor, Mockito.atLeast(0)).executeOrThrow(calls.capture());
        return calls.getAllValues().stream()
            .filter(AnswerCallbackQuery.class::isInstance)
            .map(AnswerCallbackQuery.class::cast)
            .toList();
    }
}
