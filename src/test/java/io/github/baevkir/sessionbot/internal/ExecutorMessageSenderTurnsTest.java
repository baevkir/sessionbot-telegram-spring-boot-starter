package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageExecutor;
import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import io.github.baevkir.sessionbot.TelegramCallException;
import io.github.baevkir.sessionbot.testing.TelegramResponses;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.business.DeleteBusinessMessages;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import reactor.test.StepVerifier;

import java.io.Serializable;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

class ExecutorMessageSenderTurnsTest {

    private final List<Held> calls = new CopyOnWriteArrayList<>();

    private MessageExecutor executor;
    private ExecutorMessageSender sender;

    @BeforeEach
    void setUp() throws Exception {
        executor = held();
        sender = new ExecutorMessageSender(executor);
    }

    /** Answers every call still held, so none keeps a thread once the test ends. */
    @AfterEach
    void releaseHeldCalls() {
        calls.forEach(call -> call.answer().complete(Boolean.TRUE));
    }

    @Test
    void anEditWaitsForTheEditOfTheSameMessageInFlight() {
        sender.edit(text(1)).subscribe();
        awaitCalls(1);
        sender.edit(text(2)).subscribe();

        await().during(Duration.ofMillis(200)).atMost(Duration.ofSeconds(1)).until(() -> calls.size() == 1);

        answer(0);
        awaitCalls(2);
        assertThat(described()).containsExactly("text 1", "text 2");
    }

    @Test
    void aCallerThatWaitsForTheNextCallOfTheMessageAsOneEndsIsNeverStuck() {
        var done = new AtomicBoolean();
        sender.edit(text(1))
            .doOnSuccess(ignored -> sender.delete("42", 7).block(Duration.ofSeconds(5)))
            .subscribe(null, null, () -> done.set(true));
        awaitCalls(1);

        answer(0);
        awaitCalls(2);
        answer(1);

        await().atMost(Duration.ofSeconds(5)).untilTrue(done);
        awaitIdle();
    }

    @Test
    void aNewerEditDropsTheOneWaiting() {
        sender.edit(text(1)).subscribe();
        awaitCalls(1);
        var dropped = new AtomicBoolean();
        sender.edit(text(2)).subscribe(null, null, () -> dropped.set(true));
        sender.edit(text(3)).subscribe();

        await().atMost(Duration.ofSeconds(5)).untilTrue(dropped);
        assertThat(calls).hasSize(1);

        answer(0);
        awaitCalls(2);
        answer(1);
        assertThat(described()).containsExactly("text 1", "text 3");
        awaitIdle();
    }

    @Test
    void editsOfDifferentMessagesRunAtOnce() {
        sender.edit(text(1)).subscribe();
        sender.edit(EditMessageText.builder().chatId("42").messageId(8).text("2").build()).subscribe();

        awaitCalls(2);
    }

    @Test
    void aDeleteWaitsForTheEditBeforeIt() {
        sender.edit(text(1)).subscribe();
        awaitCalls(1);
        sender.edit(text(2)).subscribe();
        sender.delete("42", 7).subscribe();

        answer(0);
        awaitCalls(2);
        answer(1);
        awaitCalls(3);

        assertThat(described()).containsExactly("text 1", "text 2", "delete 7");
    }

    @Test
    void aBusinessDeleteByRefWaitsItsTurn() {
        sender.edit(EditMessageText.builder().chatId("42").messageId(7).businessConnectionId("bc").text("1").build())
            .subscribe();
        awaitCalls(1);
        sender.delete(new MessageRef.Chat("42", 7, "bc")).subscribe();

        await().during(Duration.ofMillis(200)).atMost(Duration.ofSeconds(1)).until(() -> calls.size() == 1);

        answer(0);
        awaitCalls(2);
        assertThat(calls.getLast().method()).isInstanceOf(DeleteBusinessMessages.class);
    }

    @Test
    void executeWaitsItsTurnAndIsNeverDropped() {
        sender.edit(text(1)).subscribe();
        awaitCalls(1);
        sender.execute(keyboard(2)).subscribe();
        sender.edit(keyboard(3)).subscribe();

        answer(0);
        awaitCalls(2);
        answer(1);
        awaitCalls(3);

        assertThat(described()).containsExactly("text 1", "keyboard 2", "keyboard 3");
    }

