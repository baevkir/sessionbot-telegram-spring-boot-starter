package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.ChatUpdateStream;
import io.github.baevkir.sessionbot.InboundUpdateBus;
import io.github.baevkir.sessionbot.UpdateWrapper;
import lombok.extern.slf4j.Slf4j;
import org.telegram.telegrambots.meta.api.objects.Update;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.time.Duration;
import java.util.Optional;

/**
 * Default in-process {@link InboundUpdateBus}. An update that waits in its chat's queue (see {@link UpdateKinds}) is
 * buffered in a unicast Reactor sink, grouped per chat with {@code groupBy}, and each chat's stream is completed
 * after {@code idleTtl} of inactivity via {@code timeout} (the safety net for abandoned conversations; completed
 * commands are released earlier by the handler). Every other update goes to a second sink behind
 * {@link #freeUpdates()}. The single producer is the bot's intake thread, so {@code emit} uses {@code FAIL_FAST}.
 */
@Slf4j
public class SinkInboundUpdateBus implements InboundUpdateBus {

    private final Sinks.Many<Update> sink = Sinks.many().unicast().onBackpressureBuffer();
    private final Sinks.Many<Update> freeSink = Sinks.many().unicast().onBackpressureBuffer();
    private final Duration idleTtl;

    public SinkInboundUpdateBus(Duration idleTtl) {
        this.idleTtl = idleTtl;
    }

    @Override
    public void emit(Update update) {
        (UpdateKinds.inChatQueue(update) ? sink : freeSink).emitNext(update, Sinks.EmitFailureHandler.FAIL_FAST);
    }

    @Override
    public void emitFree(Update update) {
        freeSink.emitNext(update, Sinks.EmitFailureHandler.FAIL_FAST);
    }

    @Override
    public Flux<ChatUpdateStream> updates() {
        return sink.asFlux()
            .<UpdateWrapper>handle((update, downstream) -> wrapped(update).ifPresent(wrapper -> {
                // a chat-queue update always names its chat; one that does not would break groupBy's key
                if (wrapper.getChatId() == null) {
                    log.warn("Skipping update {} without a chat id", update.getUpdateId());
                    return;
                }
                downstream.next(wrapper);
            }))
            .groupBy(UpdateWrapper::getChatId)
            .map(group -> new ChatUpdateStream(group.key(), group.timeout(idleTtl, Flux.empty())));
    }

    @Override
    public Flux<UpdateWrapper> freeUpdates() {
        return freeSink.asFlux().handle((update, downstream) -> wrapped(update).ifPresent(downstream::next));
    }

    /** A malformed update must never terminate a shared stream (every update flows through it): logged and dropped. */
    private static Optional<UpdateWrapper> wrapped(Update update) {
        try {
            var wrapper = UpdateWrapper.wrap(update);
            // resolved here, inside the guard, so a malformed message (no chat) is dropped rather than ending the stream
            wrapper.getChatId();
            return Optional.of(wrapper);
        } catch (RuntimeException wrapFailure) {
            log.warn("Skipping update {} that failed to wrap", update.getUpdateId(), wrapFailure);
            return Optional.empty();
        }
    }
}
