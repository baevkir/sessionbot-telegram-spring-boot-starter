package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import jakarta.annotation.PreDestroy;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageReplyMarkup;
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
 * The pending deletes of ephemeral messages, in memory, and the close a tap on their close button performs. A
 * restart loses the pending deletes; the close button keeps working, since its tap carries everything it needs.
 */
public class EphemeralTimers {

    /** The callback data of the close button. */
    public static final String CLOSE_DATA = "sessionbot:close";

    private final MessageSender messageSender;
    private final Scheduler scheduler;
    private final Map<String, Disposable> pending = new ConcurrentHashMap<>();

    public EphemeralTimers(MessageSender messageSender, Scheduler scheduler) {
        this.messageSender = messageSender;
        this.scheduler = scheduler;
    }

    @PreDestroy
    public void shutdown() {
        pending.values().forEach(Disposable::dispose);
        pending.clear();
    }

    /** Deletes the message after {@code ttl}, replacing an earlier delete of it; a failure is logged by {@link MessageSender}. */
    public void schedule(String chatId, Integer messageId, Duration ttl) {
        String key = keyOf(chatId, messageId);
        // stored before the timer starts, so a delete that fires at once still finds and removes its own entry
        Disposable.Swap handle = Disposables.swap();
        Disposable earlier = pending.put(key, handle);
        if (earlier != null) {
            earlier.dispose();
        }
        handle.update(Mono.delay(ttl, scheduler)
            .then(Mono.defer(() -> {
                pending.remove(key, handle);
                return messageSender.delete(chatId, messageId);
            }))
            .onErrorComplete()
            .subscribe());
    }

    public void cancel(String chatId, Integer messageId) {
        Disposable handle = pending.remove(keyOf(chatId, messageId));
        if (handle != null) {
            handle.dispose();
        }
    }

    /**
     * Closes the message a close button sat on: deletes it, or, when Telegram refuses (a message over 48 hours
     * old), removes the close button from {@code keyboard}; an unknown ({@code null}) keyboard is left alone, since
     * nothing proves it had a close button. Always completes.
     */
    public Mono<Void> close(String chatId, Integer messageId, InlineKeyboardMarkup keyboard) {
        return Mono.defer(() -> {
                cancel(chatId, messageId);
                return messageSender.delete(chatId, messageId);
            })
            .onErrorResume(MessageUnavailableException.class, refusal -> keyboard == null
                ? Mono.empty()
                : messageSender.edit(EditMessageReplyMarkup.builder()
                    .chatId(chatId)
                    .messageId(messageId)
                    .replyMarkup(withoutClose(keyboard))
                    .build()))
            .onErrorComplete();
    }

    /** How many deletes are still waiting; for tests. */
    int pendingCount() {
        return pending.size();
    }

    private static String keyOf(String chatId, Integer messageId) {
        return chatId + ":" + messageId;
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