    @Test
    void theSendersOverOneExecutorShareTheQueue() {
        sender.edit(text(1)).subscribe();
        awaitCalls(1);
        var dropped = new AtomicBoolean();
        sender.quiet().edit(text(2)).subscribe(null, null, () -> dropped.set(true));
        new ExecutorMessageSender(executor, false).edit(text(3)).subscribe();

        await().atMost(Duration.ofSeconds(5)).untilTrue(dropped);
        answer(0);
        awaitCalls(2);

        assertThat(described()).containsExactly("text 1", "text 3");
    }

    @Test
    void twoExecutorsNeverShareAQueue() throws Exception {
        sender.edit(text(1)).subscribe();
        new ExecutorMessageSender(held()).edit(text(1)).subscribe();

        awaitCalls(2);
    }

    @Test
    void aWaitingEditThatTimesOutMakesNoCall() {
        sender.edit(text(1)).subscribe();
        awaitCalls(1);

        StepVerifier.create(sender.withTimeout(Duration.ofMillis(100)).edit(text(2)))
            .expectError(TelegramCallException.class)
            .verify(Duration.ofSeconds(5));
        answer(0);

        awaitIdle();
        assertThat(described()).containsExactly("text 1");
    }

    @Test
    void aFailedEditPassesTheTurnOn() {
        var failure = new AtomicReference<Throwable>();
        sender.edit(text(1)).subscribe(null, failure::set);
        awaitCalls(1);
        sender.edit(text(2)).subscribe();

        calls.getFirst().answer().completeExceptionally(TelegramResponses.messageGone());

        awaitCalls(2);
        assertThat(failure.get()).isInstanceOf(MessageUnavailableException.class);
        assertThat(described()).containsExactly("text 1", "text 2");
    }

    @Test
    void sendsAndBatchDeletesTakeNoTurn() {
        sender.edit(text(1)).subscribe();
        awaitCalls(1);

        sender.send(SendMessage.builder().chatId("42").text("x").build()).subscribe();
        sender.delete("42", List.of(7)).subscribe();

        awaitCalls(3);
    }

    @Test
    void aRetriedEditTakesANewTurn() {
        var done = new AtomicBoolean();
        sender.edit(text(1)).retry(1).subscribe(null, null, () -> done.set(true));
        awaitCalls(1);

        calls.getFirst().answer().completeExceptionally(TelegramResponses.noAnswer());
        awaitCalls(2);
        answer(1);

        await().atMost(Duration.ofSeconds(5)).untilTrue(done);
        awaitIdle();
    }

    /** An executor whose every call waits until the test answers it. */
    private MessageExecutor held() throws TelegramApiException {
        var held = Mockito.mock(MessageExecutor.class);
        doAnswer(invocation -> {
            var call = new Held(invocation.getArgument(0), new CompletableFuture<>());
            calls.add(call);
            try {
                return call.answer().get();
            } catch (ExecutionException ex) {
                throw ex.getCause();
            }
        }).when(held).executeOrThrow(any());
        return held;
    }

    private void answer(int index) {
        calls.get(index).answer().complete(Boolean.TRUE);
    }

    private void awaitCalls(int count) {
        await().atMost(Duration.ofSeconds(5)).until(() -> calls.size() == count);
    }

    private void awaitIdle() {
        await().atMost(Duration.ofSeconds(5)).until(MessageTurns.of(executor)::isIdle);
    }

    private List<String> described() {
        return calls.stream().map(ExecutorMessageSenderTurnsTest::describe).toList();
    }

    private static String describe(Held call) {
        return switch (call.method()) {
            case EditMessageText edit -> "text " + edit.getText();
            case EditMessageReplyMarkup edit ->
                "keyboard " + edit.getReplyMarkup().getKeyboard().getFirst().getFirst().getText();
            case DeleteMessage delete -> "delete " + delete.getMessageId();
            default -> call.method().getClass().getSimpleName();
        };
    }

    private static EditMessageText text(int number) {
        return EditMessageText.builder().chatId("42").messageId(7).text(String.valueOf(number)).build();
    }

    private static EditMessageReplyMarkup keyboard(int number) {
        var button = InlineKeyboardButton.builder().text(String.valueOf(number)).callbackData("x").build();
        return EditMessageReplyMarkup.builder().chatId("42").messageId(7)
            .replyMarkup(InlineKeyboardMarkup.builder().keyboardRow(new InlineKeyboardRow(button)).build())
            .build();
    }

    /** A call the executor got, which waits for its answer. */
    private record Held(PartialBotApiMethod<?> method, CompletableFuture<Serializable> answer) {
    }
}
