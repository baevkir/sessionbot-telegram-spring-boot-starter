package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageExecutor;
import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import io.github.baevkir.sessionbot.SentMessage;
import io.github.baevkir.sessionbot.TelegramCallException;
import io.github.baevkir.sessionbot.internal.MessageTurns.Change;
import lombok.extern.slf4j.Slf4j;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMediaGroup;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessages;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.slf4j.Logger;
import org.slf4j.event.Level;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.Serializable;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/** The default {@link MessageSender}, over {@link MessageExecutor#executeOrThrow}. */
@Slf4j
public class ExecutorMessageSender implements MessageSender {

    private static final int DELETE_CHUNK = 100;

    private final MessageExecutor messageExecutor;
    private final boolean quiet;
    private final MessageTurns turns;

    public ExecutorMessageSender(MessageExecutor messageExecutor) {
        this(messageExecutor, true);
    }

    /** Without the warning: for a sender the application never asked for, such as a default handler's. */
    ExecutorMessageSender(MessageExecutor messageExecutor, boolean warnWithoutExecuteOrThrow) {
        this(messageExecutor, warnWithoutExecuteOrThrow, false);
    }

    private ExecutorMessageSender(MessageExecutor messageExecutor, boolean warnWithoutExecuteOrThrow, boolean quiet) {
        this.messageExecutor = messageExecutor;
        this.quiet = quiet;
        this.turns = MessageTurns.of(messageExecutor);
        if (warnWithoutExecuteOrThrow && inheritsExecuteOrThrow(messageExecutor)) {
            log.warn("{} does not override executeOrThrow, so MessageSender cannot tell why a call failed: an edit "
                + "that changes nothing or a delete of a message already gone fails instead of completing",
                messageExecutor.getClass().getName());
        }
    }

    @Override
    public Mono<Message> send(PartialBotApiMethod<Message> method) {
        return reported(call(method, TelegramCallClassifier.chatIdOf(method)));
    }

    @Override
    public Mono<SentMessage> sendWithResult(PartialBotApiMethod<Message> method) {
        return reported(classified(method, TelegramCallClassifier.chatIdOf(method),
            () -> messageExecutor.sendOrThrow(method)));
    }

    @Override
    public Mono<List<Message>> sendMediaGroup(SendMediaGroup group) {
        return reported(call(group, group.getChatId())).map(messages -> messages);
    }

    @Override
    public Mono<Void> edit(PartialBotApiMethod<? extends Serializable> edit) {
        return reported(inTurn(MessageTurns.messageOf(edit), Change.replaceable(edit),
            done(call(edit, TelegramCallClassifier.chatIdOf(edit)), TelegramCallClassifier::isNotModified)));
    }

    @Override
    public Mono<Void> delete(String chatId, Integer messageId) {
        if (messageId == null) {
            return Mono.empty();
        }
        var delete = DeleteMessage.builder().chatId(chatId).messageId(messageId).build();
        return reported(inTurn(Optional.of(MessageRef.chat(chatId, messageId)), Change.fixed(delete),
            done(call(delete, chatId), TelegramCallClassifier::isAlreadyDeleted)));
    }

    @Override
    public Mono<Void> delete(String chatId, Collection<Integer> messageIds) {
        List<Integer> ids = messageIds.stream().filter(Objects::nonNull).distinct().toList();
        return reported(Flux.fromIterable(chunksOf(ids))
            .concatMap(chunk -> kept(chatId, chunk))
            .collectList()
            .flatMap(kept -> kept.isEmpty() ? Mono.<Void>empty() : Mono.error(keptRefusal(chatId, kept))));
    }

    @Override
    public Mono<Void> delete(MessageRef ref) {
        return ref.delete()
            .map(delete -> reported(inTurn(Optional.of(ref), Change.fixed(delete),
                done(call(delete, TelegramCallClassifier.chatIdOf(delete)), TelegramCallClassifier::isAlreadyDeleted))))
            .orElseGet(Mono::empty);
    }

    @Override
    public <T extends Serializable> Mono<T> execute(PartialBotApiMethod<T> method) {
        return reported(inTurn(MessageTurns.messageOf(method), Change.fixed(method),
            call(method, TelegramCallClassifier.chatIdOf(method))));
    }

    /** Bounded by {@code timeout}, logging a call with no answer in time as this sender logs a failure. */
    @Override
    public MessageSender withTimeout(Duration timeout) {
        return new TimedMessageSender(this, timeout, quiet);
    }

    @Override
    public MessageSender quiet() {
        return quiet ? this : new ExecutorMessageSender(messageExecutor, false, true);
    }

    /** The quiet view of {@code sender}; one a mock answers with {@code null} is the sender itself. */
    static MessageSender quietOf(MessageSender sender) {
        var quiet = sender.quiet();
        return quiet != null ? quiet : sender;
    }

