package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.SelfDeletingMessages;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.i18n.BotLabels;
import io.github.baevkir.sessionbot.screen.Screen;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.CallbackReplyMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * The default {@link SelfDeletingMessages}: sends through {@link MessageSender}, deletes through
 * {@link DeletionTimers}.
 */
public class TimedSelfDeletingMessages implements SelfDeletingMessages {

    private final MessageSender messageSender;
    private final DeletionTimers timers;
    private final BotLabels labels;
    private final ScreenRenderer renderer;

    public TimedSelfDeletingMessages(MessageSender messageSender, DeletionTimers timers, BotLabels labels,
                                     ScreenRenderer renderer) {
        this.messageSender = messageSender;
        this.timers = timers;
        this.labels = labels;
        this.renderer = renderer;
    }

    @Override
    public Mono<Message> send(PartialBotApiMethod<Message> method, Duration ttl) {
        requirePositive(ttl);
        if (method instanceof CallbackReplyMethod reply && reply.isCallbackOnly()) {
            // Telegram answers one with no message, so there is nothing to delete
            return messageSender.sendWithResult(method).flatMap(sent -> Mono.justOrEmpty(sent.message()));
        }
        return messageSender.send(method).doOnNext(message -> timers.schedule(MessageRef.of(message), ttl));
    }

    @Override
    public Mono<Message> send(String chatId, Screen screen, User viewer, Duration ttl) {
        requirePositive(ttl);
        return Mono.defer(() -> send(MessageScreenSender.message(chatId, renderer.render(screen, viewer)).build(),
            ttl));
    }

    @Override
    public Mono<Message> sendClosable(SendMessage message, Duration ttl) {
        requirePositive(ttl);
        return Mono.defer(() -> {
            if (message.getReplyMarkup() != null && !(message.getReplyMarkup() instanceof InlineKeyboardMarkup)) {
                return Mono.error(new IllegalArgumentException(
                    "A message with a " + message.getReplyMarkup().getClass().getSimpleName() + " cannot carry a close row"));
            }
            message.setReplyMarkup(withCloseRow((InlineKeyboardMarkup) message.getReplyMarkup()));
            return send(message, ttl);
        });
    }

    @Override
    public InlineKeyboardRow closeRow() {
        return new InlineKeyboardRow(InlineKeyboardButton.builder()
            .text(labels.closeButton())
            .callbackData(DeletionTimers.CLOSE_DATA)
            .build());
    }

    private static void requirePositive(Duration ttl) {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("The TTL must be positive, was " + ttl);
        }
    }

    /** A new keyboard with the rows of {@code keyboard} and a close row last, unless one is there already. */
    private InlineKeyboardMarkup withCloseRow(InlineKeyboardMarkup keyboard) {
        List<InlineKeyboardRow> rows = new ArrayList<>();
        if (keyboard != null) {
            keyboard.getKeyboard().forEach(row -> rows.add(new InlineKeyboardRow(row)));
        }
        boolean hasClose = rows.stream().flatMap(List::stream)
            .anyMatch(button -> DeletionTimers.CLOSE_DATA.equals(button.getCallbackData()));
        if (!hasClose) {
            rows.add(closeRow());
        }
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }
}
