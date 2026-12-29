package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageExecutor;
import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.internal.MessageTurns.Change;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.methods.StopMessageLiveLocation;
import org.telegram.telegrambots.meta.api.methods.business.DeleteBusinessMessages;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteEphemeralMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessages;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditEphemeralMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageCaption;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;

class MessageTurnsTest {

    private static final MessageRef MESSAGE = MessageRef.chat("42", 7);
    private static final MessageRef OTHER = MessageRef.chat("42", 8);
    private static final EditMessageText TEXT_EDIT =
        EditMessageText.builder().chatId("42").messageId(7).text("x").build();
    private static final EditMessageReplyMarkup KEYBOARD_EDIT =
        EditMessageReplyMarkup.builder().chatId("42").messageId(7).build();
    private static final Change TEXT = Change.replaceable(TEXT_EDIT);
    private static final Change KEYBOARD = Change.replaceable(KEYBOARD_EDIT);
    private static final Change DELETE = Change.fixed(DeleteMessage.builder().chatId("42").messageId(7).build());

    private final MessageTurns turns = new MessageTurns();
    private final List<String> started = new CopyOnWriteArrayList<>();
    private final List<String> ended = new CopyOnWriteArrayList<>();
    private final Map<String, Sinks.Empty<Void>> gates = new ConcurrentHashMap<>();

    @Test
    void messageOfAChatEdit() {
        assertThat(MessageTurns.messageOf(TEXT_EDIT)).contains(MESSAGE);
        assertThat(MessageTurns.messageOf(EditMessageText.builder().chatId("42").messageId(7)
            .businessConnectionId("bc").text("x").build())).contains(new MessageRef.Chat("42", 7, "bc"));
        assertThat(MessageTurns.messageOf(EditMessageReplyMarkup.builder().inlineMessageId("abc").build()))
            .contains(MessageRef.inline("abc"));
    }

    @Test
    void messageOfAnEphemeralEditAndDelete() {
        var ephemeral = MessageRef.ephemeral("42", 5, 9);

        assertThat(MessageTurns.messageOf(EditEphemeralMessageReplyMarkup.builder().chatId("42").receiverUserId(5L)
            .ephemeralMessageId(9).build())).contains(ephemeral);
        assertThat(MessageTurns.messageOf(DeleteEphemeralMessage.builder().chatId("42").receiverUserId(5L)
            .ephemeralMessageId(9).build())).contains(ephemeral);
    }

    @Test
    void messageOfStopMessageLiveLocation() {
        assertThat(MessageTurns.messageOf(StopMessageLiveLocation.builder().chatId("42").messageId(7).build()))
            .contains(MESSAGE);
    }

    @Test
    void aDeleteAndAnEditOfOneMessageNameTheSameRef() {
        assertThat(MessageTurns.messageOf(DeleteMessage.builder().chatId("42").messageId(7).build()))
            .isPresent()
            .isEqualTo(MessageTurns.messageOf(EditMessageText.builder().chatId(42L).messageId(7).text("x").build()));
    }

    @Test
    void aMethodOfNoSingleMessageHasNoRef() {
        assertThat(MessageTurns.messageOf(DeleteMessages.builder().chatId("42").messageIds(List.of(7, 8)).build()))
            .isEmpty();
        assertThat(MessageTurns.messageOf(DeleteBusinessMessages.builder().businessConnectionId("bc")
            .messageIds(List.of(7)).build())).isEmpty();
        assertThat(MessageTurns.messageOf(SendMessage.builder().chatId("42").text("x").build())).isEmpty();
    }

    @Test
    void whatCoversWhat() {
        var otherText = Change.replaceable(EditMessageText.builder().chatId("42").messageId(7).text("y").build());
        var caption = Change.replaceable(EditMessageCaption.builder().chatId("42").messageId(7).caption("c").build());
        var deleteAsEdit = Change.replaceable(DeleteMessage.builder().chatId("42").messageId(7).build());
        var executed = Change.fixed(TEXT_EDIT);

        assertThat(TEXT.covers(otherText)).isTrue();
        assertThat(TEXT.covers(KEYBOARD)).isTrue();
        assertThat(caption.covers(KEYBOARD)).isTrue();
        assertThat(caption.covers(TEXT)).isFalse();
        assertThat(KEYBOARD.covers(Change.replaceable(KEYBOARD_EDIT))).isTrue();
        assertThat(KEYBOARD.covers(TEXT)).isFalse();
        assertThat(deleteAsEdit.replaceable()).isFalse();
        assertThat(TEXT.covers(DELETE)).isFalse();
        assertThat(DELETE.covers(TEXT)).isFalse();
        assertThat(TEXT.covers(executed)).isFalse();
        assertThat(executed.covers(TEXT)).isFalse();
    }

    @Test
    void callsOfOneMessageRunOneAtATimeInOrder() {
        run("a", MESSAGE, TEXT);
        run("b", MESSAGE, KEYBOARD);

        assertThat(started).containsExactly("a");

        open("a");

        assertThat(started).containsExactly("a", "b");
    }

