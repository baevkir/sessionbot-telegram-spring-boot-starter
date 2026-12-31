package io.github.baevkir.sessionbot.internal;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import io.github.baevkir.sessionbot.ChatUnavailableException;
import io.github.baevkir.sessionbot.MessageExecutor;
import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import io.github.baevkir.sessionbot.SentMessage;
import io.github.baevkir.sessionbot.TelegramCallException;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.business.DeleteBusinessMessages;
import org.telegram.telegrambots.meta.api.methods.send.SendMediaGroup;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteEphemeralMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessages;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.ApiResponse;
import org.telegram.telegrambots.meta.api.objects.media.InputMediaPhoto;
import org.telegram.telegrambots.meta.api.objects.message.SendMessageResult;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;
import reactor.test.StepVerifier;

import java.io.Serializable;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atMost;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(OutputCaptureExtension.class)
class ExecutorMessageSenderTest {

    private static final String NOT_MODIFIED =
        "Bad Request: message is not modified: specified new message content and reply markup are exactly the same";
    private static final String STOPPED_WAITING = "sendmessage failed in chat 42 after its caller stopped waiting";

    private final SendMessage card = SendMessage.builder().chatId("42").text("card").build();
    private final EditMessageText edit = EditMessageText.builder().chatId("42").messageId(7).text("x").build();

    private MessageExecutor executor;
    private MessageSender sender;

    @BeforeEach
    void setUp() {
        executor = Mockito.mock(MessageExecutor.class);
        sender = new ExecutorMessageSender(executor);
    }

    @DisplayName("send yields the message Telegram sent")
    @Test
    void sendYieldsTheMessage() throws Exception {
        var sent = Fixtures.message(42, 500, "card");
        doReturn(sent).when(executor).executeOrThrow(any());

        StepVerifier.create(sender.send(card)).expectNext(sent).verifyComplete();
    }

    @DisplayName("sendMediaGroup yields every message of the album in order")
    @Test
    void sendMediaGroupYieldsEveryMessageInOrder() throws Exception {
        var album = new ArrayList<>(List.of(Fixtures.message(42, 1, "a"), Fixtures.message(42, 2, "b")));
        doReturn(album).when(executor).executeOrThrow(any());
        var group = SendMediaGroup.builder().chatId("42")
            .medias(List.of(new InputMediaPhoto("photo-a"), new InputMediaPhoto("photo-b"))).build();

        StepVerifier.create(sender.sendMediaGroup(group)).expectNext(album).verifyComplete();
    }

    @DisplayName("an edit that changes nothing completes")
    @Test
    void editCompletesWhenNothingChanged() throws Exception {
        doThrow(answer(400, NOT_MODIFIED)).when(executor).executeOrThrow(any());

        StepVerifier.create(sender.edit(edit)).verifyComplete();
    }

    @DisplayName("an edit of a message that is gone fails with MessageUnavailableException")
    @Test
    void editFailsWhenTheMessageIsGone() throws Exception {
        doThrow(answer(400, "Bad Request: message to edit not found")).when(executor).executeOrThrow(any());

        StepVerifier.create(sender.edit(edit))
            .expectErrorSatisfies(error -> {
                assertThat(error).isExactlyInstanceOf(MessageUnavailableException.class);
                assertThat(((TelegramCallException) error).getChatId()).isEqualTo("42");
            })
            .verify();
    }

    @DisplayName("deleting a message that is already gone completes")
    @Test
    void deleteCompletesWhenAlreadyGone() throws Exception {
        doThrow(answer(400, "Bad Request: message to delete not found")).when(executor).executeOrThrow(any());

        StepVerifier.create(sender.delete("42", 7)).verifyComplete();
    }

    @DisplayName("deleting a null id completes without a call")
    @Test
    void deleteOfANullIdMakesNoCall() {
        StepVerifier.create(sender.delete("42", (Integer) null)).verifyComplete();

        verifyNoInteractions(executor);
    }

    @DisplayName("deleting no ids completes without a call")
    @Test
    void deleteOfNoIdsMakesNoCall() {
        StepVerifier.create(sender.delete("42", List.of())).verifyComplete();
        StepVerifier.create(sender.delete("42", Arrays.asList(null, null))).verifyComplete();

        verifyNoInteractions(executor);
    }

