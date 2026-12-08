package io.github.baevkir.sessionbot;

import io.github.baevkir.sessionbot.screen.Screen;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import reactor.core.publisher.Mono;

import java.time.Duration;

/**
 * Sends messages that delete themselves after a time-to-live, and the close button that deletes a message at once.
 * Each {@code Mono} is cold, and a failed send fails it as {@link MessageSender#send} does. The timers live in
 * memory, so a restart loses them; the close button's caption is in the bot's own language, not the person's.
 * They are ordinary messages everyone in the chat sees, not Telegram's ephemeral messages.
 */
public interface SelfDeletingMessages {

    /**
     * Sends a message that deletes itself after ttl; a callback-only reply (one only the tapper sees) has no
     * message to delete, so it completes empty.
     */
    Mono<Message> send(PartialBotApiMethod<Message> method, Duration ttl);

    /**
     * Sends the screen, in {@code viewer}'s language ({@code null}: the bot's), as a message that deletes itself after
     * ttl; a {@code Button.close()} on it deletes it at once. The default cannot send a screen.
     */
    default Mono<Message> send(String chatId, Screen screen, User viewer, Duration ttl) {
        return Mono.error(new UnsupportedOperationException(
            getClass().getSimpleName() + " cannot send a screen; the starter's SelfDeletingMessages can"));
    }

    /** Sends a text message with a close row under its keyboard; it deletes itself after ttl. */
    Mono<Message> sendClosable(SendMessage message, Duration ttl);

    /** A one-button row that deletes the message it sits on; for any inline keyboard, with or without a TTL. */
    InlineKeyboardRow closeRow();
}
