package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import io.github.baevkir.sessionbot.screen.Screen;
import io.github.baevkir.sessionbot.screen.ScreenSender;
import lombok.extern.slf4j.Slf4j;
import org.telegram.telegrambots.meta.api.methods.ParseMode;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import reactor.core.publisher.Mono;

/**
 * Shows rendered screens through {@link MessageSender}, so it works offline too. An edit goes through
 * {@code MessageSender.edit}, where an unchanged message is a success; one that is gone or cannot be edited sends
 * a new message instead.
 */
@Slf4j
public class MessageScreenSender implements ScreenSender {

    private final MessageSender messageSender;
    private final ScreenRenderer renderer;

    public MessageScreenSender(MessageSender messageSender, ScreenRenderer renderer) {
        this.messageSender = messageSender;
        this.renderer = renderer;
    }

    @Override
    public Mono<Message> onCard(CommandContext context, Screen screen) {
        return Mono.defer(() -> onCard(context, renderer.render(screen, context.getUser())));
    }

    @Override
    public Mono<Message> send(String chatId, Screen screen, User viewer) {
        return Mono.defer(() -> send(chatId, renderer.render(screen, viewer)));
    }

    @Override
    public Mono<Message> show(String chatId, int messageId, Screen screen, User viewer) {
        return Mono.defer(() -> show(chatId, messageId, renderer.render(screen, viewer)));
    }

    /** Edits the context's card and emits it as the context holds it; without an accessible card, sends. */
    public Mono<Message> onCard(CommandContext context, ScreenRenderer.Rendered rendered) {
        var chatId = context.getChatId();
        return context.getOpeningCallbackMessage()
            .filter(Message.class::isInstance)
            .map(Message.class::cast)
            .map(card -> show(chatId, card.getMessageId(), rendered).defaultIfEmpty(card))
            .orElseGet(() -> send(chatId, rendered));
    }

    public Mono<Message> send(String chatId, ScreenRenderer.Rendered rendered) {
        return messageSender.send(SendMessage.builder()
            .chatId(chatId)
            .text(rendered.html())
            .parseMode(ParseMode.HTML)
            .replyMarkup(rendered.keyboard())
            .build());
    }

    public Mono<Message> show(String chatId, int messageId, ScreenRenderer.Rendered rendered) {
        var edit = EditMessageText.builder()
            .chatId(chatId)
            .messageId(messageId)
            .text(rendered.html())
            .parseMode(ParseMode.HTML)
            .replyMarkup(rendered.keyboard())
            .build();
        return messageSender.edit(edit)
            .then(Mono.<Message>empty())
            .onErrorResume(MessageUnavailableException.class, gone -> {
                log.debug("Message {} in chat {} cannot be edited, sending the screen anew", messageId, chatId);
                return send(chatId, rendered);
            });
    }
}
