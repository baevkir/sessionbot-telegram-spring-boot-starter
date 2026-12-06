package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.UpdateWrapper;
import org.telegram.telegrambots.meta.api.objects.CallbackQuery;
import org.telegram.telegrambots.meta.api.objects.message.Message;

import java.util.Optional;

/** The ref of the message whose inline button an update tapped. */
public final class TappedMessages {

    private TappedMessages() {
    }

    /**
     * The tapped message's ref; empty when the update is no tap. A tapped ephemeral message without its receiver is
     * the tapper's, since only the receiver can tap it.
     */
    public static Optional<MessageRef> refOf(UpdateWrapper update) {
        var telegramUpdate = update.getUpdate();
        if (telegramUpdate == null || !telegramUpdate.hasCallbackQuery()) {
            return Optional.empty();
        }
        return refOf(telegramUpdate.getCallbackQuery());
    }

    private static Optional<MessageRef> refOf(CallbackQuery tap) {
        if (tap.getInlineMessageId() != null) {
            return Optional.of(MessageRef.inline(tap.getInlineMessageId()));
        }
        var message = tap.getMessage();
        if (message == null) {
            return Optional.empty();
        }
        if (message instanceof Message sent && sent.getEphemeralMessageId() != null && sent.getReceiverUser() == null
            && tap.getFrom() != null) {
            return Optional.of(MessageRef.ephemeral(String.valueOf(sent.getChatId()), tap.getFrom().getId(),
                sent.getEphemeralMessageId()));
        }
        return Optional.of(MessageRef.of(message));
    }
}
