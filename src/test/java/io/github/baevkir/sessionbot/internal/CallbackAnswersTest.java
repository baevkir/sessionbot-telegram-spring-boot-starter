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
import reactor.test.scheduler.VirtualTimeScheduler;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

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
    void aTapIsAnsweredOnceWhenSettled() {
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
    void aSlowTapIsAnsweredAtTheDeadline() {
        var pending = answers.arrived(tap());

        scheduler.advanceTimeBy(TIMEOUT.minusMillis(1));
        verify(messageExecutor, never()).execute(any());
        scheduler.advanceTimeBy(Duration.ofMillis(1));
        pending.settle();

        assertThat(answered()).hasSize(1);
    }

    @DisplayName("a tap the command answered itself is not answered again")
    @Test
    void aTapTheCommandAnsweredIsNotAnsweredAgain() {
        var pending = answers.arrived(tap());

        pending.sent(List.of(AnswerCallbackQuery.builder().callbackQueryId("cb-1").text("Saved").build()));
        pending.settle();
        scheduler.advanceTimeBy(TIMEOUT);

        verify(messageExecutor, never()).execute(any());
    }

    @DisplayName("an answer to another query does not count")
    @Test
    void anotherQuerysAnswerDoesNotCount() {
        var pending = answers.arrived(tap());

        pending.sent(List.of(AnswerCallbackQuery.builder().callbackQueryId("other").build()));
        pending.settle();

        assertThat(answered()).hasSize(1);
    }

    @DisplayName("a message owes no answer")
    @Test
    void aMessageOwesNoAnswer() {
        var pending = answers.arrived(Fixtures.wrap(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "/order")));

        pending.settle();
        scheduler.advanceTimeBy(TIMEOUT);

        verify(messageExecutor, never()).execute(any());
    }

    private static UpdateWrapper tap() {
        return Fixtures.wrap(Fixtures.callbackUpdate(1, Fixtures.CHAT_ID, 100, "/order"));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private List<AnswerCallbackQuery> answered() {
        ArgumentCaptor<PartialBotApiMethod> calls = ArgumentCaptor.forClass(PartialBotApiMethod.class);
        verify(messageExecutor, Mockito.atLeast(0)).execute(calls.capture());
        return calls.getAllValues().stream()
            .filter(AnswerCallbackQuery.class::isInstance)
            .map(AnswerCallbackQuery.class::cast)
            .toList();
    }
}
