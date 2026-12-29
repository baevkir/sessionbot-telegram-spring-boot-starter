package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageExecutor;
import io.github.baevkir.sessionbot.MessageRef;
import lombok.extern.slf4j.Slf4j;
import org.telegram.telegrambots.meta.api.methods.StopMessageLiveLocation;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.business.DeleteBusinessMessages;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteEphemeralMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessages;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditEphemeralMessageCaption;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditEphemeralMessageMedia;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditEphemeralMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditEphemeralMessageText;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageCaption;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageLiveLocation;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageMedia;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * The turns of the calls that change one message: they run one at a time, in the order they are subscribed, and a
 * waiting call that a newer one covers is dropped. One set per {@link MessageExecutor}, so two bots never share one.
 */
@Slf4j
final class MessageTurns {

    private static final Map<MessageExecutor, MessageTurns> OF_EXECUTOR =
        Collections.synchronizedMap(new WeakHashMap<>());

    /** The messages with a call in flight; guarded by itself. */
    private final Map<MessageRef, Lane> lanes = new HashMap<>();

    MessageTurns() {
    }

    static MessageTurns of(MessageExecutor executor) {
        return OF_EXECUTOR.computeIfAbsent(executor, ignored -> new MessageTurns());
    }

    /**
     * {@code call} at its turn on {@code message}; empty, with no call, when a newer call covers it first. The turn
     * ends before its caller hears the end, so a caller that then waits for the next call of the message is not stuck.
     */
    <T> Mono<T> inTurn(MessageRef message, Change change, Mono<T> call) {
        return Mono.defer(() -> {
            var turn = new Turn(change);
            enter(message, turn);
            return turn.decision()
                .flatMap(runs -> runs ? call : Mono.<T>empty())
                .doOnTerminate(() -> leave(message, turn))
                .doOnCancel(() -> leave(message, turn));
        });
    }

    /** Whether no message has a call waiting or in flight. */
    boolean isIdle() {
        synchronized (lanes) {
            return lanes.isEmpty();
        }
    }

    /** The one message {@code method} changes; empty for a method of none or several. */
    static Optional<MessageRef> messageOf(PartialBotApiMethod<?> method) {
        return switch (method) {
            case EditMessageText edit ->
                chatOrInline(edit.getChatId(), edit.getMessageId(), edit.getBusinessConnectionId(),
                    edit.getInlineMessageId());
            case EditMessageCaption edit ->
                chatOrInline(edit.getChatId(), edit.getMessageId(), edit.getBusinessConnectionId(),
                    edit.getInlineMessageId());
            case EditMessageMedia edit ->
                chatOrInline(edit.getChatId(), edit.getMessageId(), edit.getBusinessConnectionId(),
                    edit.getInlineMessageId());
            case EditMessageReplyMarkup edit ->
                chatOrInline(edit.getChatId(), edit.getMessageId(), edit.getBusinessConnectionId(),
                    edit.getInlineMessageId());
            case EditMessageLiveLocation edit ->
                chatOrInline(edit.getChatId(), edit.getMessageId(), edit.getBusinessConnectionId(),
                    edit.getInlineMessageId());
            case StopMessageLiveLocation stop ->
                chatOrInline(stop.getChatId(), stop.getMessageId(), stop.getBusinessConnectionId(),
                    stop.getInlineMessageId());
            case DeleteMessage delete -> chatOrInline(delete.getChatId(), delete.getMessageId(), null, null);
            case EditEphemeralMessageText edit ->
                ephemeral(edit.getChatId(), edit.getReceiverUserId(), edit.getEphemeralMessageId());
            case EditEphemeralMessageCaption edit ->
                ephemeral(edit.getChatId(), edit.getReceiverUserId(), edit.getEphemeralMessageId());
            case EditEphemeralMessageMedia edit ->
                ephemeral(edit.getChatId(), edit.getReceiverUserId(), edit.getEphemeralMessageId());
            case EditEphemeralMessageReplyMarkup edit ->
                ephemeral(edit.getChatId(), edit.getReceiverUserId(), edit.getEphemeralMessageId());
            case DeleteEphemeralMessage delete ->
                ephemeral(delete.getChatId(), delete.getReceiverUserId(), delete.getEphemeralMessageId());
            default -> Optional.empty();
        };
    }