    @Test
    void callsOfTwoMessagesRunAtOnce() {
        run("a", MESSAGE, TEXT);
        run("b", OTHER, TEXT);

        assertThat(started).containsExactly("a", "b");
    }

    @Test
    void aNewerCallDropsAWaitingOneItCovers() {
        run("a", MESSAGE, TEXT);
        run("b", MESSAGE, TEXT);
        run("c", MESSAGE, TEXT);

        assertThat(ended).containsExactly("b");

        open("a");
        open("c");

        assertThat(started).containsExactly("a", "c");
        assertThat(ended).containsExactly("b", "a", "c");
    }

    @Test
    void aKeyboardEditWaitsBehindAWaitingTextEdit() {
        run("a", MESSAGE, TEXT);
        run("b", MESSAGE, TEXT);
        run("c", MESSAGE, KEYBOARD);
        open("a");
        open("b");

        assertThat(started).containsExactly("a", "b", "c");
    }

    @Test
    void aFixedCallIsNeverDroppedAndDropsNothing() {
        run("a", MESSAGE, TEXT);
        run("b", MESSAGE, Change.fixed(KEYBOARD_EDIT));
        run("c", MESSAGE, KEYBOARD);
        run("d", OTHER, TEXT);
        run("e", OTHER, TEXT);
        run("f", OTHER, DELETE);
        List.of("a", "b", "d", "e").forEach(this::open);

        assertThat(started).containsExactly("a", "d", "b", "c", "e", "f");
        assertThat(ended).containsExactly("a", "b", "d", "e");
    }

    @Test
    void aFailedCallPassesTheTurnOn() {
        run("a", MESSAGE, TEXT);
        run("b", MESSAGE, KEYBOARD);

        gate("a").tryEmitError(new IllegalStateException("Refused"));

        assertThat(ended).containsExactly("a failed");
        assertThat(started).containsExactly("a", "b");
    }

    @Test
    void aCancelledCallPassesTheTurnOn() {
        var first = run("a", MESSAGE, TEXT);
        run("b", MESSAGE, KEYBOARD);

        first.dispose();

        assertThat(started).containsExactly("a", "b");
    }

    @Test
    void aCancelledWaitingCallNeverStarts() {
        run("a", MESSAGE, TEXT);
        var waiting = run("b", MESSAGE, KEYBOARD);

        waiting.dispose();
        open("a");

        assertThat(started).containsExactly("a");
        assertThat(turns.isIdle()).isTrue();
    }

    @Test
    void nothingIsKeptOnceIdle() {
        run("a", MESSAGE, TEXT);
        run("b", MESSAGE, KEYBOARD);
        run("c", OTHER, TEXT);
        open("a");
        open("c");

        assertThat(turns.isIdle()).isFalse();

        open("b");

        assertThat(turns.isIdle()).isTrue();
    }

    @Test
    void oneExecutorHasOneSetOfTurns() {
        var executor = mock(MessageExecutor.class);

        assertThat(MessageTurns.of(executor)).isSameAs(MessageTurns.of(executor))
            .isNotSameAs(MessageTurns.of(mock(MessageExecutor.class)));
    }

    @Test
    void aBurstFromManyThreadsEndsWithAtMostTwoCalls() throws Exception {
        run("first", MESSAGE, TEXT);
        var burstEnded = new CountDownLatch(100);
        var pool = Executors.newFixedThreadPool(8);
        try {
            for (int i = 0; i < 100; i++) {
                var name = "burst" + i;
                pool.execute(() -> turns.inTurn(MESSAGE, TEXT, call(name))
                    .subscribe(null, error -> burstEnded.countDown(), burstEnded::countDown));
            }
        } finally {
            pool.shutdown();
        }
        assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();

        open("first");
        await().atMost(Duration.ofSeconds(5)).until(() -> started.size() == 2);
        open(started.getLast());

        assertThat(burstEnded.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(started).hasSize(2);
        assertThat(turns.isIdle()).isTrue();
    }

    @Test
    void aCancelRacingItsTurnNeverBlocksTheMessage() throws Exception {
        for (int round = 0; round < 200; round++) {
            var first = "first" + round;
            run(first, MESSAGE, TEXT);
            var waiting = run("second" + round, MESSAGE, KEYBOARD);

            CompletableFuture.allOf(CompletableFuture.runAsync(() -> open(first)),
                CompletableFuture.runAsync(waiting::dispose)).get(5, TimeUnit.SECONDS);

            await().pollInterval(Duration.ofMillis(1)).atMost(Duration.ofSeconds(5)).until(turns::isIdle);
        }
    }

    private Disposable run(String name, MessageRef message, Change change) {
        return turns.inTurn(message, change, call(name))
            .subscribe(null, error -> ended.add(name + " failed"), () -> ended.add(name));
    }

    /** A call that starts when subscribed and ends when its gate opens. */
    private Mono<Void> call(String name) {
        return Mono.defer(() -> {
            started.add(name);
            return gate(name).asMono();
        });
    }

    private void open(String name) {
        gate(name).tryEmitEmpty();
    }

    private Sinks.Empty<Void> gate(String name) {
        return gates.computeIfAbsent(name, ignored -> Sinks.empty());
    }
}
