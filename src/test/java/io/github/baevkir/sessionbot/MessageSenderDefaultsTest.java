package io.github.baevkir.sessionbot;

import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMediaGroup;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteEphemeralMessage;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static io.github.baevkir.sessionbot.fixtures.Fixtures.CHAT_ID;
import static org.assertj.core.api.Assertions.assertThat;

/** What an app's own {@link MessageSender}, written before the ref-based methods, gets from their defaults. */
class MessageSenderDefaultsTest {

    private static final String CHAT = String.valueOf(CHAT_ID);
    private final Message sentMessage = Fixtures.message(CHAT_ID, 5, "sent");
    private final OldSender sender = new OldSender(sentMessage);

    @DisplayName("the default sendWithResult wraps send")
    @Test
    void theDefaultSendWithResultWrapsSend() {
        StepVerifier.create(sender.sendWithResult(SendMessage.builder().chatId(CHAT).text("hi").build()))
            .expectNext(SentMessage.of(sentMessage))
            .verifyComplete();
    }

    @DisplayName("the default delete of a chat ref uses the old delete")
    @Test
    void theDefaultDeleteOfAChatRefUsesTheOldDelete() {
        StepVerifier.create(sender.delete(MessageRef.chat(CHAT, 5))).verifyComplete();

        assertThat(sender.calls).containsExactly("delete " + CHAT + " 5");
    }

    @DisplayName("the default delete of an ephemeral ref executes its own method")
    @Test
    void theDefaultDeleteOfAnEphemeralRefExecutesItsMethod() {
        StepVerifier.create(sender.delete(MessageRef.ephemeral(CHAT, 8L, 9))).verifyComplete();

        assertThat(sender.calls).containsExactly("execute " + DeleteEphemeralMessage.class.getSimpleName());
    }

    @DisplayName("the default delete of an inline ref makes no call")
    @Test
    void theDefaultDeleteOfAnInlineRefMakesNoCall() {
        StepVerifier.create(sender.delete(MessageRef.inline("inl-1"))).verifyComplete();

        assertThat(sender.calls).isEmpty();
    }

    @DisplayName("an application's own sender is its own quiet view, since its logging is its own")
    @Test
    void anOwnSenderIsItsOwnQuietView() {
        assertThat(sender.quiet()).isSameAs(sender);
    }

    /** Implements only the methods MessageSender had before the ref-based ones, and records the calls. */
    private static final class OldSender implements MessageSender {

        private final List<String> calls = new ArrayList<>();
        private final Message sent;

        private OldSender(Message sent) {
            this.sent = sent;
        }

        @Override
        public Mono<Message> send(PartialBotApiMethod<Message> method) {
            calls.add("send");
            return Mono.just(sent);
        }

        @Override
        public Mono<List<Message>> sendMediaGroup(SendMediaGroup group) {
            return Mono.empty();
        }

        @Override
        public Mono<Void> edit(PartialBotApiMethod<? extends Serializable> edit) {
            calls.add("edit " + edit.getClass().getSimpleName());
            return Mono.empty();
        }

        @Override
        public Mono<Void> delete(String chatId, Integer messageId) {
            calls.add("delete " + chatId + " " + messageId);
            return Mono.empty();
        }

        @Override
        public Mono<Void> delete(String chatId, Collection<Integer> messageIds) {
            return Mono.empty();
        }

        @Override
        public <T extends Serializable> Mono<T> execute(PartialBotApiMethod<T> method) {
            calls.add("execute " + method.getClass().getSimpleName());
            return Mono.empty();
        }
    }
}
