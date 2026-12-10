package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import reactor.core.Disposable;
import reactor.core.Disposables;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The pending deletes of self-deleting messages, in memory, and the close a tap on their close button performs. A
 * restart loses the pending deletes; the close button keeps working, since its tap carries everything it needs.
 */
@Slf4j
public class DeletionTimers {

    /** The callback data of the close button. */
    public static final String CLOSE_DATA = "sessionbot:close";

    private final MessageSender messageSender;
    private final Scheduler scheduler;
    private final Map<MessageRef, Disposable> pending = new ConcurrentHashMap<>();
    private volatile boolean stopped;

    public DeletionTimers(MessageSender messageSender, Scheduler scheduler) {
        this.messageSender = messageSender;
        this.scheduler = scheduler;
    }

    @PreDestroy
    public void shutdown() {
        stopped = true;
        pending.values().forEach(Disposable::dispose);
        pending.clear();
    }

    /** Deletes the message after {@code ttl}, replacing an earlier delete of it; nothing once shut down. */
    public void schedule(MessageRef message, Duration ttl) {
        if (stopped) {
            log.debug("Shut down, so message {} is not scheduled for deletion", message);
            return;
        }
        // stored before the timer starts, so a delete that fires at once still finds and removes its own entry
        Disposable.Swap handle = Disposables.swap();
        Disposable earlier = pending.put(message, handle);
        if (earlier != null) {
            earlier.dispose();
        }
        if (stopped) {
            // a shutdown came in between: it may have missed this handle
            pending.remove(message, handle);
            handle.dispose();
            return;
        }
        handle.update(Mono.delay(ttl, scheduler)
            .then(Mono.defer(() -> {
                pending.remove(message, handle);
                return MessageDeletes.delete(messageSender, message);
            }))
            .onErrorResume(error -> failed("delete", message, error))
            .subscribe());
    }

    public void cancel(MessageRef message) {
        Disposable handle = pending.remove(message);
        if (handle != null) {
            handle.dispose();
        }
    }

    /**
     * Closes the message a close button sat on: deletes it, or, when Telegram refuses (a message over 48 hours
     * old), removes the close button from {@code keyboard}; an unknown ({@code null}) keyboard is left alone, since
     * nothing proves it had a close button. Always completes.
     */
    public Mono<Void> close(MessageRef message, InlineKeyboardMarkup keyboard) {
        return Mono.defer(() -> {
                cancel(message);
                return MessageDeletes.deleteOrKeep(messageSender, message);
            })
            .onErrorResume(MessageUnavailableException.class, refusal -> keyboard == null
                ? Mono.empty()
                : messageSender.edit(message.editKeyboard(withoutClose(keyboard))))
            .onErrorResume(error -> failed("close", message, error));
    }

    /** How many deletes are still waiting; for tests. */
    int pendingCount() {
        return pending.size();
    }

    /** The default {@link MessageSender} logs each failure already, so this only adds a debug line. */
    private static Mono<Void> failed(String action, MessageRef message, Throwable error) {
        log.debug("The {} of self-deleting message {} failed", action, message, error);
        return Mono.empty();
    }

    /** The keyboard without its close buttons and the rows they leave empty; {@code null} when nothing is left. */
    private static InlineKeyboardMarkup withoutClose(InlineKeyboardMarkup keyboard) {
        List<InlineKeyboardRow> rows = keyboard.getKeyboard().stream()
            .map(row -> new InlineKeyboardRow(row.stream()
                .filter(button -> !CLOSE_DATA.equals(button.getCallbackData()))
                .toList()))
            .filter(row -> !row.isEmpty())
            .toList();
        return rows.isEmpty() ? null : InlineKeyboardMarkup.builder().keyboard(rows).build();
    }
}
