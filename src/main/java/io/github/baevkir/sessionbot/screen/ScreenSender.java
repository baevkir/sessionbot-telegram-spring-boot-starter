package io.github.baevkir.sessionbot.screen;

import io.github.baevkir.sessionbot.CommandContext;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import reactor.core.publisher.Mono;

/**
 * Shows a screen from app code, when the caller needs the message it ended up in or is outside a command. Each
 * {@code Mono} is cold. It fails with a {@code TelegramCallException} left after the fallbacks, or with an
 * {@code IllegalArgumentException} when the screen does not render. {@code viewer} picks the locale; {@code null}
 * is the bot-wide one.
 */
public interface ScreenSender {

    /**
     * Edits the card the context was opened from, else sends a new message, as {@code Response.onCard} does;
     * emits the card as the context holds it (its id is right, its text and keyboard are the earlier ones), or
     * the message sent in its place.
     */
    Mono<Message> onCard(CommandContext context, Screen screen);

    Mono<Message> send(String chatId, Screen screen, User viewer);

    /** Edits the message, completing empty; when it is gone or cannot be edited, sends a new one and emits it. */
    Mono<Message> show(String chatId, int messageId, Screen screen, User viewer);
}