    /** Runs {@code turn} on a free message, else queues it, dropping the waiting turns it covers. */
    private void enter(MessageRef message, Turn turn) {
        List<Turn> dropped = new ArrayList<>();
        boolean runs;
        synchronized (lanes) {
            var lane = lanes.get(message);
            runs = lane == null;
            if (runs) {
                lanes.put(message, new Lane(turn));
            } else {
                var waiting = lane.waiting.iterator();
                while (waiting.hasNext()) {
                    var older = waiting.next();
                    if (turn.change.covers(older.change)) {
                        waiting.remove();
                        dropped.add(older);
                    }
                }
                lane.waiting.addLast(turn);
            }
        }
        for (var older : dropped) {
            log.debug("{} of {} dropped: a newer one carries its change", older.change.method().getSimpleName(),
                message);
            older.decide(false);
        }
        if (runs) {
            turn.decide(true);
        }
    }

    /** The turn in flight hands the message to the next one, or frees it; a waiting one leaves the queue. */
    private void leave(MessageRef message, Turn turn) {
        Turn next = null;
        synchronized (lanes) {
            var lane = lanes.get(message);
            if (lane == null) {
                return;
            }
            if (lane.running == turn) {
                next = lane.waiting.pollFirst();
                if (next == null) {
                    lanes.remove(message);
                } else {
                    lane.running = next;
                }
            } else {
                lane.waiting.remove(turn);
            }
        }
        if (next != null) {
            next.decide(true);
        }
    }

    private static Optional<MessageRef> chatOrInline(String chatId, Integer messageId, String businessConnectionId,
                                                     String inlineMessageId) {
        if (inlineMessageId != null) {
            return Optional.of(MessageRef.inline(inlineMessageId));
        }
        if (chatId == null || messageId == null) {
            return Optional.empty();
        }
        return Optional.of(new MessageRef.Chat(chatId, messageId, businessConnectionId));
    }

    private static Optional<MessageRef> ephemeral(String chatId, Long receiverUserId, Integer ephemeralMessageId) {
        if (chatId == null || receiverUserId == null || ephemeralMessageId == null) {
            return Optional.empty();
        }
        return Optional.of(MessageRef.ephemeral(chatId, receiverUserId, ephemeralMessageId));
    }

    /** What a call changes, which decides whether a newer call of the same message carries it. */
    record Change(Class<?> method, boolean keyboardOnly, boolean replaceable) {

        /** An edit, which a newer edit may drop; a delete passed as one is never dropped. */
        static Change replaceable(PartialBotApiMethod<?> edit) {
            return new Change(edit.getClass(), isKeyboardOnly(edit), !isDelete(edit));
        }

        /** A call that is never dropped and drops nothing: a delete, or one whose caller reads Telegram's answer. */
        static Change fixed(PartialBotApiMethod<?> method) {
            return new Change(method.getClass(), isKeyboardOnly(method), false);
        }

        /** Whether this call, the newer one, carries everything {@code waiting} would change. */
        boolean covers(Change waiting) {
            return replaceable && waiting.replaceable
                && (method == waiting.method || waiting.keyboardOnly && !keyboardOnly);
        }

        private static boolean isKeyboardOnly(PartialBotApiMethod<?> method) {
            return method instanceof EditMessageReplyMarkup || method instanceof EditEphemeralMessageReplyMarkup;
        }

        private static boolean isDelete(PartialBotApiMethod<?> method) {
            return method instanceof DeleteMessage || method instanceof DeleteEphemeralMessage
                || method instanceof DeleteMessages || method instanceof DeleteBusinessMessages;
        }
    }

    /** A message's call in flight and the calls waiting for it, oldest first. */
    private static final class Lane {

        private final Deque<Turn> waiting = new ArrayDeque<>();
        private Turn running;

        private Lane(Turn running) {
            this.running = running;
        }
    }

    /** One call's place: decided once, to run or to be dropped. */
    private static final class Turn {

        private final Change change;
        private final Sinks.One<Boolean> decided = Sinks.one();

        private Turn(Change change) {
            this.change = change;
        }

        private Mono<Boolean> decision() {
            return decided.asMono();
        }

        private void decide(boolean runs) {
            decided.tryEmitValue(runs);
        }
    }
}