    /**
     * Logs a failure that reaches a caller as this sender does: with its trace when Telegram gave no answer, at
     * DEBUG for a quiet caller; for one that reports a quiet sender's failures itself.
     */
    static void report(Logger logger, TelegramCallException failure, boolean quiet) {
        var level = quiet ? Level.DEBUG : Level.WARN;
        if (failure.getErrorCode() == null) {
            logger.atLevel(level).setCause(failure).log("Telegram call got no answer");
        } else {
            logger.atLevel(level).log("{} ({})", failure.getMessage(), failure.getClass().getSimpleName());
        }
    }

    /** The call in its turn on the message it changes; a call of no single message runs at once. */
    private <T> Mono<T> inTurn(Optional<MessageRef> message, Change change, Mono<T> call) {
        return message.map(ref -> turns.inTurn(ref, change, call)).orElse(call);
    }

    private <T extends Serializable> Mono<T> call(PartialBotApiMethod<T> method, String chatId) {
        return classified(method, chatId, () -> messageExecutor.executeOrThrow(method));
    }

    /**
     * The call, cold and off the caller's thread; any failure, including no result, is classified. Cancelling it
     * interrupts the call, so a failure after that only means the caller stopped waiting: no one hears of it.
     */
    private static <T> Mono<T> classified(PartialBotApiMethod<?> method, String chatId, Callable<T> call) {
        return Mono.defer(() -> {
            var cancelled = new AtomicBoolean();
            return Mono.fromCallable(() -> {
                    T result = call.call();
                    if (result == null) {
                        throw new TelegramApiException("No result for " + method.getMethod());
                    }
                    return result;
                })
                .subscribeOn(Schedulers.boundedElastic())
                .onErrorMap(error -> TelegramCallClassifier.classify(method, chatId, error))
                .onErrorResume(failure -> cancelled.get(), failure -> {
                    log.debug("{} after its caller stopped waiting", failure.getMessage());
                    return Mono.empty();
                })
                .doOnCancel(() -> cancelled.set(true));
        });
    }

    /** Completes on success and on a failure that means the work is already done. */
    private static Mono<Void> done(Mono<?> call, Predicate<TelegramCallException> alreadyDone) {
        return call.then().onErrorResume(TelegramCallException.class, failure -> {
            if (!alreadyDone.test(failure)) {
                return Mono.error(failure);
            }
            log.debug("Telegram {}: treated as done", failure.getMessage());
            return Mono.empty();
        });
    }

    /** Logs a failure that reaches the caller, once. */
    private <T> Mono<T> reported(Mono<T> call) {
        return call.doOnError(TelegramCallException.class, failure -> report(log, failure, quiet));
    }

    private static boolean inheritsExecuteOrThrow(MessageExecutor messageExecutor) {
        try {
            return messageExecutor.getClass().getMethod("executeOrThrow", PartialBotApiMethod.class)
                .getDeclaringClass() == MessageExecutor.class;
        } catch (NoSuchMethodException ex) {
            return false;
        }
    }

    /**
     * Deletes the messages and emits those Telegram keeps. A deleteMessages holding one it keeps (over 48 hours old)
     * deletes none, so a refused one is split in halves until only the kept messages are left.
     */
    private Flux<Kept> kept(String chatId, List<Integer> ids) {
        var delete = DeleteMessages.builder().chatId(chatId).messageIds(ids).build();
        return done(call(delete, chatId), TelegramCallClassifier::isAlreadyDeleted)
            .thenMany(Flux.<Kept>empty())
            .onErrorResume(MessageUnavailableException.class, refused -> {
                if (ids.size() == 1) {
                    return Flux.just(new Kept(ids.getFirst(), refused));
                }
                log.debug("Telegram refused to delete {} messages in chat {} at once ({}); deleting each half apart",
                    ids.size(), chatId, refused.getDescription());
                var half = ids.size() / 2;
                return Flux.concat(kept(chatId, List.copyOf(ids.subList(0, half))),
                    kept(chatId, List.copyOf(ids.subList(half, ids.size()))));
            });
    }

    /** One refusal for every message Telegram kept: a deleteMessages of their ids, with the first one's answer. */
    private static MessageUnavailableException keptRefusal(String chatId, List<Kept> kept) {
        var first = kept.getFirst().refusal();
        var delete = DeleteMessages.builder().chatId(chatId)
            .messageIds(kept.stream().map(Kept::messageId).toList())
            .build();
        return new MessageUnavailableException(delete, chatId, first.getErrorCode(), first.getDescription(),
            first.getRetryAfter(), first);
    }

    private static List<List<Integer>> chunksOf(List<Integer> ids) {
        List<List<Integer>> chunks = new ArrayList<>();
        for (int i = 0; i < ids.size(); i += DELETE_CHUNK) {
            chunks.add(List.copyOf(ids.subList(i, Math.min(i + DELETE_CHUNK, ids.size()))));
        }
        return chunks;
    }

    /** A message Telegram would not delete, with its refusal. */
    private record Kept(Integer messageId, MessageUnavailableException refusal) {
    }
}