    @DisplayName("deleting many ids sends deleteMessages in chunks of a hundred, in order")
    @Test
    void deleteSendsChunksOfAHundredInOrder() throws Exception {
        doReturn(Boolean.TRUE).when(executor).executeOrThrow(any());
        var ids = IntStream.rangeClosed(1, 250).boxed().toList();

        StepVerifier.create(sender.delete("42", ids)).verifyComplete();

        var chunks = deleteCalls(3);
        assertThat(chunks).extracting(chunk -> chunk.getMessageIds().size()).containsExactly(100, 100, 50);
        assertThat(chunks.getFirst().getMessageIds()).isEqualTo(IntStream.rangeClosed(1, 100).boxed().toList());
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.getChatId()).isEqualTo("42"));
    }

    @DisplayName("deleting many ids drops nulls and sends each id once")
    @Test
    void deleteDropsNullsAndRepeats() throws Exception {
        doReturn(Boolean.TRUE).when(executor).executeOrThrow(any());

        StepVerifier.create(sender.delete("42", Arrays.asList(5, null, 5, 6))).verifyComplete();

        assertThat(deleteCalls(1).getFirst().getMessageIds()).containsExactly(5, 6);
    }

    @DisplayName("deleting many ids stops at the first chunk that fails")
    @Test
    void deleteStopsAtTheFirstFailingChunk() throws Exception {
        doReturn(Boolean.TRUE).doThrow(new TelegramApiException("timeout")).when(executor).executeOrThrow(any());
        var ids = IntStream.rangeClosed(1, 250).boxed().toList();

        StepVerifier.create(sender.delete("42", ids))
            .expectErrorSatisfies(error -> assertThat(error).isExactlyInstanceOf(TelegramCallException.class))
            .verify();

        verify(executor, times(2)).executeOrThrow(any());
    }

    @DisplayName("a message Telegram keeps does not stop the others: they are deleted, then it fails naming it once")
    @Test
    void aKeptMessageDoesNotStopTheOthers(CapturedOutput output) throws Exception {
        var deleted = keeps(3);

        StepVerifier.create(sender.delete("42", List.of(1, 2, 3, 4, 5)))
            .expectErrorSatisfies(error -> assertThat(keptIds(error)).containsExactly(3))
            .verify();

        assertThat(deleted).containsExactlyInAnyOrder(1, 2, 4, 5);
        assertThat(output.getOut().lines().filter(line -> line.contains("WARN ") && line.contains("deleteMessages")))
            .singleElement().asString().contains("message can't be deleted for everyone");
    }

    @DisplayName("one kept message among a hundred costs a few calls, not one per message")
    @Test
    void oneKeptMessageAmongAHundredCostsAFewCalls() throws Exception {
        var deleted = keeps(37);

        StepVerifier.create(sender.delete("42", IntStream.rangeClosed(1, 100).boxed().toList()))
            .expectErrorSatisfies(error -> assertThat(keptIds(error)).containsExactly(37))
            .verify();

        assertThat(deleted).hasSize(99).doesNotContain(37);
        verify(executor, atMost(15)).executeOrThrow(any());
    }

    @DisplayName("a chunk after one with a kept message is still deleted, and every kept one is named")
    @Test
    void aChunkAfterAKeptMessageIsStillDeleted() throws Exception {
        var deleted = keeps(10, 120);

        StepVerifier.create(sender.delete("42", IntStream.rangeClosed(1, 150).boxed().toList()))
            .expectErrorSatisfies(error -> assertThat(keptIds(error)).containsExactly(10, 120))
            .verify();

        assertThat(deleted).hasSize(148).doesNotContain(10, 120);
    }

    @DisplayName("a chunk refused for another reason is not split: it fails at once")
    @Test
    void aChunkRefusedForAnotherReasonIsNotSplit() throws Exception {
        doThrow(answer(403, "Forbidden: bot was kicked from the group chat"))
            .doThrow(answer(429, "Too Many Requests: retry after 5"))
            .when(executor).executeOrThrow(any());

        StepVerifier.create(sender.delete("42", List.of(1, 2, 3))).expectError(ChatUnavailableException.class).verify();
        StepVerifier.create(sender.delete("42", List.of(1, 2, 3)))
            .expectErrorSatisfies(error -> assertThat(error).isExactlyInstanceOf(TelegramCallException.class))
            .verify();

        verify(executor, times(2)).executeOrThrow(any());
    }

    @DisplayName("execute does not treat an unchanged edit as a success")
    @Test
    void executeDoesNotRemapNothingChanged() throws Exception {
        doThrow(answer(400, NOT_MODIFIED)).when(executor).executeOrThrow(any());

        StepVerifier.create(sender.execute(edit))
            .expectErrorSatisfies(error -> assertThat(error).isExactlyInstanceOf(TelegramCallException.class))
            .verify();
    }

    @DisplayName("a call that returns no result is a failure, never a success")
    @Test
    void aNullResultIsAFailure() {
        StepVerifier.create(sender.send(card)).expectError(TelegramCallException.class).verify();
        StepVerifier.create(sender.edit(edit)).expectError(TelegramCallException.class).verify();
        StepVerifier.create(sender.delete("42", 7)).expectError(TelegramCallException.class).verify();
        StepVerifier.create(sender.sendWithResult(card)).expectError(TelegramCallException.class).verify();
    }

    @DisplayName("an exception that is not Telegram's arrives as an error of the Mono")
    @Test
    void aForeignExceptionArrivesAsAnError() throws Exception {
        var boom = new IllegalStateException("boom");
        doThrow(boom).when(executor).executeOrThrow(any());

        var sending = sender.send(card);

        StepVerifier.create(sending)
            .expectErrorSatisfies(error -> {
                assertThat(error).isExactlyInstanceOf(TelegramCallException.class);
                assertThat(error.getCause()).isSameAs(boom);
            })
            .verify();
    }

    @DisplayName("nothing is sent until the Mono is subscribed")
    @Test
    void nothingIsCalledBeforeSubscription() {
        sender.send(card);
        sender.edit(edit);
        sender.delete("42", 7);
        sender.delete("42", List.of(1, 2));
        sender.execute(edit);

        verifyNoInteractions(executor);
    }

    @DisplayName("a failure Telegram never answered is logged with its trace, its message once")
    @Test
    void aFailureWithoutAnAnswerIsLoggedOnce(CapturedOutput output) throws Exception {
        doThrow(new TelegramApiException("timeout")).when(executor).executeOrThrow(any());

        StepVerifier.create(sender.send(card)).expectError(TelegramCallException.class).verify();

        assertThat(output.getOut().split("TelegramCallException: sendmessage failed in chat 42", -1)).hasSize(2);
        assertThat(output.getOut()).contains("WARN " + ExecutorMessageSender.class.getName())
            .contains("at io.github.baevkir.sessionbot");
    }

    @DisplayName("a quiet sender logs a failure at debug only and fails with the same exception")
    @Test
    void aQuietSenderLogsAFailureAtDebugOnly(CapturedOutput output) throws Exception {
        doThrow(new TelegramApiException("timeout")).when(executor).executeOrThrow(any(SendMessage.class));
        doThrow(answer(400, "Bad Request: message can't be edited")).when(executor)
            .executeOrThrow(any(EditMessageText.class));

        try (var _ = debugLogs()) {
            StepVerifier.create(sender.quiet().send(card))
                .expectErrorSatisfies(error -> assertThat(error).isExactlyInstanceOf(TelegramCallException.class)
                    .hasCauseInstanceOf(TelegramApiException.class))
                .verify();
            StepVerifier.create(sender.quiet().edit(edit)).expectError(MessageUnavailableException.class).verify();
        }

        var logged = ExecutorMessageSender.class.getName() + " -- ";
        assertThat(output.getOut()).contains("DEBUG " + logged + "Telegram call got no answer")
            .contains("DEBUG " + logged + "editmessagetext failed in chat 42")
            .doesNotContain("WARN " + logged + "Telegram call got no answer")
            .doesNotContain("WARN " + logged + "editmessagetext");
    }

    @DisplayName("a quiet sender with a timeout logs the timeout at debug only, whichever was asked first")
    @Test
    void aQuietTimedSenderLogsItsTimeoutAtDebugOnly(CapturedOutput output) throws Exception {
        doAnswer(invocation -> hangUntilInterrupted(new CountDownLatch(1))).when(executor).executeOrThrow(any());
        var timeout = Duration.ofMillis(100);
        var stoppedBefore = output.getOut().split(STOPPED_WAITING, -1).length;

        try (var _ = debugLogs()) {
            for (var timed : List.of(sender.quiet().withTimeout(timeout), sender.withTimeout(timeout).quiet())) {
                StepVerifier.create(timed.send(card))
                    .expectErrorSatisfies(error -> assertThat(error).hasCauseInstanceOf(TimeoutException.class))
                    .verify(Duration.ofSeconds(5));
            }
            // both cancelled calls log after their timeouts; wait, so no line of theirs reaches a later test
            await().atMost(Duration.ofSeconds(5))
                .until(() -> output.getOut().split(STOPPED_WAITING, -1).length >= stoppedBefore + 2);
        }

        assertThat(output.getOut().split("DEBUG " + TimedMessageSender.class.getName(), -1)).hasSize(3);
        assertThat(output.getOut()).doesNotContain("WARN " + TimedMessageSender.class.getName())
            .doesNotContain("WARN " + ExecutorMessageSender.class.getName() + " -- Telegram call got no answer");
    }

    @DisplayName("a call that fails after its caller stopped waiting is logged at debug only, and nothing is dropped")
    @Test
    void aFailureAfterTheCallerStoppedWaitingIsNotReported(CapturedOutput output) throws Exception {
        var started = new CountDownLatch(1);
        doAnswer(invocation -> hangUntilInterrupted(started)).when(executor).executeOrThrow(any());

        try (var _ = debugLogs()) {
            var call = sender.send(card).subscribe();
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            call.dispose();

            await().atMost(Duration.ofSeconds(5)).until(() -> output.getOut().contains(STOPPED_WAITING));
        }

        assertThat(output.getOut()).doesNotContain("got no answer").doesNotContain("onErrorDropped");
    }

    @DisplayName("a call that times out fails at once and is logged once, without a trace, though it fails again later")
    @Test
    void aTimedOutCallIsLoggedOnce(CapturedOutput output) throws Exception {
        var started = new CountDownLatch(1);
        doAnswer(invocation -> hangUntilInterrupted(started)).when(executor).executeOrThrow(any());

        try (var _ = debugLogs()) {
            StepVerifier.create(sender.withTimeout(Duration.ofMillis(100)).send(card))
                .expectErrorSatisfies(error -> assertThat(error).isExactlyInstanceOf(TelegramCallException.class)
                    .hasCauseInstanceOf(TimeoutException.class))
                .verify(Duration.ofSeconds(5));

            await().atMost(Duration.ofSeconds(5)).until(() -> output.getOut().contains(STOPPED_WAITING));
        }

        assertThat(output.getOut().split("sendmessage failed in chat 42: no answer within PT0.1S", -1)).hasSize(2);
        assertThat(output.getOut()).doesNotContain("got no answer").doesNotContain("onErrorDropped")
            .doesNotContain("at io.github.baevkir.sessionbot");
    }

    @DisplayName("an executor that does not override executeOrThrow is reported, since the reason of a failure is lost")
    @Test
    void anExecutorWithoutExecuteOrThrowIsReported(CapturedOutput output) {
        MessageExecutor executeOnly = new MessageExecutor() {
            @Override
            public <T extends Serializable> T execute(PartialBotApiMethod<T> message) {
                return null;
            }
        };

        new ExecutorMessageSender(executeOnly);

        assertThat(output.getOut()).contains(executeOnly.getClass().getName() + " does not override executeOrThrow");
    }

    @DisplayName("an executor that overrides executeOrThrow is not reported")
    @Test
    void anExecutorWithExecuteOrThrowIsNotReported(CapturedOutput output) {
        MessageExecutor throwing = new MessageExecutor() {
            @Override
            public <T extends Serializable> T execute(PartialBotApiMethod<T> message) {
                return null;
            }

            @Override
            public <T extends Serializable> T executeOrThrow(PartialBotApiMethod<T> method) throws TelegramApiException {
                throw new TelegramApiException("unused");
            }
        };

        new ExecutorMessageSender(throwing);

        assertThat(output.getOut()).doesNotContain(throwing.getClass().getName() + " does not override executeOrThrow");
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    /** Telegram refuses a deleteMessages holding any of {@code kept}, as one too old; emits the ids it deleted. */
    private List<Integer> keeps(Integer... kept) throws Exception {
        var deleted = new CopyOnWriteArrayList<Integer>();
        doAnswer(invocation -> {
            List<Integer> ids = invocation.<DeleteMessages>getArgument(0).getMessageIds();
            if (ids.stream().anyMatch(List.of(kept)::contains)) {
                throw answer(400, "Bad Request: message can't be deleted for everyone");
            }
            deleted.addAll(ids);
            return Boolean.TRUE;
        }).when(executor).executeOrThrow(any());
        return deleted;
    }

    private static List<Integer> keptIds(Throwable error) {
        assertThat(error).isExactlyInstanceOf(MessageUnavailableException.class);
        return ((DeleteMessages) ((TelegramCallException) error).getMethod()).getMessageIds();
    }

    private List<DeleteMessages> deleteCalls(int expected) throws Exception {
        ArgumentCaptor<PartialBotApiMethod> calls = ArgumentCaptor.forClass(PartialBotApiMethod.class);
        verify(executor, times(expected)).executeOrThrow(calls.capture());
        return calls.getAllValues().stream().map(DeleteMessages.class::cast).toList();
    }

    private static TelegramApiRequestException answer(int code, String description) {
        var response = ApiResponse.builder().ok(false).errorCode(code).errorDescription(description).build();
        return new TelegramApiRequestException("Error executing", response);
    }

    @DisplayName("sendWithResult emits what the executor sent")
    @Test
    void sendWithResultEmitsWhatTheExecutorSent() throws Exception {
        doReturn(SentMessage.of(SendMessageResult.callbackSuccess())).when(executor).sendOrThrow(any());

        StepVerifier.create(sender.sendWithResult(card))
            .assertNext(sent -> assertThat(sent.callbackOnly()).isTrue())
            .verifyComplete();
    }

    @DisplayName("sendWithResult classifies Telegram's refusal")
    @Test
    void sendWithResultClassifiesARefusal() throws Exception {
        doThrow(answer(403, "Forbidden: bot was blocked by the user")).when(executor).sendOrThrow(any());

        StepVerifier.create(sender.sendWithResult(card)).expectError(ChatUnavailableException.class).verify();
    }

    @DisplayName("deleting an ephemeral ref uses DeleteEphemeralMessage")
    @Test
    void deletingAnEphemeralRefUsesDeleteEphemeralMessage() throws Exception {
        doReturn(Boolean.TRUE).when(executor).executeOrThrow(any());

        StepVerifier.create(sender.delete(MessageRef.ephemeral("42", 8L, 9))).verifyComplete();

        assertThat(onlyCall()).usingRecursiveComparison().isEqualTo(
            DeleteEphemeralMessage.builder().chatId("42").receiverUserId(8L).ephemeralMessageId(9).build());
    }

    @DisplayName("deleting an ephemeral message that is already gone completes")
    @Test
    void deletingAnEphemeralMessageAlreadyGoneCompletes() throws Exception {
        doThrow(answer(400, "Bad Request: message to delete not found")).when(executor).executeOrThrow(any());

        StepVerifier.create(sender.delete(MessageRef.ephemeral("42", 8L, 9))).verifyComplete();
    }

    @DisplayName("deleting a business ref uses DeleteBusinessMessages")
    @Test
    void deletingABusinessRefUsesDeleteBusinessMessages() throws Exception {
        doReturn(Boolean.TRUE).when(executor).executeOrThrow(any());

        StepVerifier.create(sender.delete(new MessageRef.Chat("42", 7, "bc-1"))).verifyComplete();

        assertThat(onlyCall()).usingRecursiveComparison().isEqualTo(
            DeleteBusinessMessages.builder().businessConnectionId("bc-1").messageIds(List.of(7)).build());
    }

    @DisplayName("deleting an inline ref makes no call: Telegram cannot delete one")
    @Test
    void deletingAnInlineRefMakesNoCall() throws Exception {
        StepVerifier.create(sender.delete(MessageRef.inline("inl-1"))).verifyComplete();

        verify(executor, Mockito.never()).executeOrThrow(any());
    }

    private PartialBotApiMethod<?> onlyCall() throws Exception {
        ArgumentCaptor<PartialBotApiMethod> calls = ArgumentCaptor.forClass(PartialBotApiMethod.class);
        verify(executor).executeOrThrow(calls.capture());
        return calls.getValue();
    }

    /** A call that waits for an interrupt and then fails, as OkHttp turns the interrupt into an error. */
    private static Object hangUntilInterrupted(CountDownLatch started) throws TelegramApiException {
        started.countDown();
        try {
            new CountDownLatch(1).await(5, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            throw new TelegramApiException("interrupted", ex);
        }
        throw new TelegramApiException("never interrupted");
    }

    /** Turns on this sender's debug logs, and a timed one's, until closed. */
    private static AutoCloseable debugLogs() {
        var logger = (Logger) LoggerFactory.getLogger(ExecutorMessageSender.class);
        var timed = (Logger) LoggerFactory.getLogger(TimedMessageSender.class);
        var level = logger.getLevel();
        var timedLevel = timed.getLevel();
        logger.setLevel(Level.DEBUG);
        timed.setLevel(Level.DEBUG);
        return () -> {
            logger.setLevel(level);
            timed.setLevel(timedLevel);
        };
    }
}
