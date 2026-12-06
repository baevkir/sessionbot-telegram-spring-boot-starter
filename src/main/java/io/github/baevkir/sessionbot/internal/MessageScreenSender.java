package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import io.github.baevkir.sessionbot.screen.Screen;
import io.github.baevkir.sessionbot.screen.ScreenSender;
import lombok.extern.slf4j.Slf4j;
import org.telegram.telegrambots.meta.api.methods.ParseMode;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.ephemeral.EphemeralMessageParameters;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import reactor.core.publisher.Mono;

import java.util.Optional;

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

    @Override
    public Mono<MessageRef> show(MessageRef card, Screen screen, User viewer) {
        return Mono.defer(() -> show(card, renderer.render(screen, viewer)));
    }

    @Override
    public Mono<MessageRef> showOnCard(CommandContext context, Screen screen) {
        return Mono.defer(() -> showOnCard(context, renderer.render(screen, context.getUser())));
    }

    /**
     * Edits the context's card and emits it as the context holds it, or nothing for an inline-mode card; when it
     * is gone or inaccessible, sends and emits the message sent.
     */
    public Mono<Message> onCard(CommandContext context, ScreenRenderer.Rendered rendered) {
        var card = context.getOpeningCallbackMessage().filter(Message.class::isInstance).map(Message.class::cast);
        return shownOnCard(context, rendered).flatMap(shown -> Mono.justOrEmpty(
            shown.sent() != null ? Optional.of(shown.sent()) : card));
    }

    public Mono<Message> send(String chatId, ScreenRenderer.Rendered rendered) {
        return messageSender.send(message(chatId, rendered).build());
    }

    public Mono<Message> show(String chatId, int messageId, ScreenRenderer.Rendered rendered) {
        return shown(MessageRef.chat(chatId, messageId), rendered).mapNotNull(Shown::sent);
    }

    public Mono<MessageRef> show(MessageRef card, ScreenRenderer.Rendered rendered) {
        return shown(card, rendered).map(Shown::ref);
    }

    public Mono<MessageRef> showOnCard(CommandContext context, ScreenRenderer.Rendered rendered) {
        return shownOnCard(context, rendered).map(Shown::ref);
    }

    private Mono<Shown> shownOnCard(CommandContext context, ScreenRenderer.Rendered rendered) {
        return Mono.defer(() -> {
            var inaccessible = context.getOpeningCallbackMessage().filter(card -> !(card instanceof Message));
            if (inaccessible.isPresent()) {
                return sent(message(context.getChatId(), rendered).build());
            }
            return context.getOpeningCallbackMessageRef()
                .map(card -> shown(card, rendered))
                .orElseGet(() -> sent(message(context.getChatId(), rendered).build()));
        });
    }

    private Mono<Shown> shown(MessageRef card, ScreenRenderer.Rendered rendered) {
        return messageSender.edit(card.editText(rendered.html(), ParseMode.HTML, rendered.keyboard()))
            .thenReturn(new Shown(card, null))
            .onErrorResume(MessageUnavailableException.class, gone -> sentInPlaceOf(card, rendered, gone));
    }

    private Mono<Shown> sentInPlaceOf(MessageRef card, ScreenRenderer.Rendered rendered,
                                      MessageUnavailableException gone) {
        return switch (card) {
            case MessageRef.Chat chat -> {
                log.debug("Message {} in chat {} cannot be edited, sending the screen anew", chat.messageId(),
                    chat.chatId());
                yield sent(message(chat.chatId(), rendered).businessConnectionId(chat.businessConnectionId()).build());
            }
            case MessageRef.Ephemeral ephemeral -> {
                log.debug("Ephemeral message {} in chat {} cannot be edited, sending the screen anew to user {}",
                    ephemeral.ephemeralMessageId(), ephemeral.chatId(), ephemeral.receiverUserId());
                yield sent(message(ephemeral.chatId(), rendered)
                    .ephemeralMessageParameters(EphemeralMessageParameters.builder()
                        .receiverUserId(ephemeral.receiverUserId())
                        .build())
                    .build());
            }
            case MessageRef.Inline inline -> {
                log.debug("Inline message {} cannot be edited and has no chat to send the screen to",
                    inline.inlineMessageId());
                yield Mono.error(gone);
            }
        };
    }

    private Mono<Shown> sent(SendMessage send) {
        return messageSender.send(send).map(message -> new Shown(MessageRef.of(message), message));
    }

    private static SendMessage.SendMessageBuilder<?, ?> message(String chatId, ScreenRenderer.Rendered rendered) {
        return SendMessage.builder()
            .chatId(chatId)
            .text(rendered.html())
            .parseMode(ParseMode.HTML)
            .replyMarkup(rendered.keyboard());
    }

    /** Where a screen ended up; {@code sent} is the message sent in place of the card, {@code null} after an edit. */
    private record Shown(MessageRef ref, Message sent) {
    }
}
