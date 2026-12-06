package io.github.baevkir.sessionbot;

import org.telegram.telegrambots.meta.api.objects.Update;
import reactor.core.publisher.Flux;

/**
 * Inbound transport + per-chat partitioning. {@code emit} is called once per received update (by
 * the coordinator's {@code consume}); {@code updates()} emits one {@link ChatUpdateStream} per
 * active chat, each carrying that chat's updates in arrival order.
 *
 * <p>Contract: implementations MUST preserve per-chat arrival order within a stream, and SHOULD
 * complete a chat's stream when it goes idle so downstream fan-out slots are freed. The handler
 * dispatching a stream also completes or cancels it itself, well before any idle timeout, once a
 * private chat's conversation closes or errors; an implementation MUST treat that as the end of the current
 * stream for that chat and start a brand new {@link ChatUpdateStream} for it on that chat's next update.
 * A group's stream, which holds a conversation per member, is not ended when one of them closes or fails: it ends
 * when the bus completes it, at a failure outside any member's dispatch, or when its subscriber cancels.
 */
public interface InboundUpdateBus {

    void emit(Update update);

    Flux<ChatUpdateStream> updates();

    /**
     * Takes an update that does not wait in a chat's queue: an inline query, a payment, a tap on an inline message,
     * and every kind that names no chat ({@code emit} gets only updates that do). Dropped by default.
     */
    default void emitFree(Update update) {
    }

    /** The updates {@link #emitFree} took, for the bot to handle on their own. Empty by default. */
    default Flux<UpdateWrapper> freeUpdates() {
        return Flux.empty();
    }
}
