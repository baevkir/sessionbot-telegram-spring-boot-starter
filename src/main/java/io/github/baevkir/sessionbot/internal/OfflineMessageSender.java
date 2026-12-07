package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageSender;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMediaGroup;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import reactor.core.publisher.Mono;

import java.io.Serializable;
import java.time.Duration;
import java.util.Collection;
import java.util.List;

/** Without a token: sends nothing, and every call completes empty. */
public class OfflineMessageSender implements MessageSender {

    @Override
    public Mono<Message> send(PartialBotApiMethod<Message> method) {
        return Mono.empty();
    }

    @Override
    public Mono<List<Message>> sendMediaGroup(SendMediaGroup group) {
        return Mono.empty();
    }

    @Override
    public Mono<Void> edit(PartialBotApiMethod<? extends Serializable> edit) {
        return Mono.empty();
    }

    @Override
    public Mono<Void> delete(String chatId, Integer messageId) {
        return Mono.empty();
    }

    @Override
    public Mono<Void> delete(String chatId, Collection<Integer> messageIds) {
        return Mono.empty();
    }

    @Override
    public <T extends Serializable> Mono<T> execute(PartialBotApiMethod<T> method) {
        return Mono.empty();
    }

    /** Itself: a call that sends nothing never waits. */
    @Override
    public MessageSender withTimeout(Duration timeout) {
        TimedMessageSender.requirePositive(timeout);
        return this;
    }
}
