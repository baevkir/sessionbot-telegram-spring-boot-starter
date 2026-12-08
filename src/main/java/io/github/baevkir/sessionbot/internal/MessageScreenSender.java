package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import io.github.baevkir.sessionbot.TelegramCallException;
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

    private static final String PRIVATE_CHAT = "private";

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
    public Mono<Void> edit(MessageRef card, Screen screen, User viewer) {
        return Mono.defer(() -> edited(card, renderer.render(screen, viewer)));
    }

    @Override
    public Mono<MessageRef> showOnCard(CommandContext context, Screen screen) {
        return Mono.defer(() -> showOnCard(context, renderer.render(screen, context.getUser())));
    }

    @Override
    public Mono<MessageRef> sendEphemeral(CommandContext context, Screen screen) {
        return Mono.defer(() -> sendEphemeral(context, renderer.render(screen, context.getUser())));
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

    /** As {@code show(card, rendered)}; in a private conversation a chat message that is gone is replaced privately. */
    public Mono<MessageRef> show(CommandContext context, MessageRef card, ScreenRenderer.Rendered rendered) {
        if (context.isEphemeral() && card instanceof MessageRef.Chat) {
            return shownPrivately(card, context, rendered).map(Shown::ref);
        }
        return show(card, rendered);
    }

    public Mono<MessageRef> showOnCard(CommandContext context, ScreenRenderer.Rendered rendered) {
        return shownOnCard(context, rendered).map(Shown::ref);
    }

    /** Sends the screen only to the member who acts; in a private chat, as a plain send. */
    public Mono<MessageRef> sendEphemeral(CommandContext context, ScreenRenderer.Rendered rendered) {
        return sentPrivately(context, rendered).map(Shown::ref);
    }

    /**
     * Shows the screen in place of the tapped card for the tapper only, when the update is a tap on the card the
     * conversation was opened from: an ephemeral card is edited, a public one replaced. Otherwise sends it as
     * {@code sendEphemeral} does; in a private chat, as {@code showOnCard}.
     */
    public Mono<MessageRef> showOnCardEphemeral(CommandContext context, ScreenRenderer.Rendered rendered) {
        return Mono.defer(() -> {
            if (inPrivateChat(context)) {
                return showOnCard(context, rendered);
            }
            var acting = EphemeralSends.actingUpdate(context);
            var card = context.getOpeningCallbackMessageRef();
            if (card.isEmpty() || !card.equals(TappedMessages.refOf(acting))) {
                return sendEphemeral(context, rendered);
            }
            if (card.get() instanceof MessageRef.Ephemeral) {
                return shownPrivately(card.get(), context, rendered).map(Shown::ref);
            }
            var replacement = message(context.getChatId(), rendered).build();
            EphemeralSends.asReplacement(replacement, acting);
            return privately(replacement, context, true).map(Shown::ref);
        });
    }

    private Mono<Shown> shownOnCard(CommandContext context, ScreenRenderer.Rendered rendered) {
        return Mono.defer(() -> {
            var inaccessible = context.getOpeningCallbackMessage().filter(card -> !(card instanceof Message));
            if (inaccessible.isPresent()) {
                return sentAnew(context, rendered);
            }
            return context.getOpeningCallbackMessageRef()
                .map(card -> context.isEphemeral() ? shownPrivately(card, context, rendered) : shown(card, rendered))
                .orElseGet(() -> sentAnew(context, rendered));
        });
    }

    /** A new message with the screen; in a private conversation, only to its member. */
    private Mono<Shown> sentAnew(CommandContext context, ScreenRenderer.Rendered rendered) {
        return context.isEphemeral()
            ? sentPrivately(context, rendered)
            : sent(message(context.getChatId(), rendered).build());
    }

    /** Edits the card; when it is gone or cannot be edited, sends the screen only to the member who acts. */
    private Mono<Shown> shownPrivately(MessageRef card, CommandContext context, ScreenRenderer.Rendered rendered) {
        return edited(card, rendered)
            .thenReturn(new Shown(card, null))
            .onErrorResume(MessageUnavailableException.class, gone -> {
                log.debug("Card {} cannot be edited, sending the screen anew to its member only", card);
                return sentPrivately(context, rendered);
            });
    }

    /** The screen sent only to the member who acts, or sent plainly in a private chat; empty when refused. */
    private Mono<Shown> sentPrivately(CommandContext context, ScreenRenderer.Rendered rendered) {
        return Mono.defer(() -> {
            var send = message(context.getChatId(), rendered).build();
            if (inPrivateChat(context)) {
                return sent(send);
            }
            return privately(send, context, EphemeralSends.asReply(send, context));
        });
    }

    /**
     * Sends {@code send}; a reply Telegram refuses is retried standalone, and what it still refuses is not sent. A
     * call Telegram gave no answer to may have landed, so it is not sent again: it fails.
     */
    private Mono<Shown> privately(SendMessage send, CommandContext context, boolean replies) {
        var attempt = sent(send);
        if (replies) {
            attempt = attempt.onErrorResume(TelegramCallException.class, refused -> {
                if (refused.getErrorCode() == null) {
                    return Mono.error(refused);
                }
                log.debug("A private screen's reply in chat {} was refused ({}); sending it standalone",
                    context.getChatId(), refused.getDescription());
                EphemeralSends.asStandalone(send, context);
                return sent(send);
            });
        }
        return attempt.onErrorResume(TelegramCallException.class, refused -> {
            if (refused.getErrorCode() == null) {
                return Mono.error(refused);
            }
            log.warn("A private screen was not sent only to its member in chat {}: Telegram refused it ({})",
                context.getChatId(), refused.getDescription());
            return Mono.empty();
        });
    }

    /** A chat with one user, where a screen only they see is a plain message. */
    private static boolean inPrivateChat(CommandContext context) {
        var opening = context.getCommandUpdate();
        return opening == null || PRIVATE_CHAT.equals(opening.getChatType());
    }

    private Mono<Shown> shown(MessageRef card, ScreenRenderer.Rendered rendered) {
        return edited(card, rendered)
            .thenReturn(new Shown(card, null))
            .onErrorResume(MessageUnavailableException.class, gone -> sentInPlaceOf(card, rendered, gone));
    }

    private Mono<Void> edited(MessageRef card, ScreenRenderer.Rendered rendered) {
        return messageSender.edit(card.editText(rendered.html(), ParseMode.HTML, rendered.keyboard()));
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

    /** Every new message a screen becomes; a silent one asks for no sound, any other leaves Telegram's default. */
    static SendMessage.SendMessageBuilder<?, ?> message(String chatId, ScreenRenderer.Rendered rendered) {
        return SendMessage.builder()
            .chatId(chatId)
            .text(rendered.html())
            .parseMode(ParseMode.HTML)
            .replyMarkup(rendered.keyboard())
            .disableNotification(rendered.silent() ? Boolean.TRUE : null);
    }

    /** Where a screen ended up; {@code sent} is the message sent in place of the card, {@code null} after an edit. */
    private record Shown(MessageRef ref, Message sent) {
    }
}
