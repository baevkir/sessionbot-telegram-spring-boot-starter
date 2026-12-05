package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.ChatUpdateStream;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.objects.Update;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class SinkInboundUpdateBusTest {

    @DisplayName("emit announces one ChatUpdateStream tagged with the chat id")
    @Test
    void emitAnnouncesChatStream() {
        var bus = new SinkInboundUpdateBus(Duration.ofMinutes(30));

        StepVerifier.create(bus.updates())
            .then(() -> bus.emit(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "/order?buy")))
            .assertNext(stream -> assertThat(stream.chatId()).isEqualTo(String.valueOf(Fixtures.CHAT_ID)))
            .thenCancel()
            .verify();
    }

    @DisplayName("distinct chats produce distinct streams, in arrival order")
    @Test
    void distinctChatsProduceDistinctStreams() {
        var bus = new SinkInboundUpdateBus(Duration.ofMinutes(30));

        StepVerifier.create(bus.updates().map(ChatUpdateStream::chatId))
            .then(() -> bus.emit(Fixtures.messageUpdate(1, 100L, 1, "/order?buy")))
            .then(() -> bus.emit(Fixtures.messageUpdate(2, 200L, 2, "/order?buy")))
            .expectNext("100", "200")
            .thenCancel()
            .verify();
    }

    @DisplayName("an update without a chat id is skipped and does not terminate the inbound stream")
    @Test
    void updateWithoutChatIdIsSkipped() {
        var bus = new SinkInboundUpdateBus(Duration.ofMinutes(30));
        var noChat = new Update();
        noChat.setUpdateId(1); // no kind set, so no chat: it takes the free path

        StepVerifier.create(bus.updates().map(ChatUpdateStream::chatId))
            .then(() -> bus.emit(noChat))   // skipped, must not error the stream
            .then(() -> bus.emit(Fixtures.messageUpdate(2, Fixtures.CHAT_ID, 100, "/order?buy")))
            .expectNext(String.valueOf(Fixtures.CHAT_ID))   // the valid update still produces a stream
            .thenCancel()
            .verify();
    }

    @DisplayName("a chat's stream completes after the idle TTL with no updates")
    @Test
    void idleStreamCompletesAfterTtl() throws Exception {
        var bus = new SinkInboundUpdateBus(Duration.ofMillis(200));
        var completed = new CountDownLatch(1);

        // updates() is an unbounded outer stream, so assert that the INNER (per-chat) stream
        // completes after the idle TTL, not the outer.
        var subscription = bus.updates()
            .flatMap(stream -> stream.updates().doOnComplete(completed::countDown))
            .subscribe();

        bus.emit(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "/order?buy"));

        assertThat(completed.await(5, TimeUnit.SECONDS)).isTrue();
        subscription.dispose();
    }

    @DisplayName("a tap on an inline message, which names no chat, stays out of the chats' streams and does not end them")
    @Test
    void anInlineTapStaysOutOfTheChatsStreams() {
        var bus = new SinkInboundUpdateBus(Duration.ofMinutes(30));
        // A callback on an inline message has no message, so no chat: it takes the free path.
        var malformed = Fixtures.callbackUpdate(1, 100L, 1, "book");
        malformed.getCallbackQuery().setMessage(null);
        malformed.getCallbackQuery().setInlineMessageId("inline-1");

        StepVerifier.create(bus.updates().map(ChatUpdateStream::chatId))
            .then(() -> bus.emit(malformed))   // goes to freeUpdates(), not to a chat's stream
            .then(() -> bus.emit(Fixtures.messageUpdate(2, 200L, 2, "/order?buy")))
            .expectNext("200")   // a later update from another chat still flows through
            .thenCancel()
            .verify();
    }

    @DisplayName("a new update after idle completion recreates a fresh stream for the same chat")
    @Test
    void streamRecreatedAfterIdleCompletion() throws Exception {
        var bus = new SinkInboundUpdateBus(Duration.ofMillis(200));
        var chatIds = new CopyOnWriteArrayList<String>();
        var streamsAnnounced = new CountDownLatch(2);
        var firstCompleted = new CountDownLatch(1);

        var subscription = bus.updates()
            .flatMap(stream -> {
                chatIds.add(stream.chatId());
                streamsAnnounced.countDown();
                return stream.updates().doOnComplete(firstCompleted::countDown);
            })
            .subscribe();

        bus.emit(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "/order?buy"));
        assertThat(firstCompleted.await(5, TimeUnit.SECONDS)).isTrue();   // first stream idle-completed

        bus.emit(Fixtures.messageUpdate(2, Fixtures.CHAT_ID, 101, "/order?buy"));
        assertThat(streamsAnnounced.await(5, TimeUnit.SECONDS)).isTrue(); // a fresh stream was announced

        assertThat(chatIds)
            .containsExactly(String.valueOf(Fixtures.CHAT_ID), String.valueOf(Fixtures.CHAT_ID));
        subscription.dispose();
    }

    @DisplayName("an edit joins its chat's stream, after the chat's message")
    @Test
    void anEditJoinsItsChat() {
        var bus = new SinkInboundUpdateBus(Duration.ofMinutes(30));

        StepVerifier.create(bus.updates().flatMap(ChatUpdateStream::updates).map(wrapper -> wrapper.getUpdate().getUpdateId()))
            .then(() -> bus.emit(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "hi")))
            .then(() -> bus.emit(Fixtures.editedMessageUpdate(2, Fixtures.CHAT_ID, 100, "hi!")))
            .expectNext(1, 2)
            .thenCancel()
            .verify();
    }

    @DisplayName("an inline query takes the free path, not a chat's stream")
    @Test
    void anInlineQueryTakesTheFreePath() {
        assertFreePath(Fixtures.inlineQueryUpdate(1, "milk"));
    }

    @DisplayName("a tap on an inline message takes the free path, not a chat's stream")
    @Test
    void anInlineTapTakesTheFreePath() {
        assertFreePath(Fixtures.inlineTapUpdate(1, "inline-1", "/x"));
    }

    private static void assertFreePath(Update update) {
        var bus = new SinkInboundUpdateBus(Duration.ofMinutes(30));
        var chats = new ArrayList<String>();
        bus.updates().map(ChatUpdateStream::chatId).subscribe(chats::add);

        StepVerifier.create(bus.freeUpdates().map(wrapper -> wrapper.getUpdate().getUpdateId()))
            .then(() -> bus.emit(update))
            .expectNext(update.getUpdateId())
            .thenCancel()
            .verify();
        assertThat(chats).isEmpty();
    }

    @DisplayName("a message without a chat is skipped and does not terminate the chats' stream")
    @Test
    void aMessageWithoutAChatIsSkipped() {
        var bus = new SinkInboundUpdateBus(Duration.ofMinutes(30));
        var chatless = Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "hi");
        chatless.getMessage().setChat(null);

        StepVerifier.create(bus.updates().map(ChatUpdateStream::chatId))
            .then(() -> bus.emit(chatless))
            .then(() -> bus.emit(Fixtures.messageUpdate(2, 200L, 2, "hi")))
            .expectNext("200")
            .thenCancel()
            .verify();
    }
}
