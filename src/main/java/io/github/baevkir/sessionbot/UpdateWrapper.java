package io.github.baevkir.sessionbot;

import io.github.baevkir.sessionbot.internal.MessageDescriptor;
import io.github.baevkir.sessionbot.internal.UpdateKinds;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import org.telegram.telegrambots.meta.api.objects.CallbackQuery;
import org.telegram.telegrambots.meta.api.objects.Contact;
import org.telegram.telegrambots.meta.api.objects.Document;
import org.telegram.telegrambots.meta.api.objects.message.MaybeInaccessibleMessage;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.photo.PhotoSize;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;

import java.util.*;

@Slf4j
@Getter
@ToString
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class UpdateWrapper {
    private Update update;
    @Getter(AccessLevel.NONE)
    private MessageDescriptor messageDescriptor;

    public static UpdateWrapper wrap(Update update) {
        Objects.requireNonNull(update, "Update is null.");
        return new UpdateWrapper(update, describe(update));
    }

    /** Describes {@code update} as if its message text were {@code text}, typed by the same sender. */
    public static UpdateWrapper typed(Update update, String text) {
        Objects.requireNonNull(update, "Update is null.");
        return new UpdateWrapper(update, MessageDescriptor.parseTyped(text));
    }

    /** The chat the update names, whatever its kind; {@code null} for one that names none, such as an inline query. */
    public String getChatId() {
        var chatId = UpdateKinds.chatId(update);
        return chatId == null ? null : String.valueOf(chatId);
    }

    public String getChatType() {
        if (update.hasMessage()) {
            return update.getMessage().getChat().getType();
        }
        if (update.hasCallbackQuery() && update.getCallbackQuery().getMessage() != null) {
            return update.getCallbackQuery().getMessage().getChat().getType();
        }
        return null;
    }

    /** The message's id; empty for an ephemeral message, which Telegram gives id 0. */
    public Optional<Integer> getMessageId() {
        if (!update.hasMessage() || isEphemeral()) {
            return Optional.empty();
        }
        return Optional.ofNullable(update.getMessage()).map(Message::getMessageId);
    }

    /** A message only one member and the bot see, or a tap on such a message. */
    public boolean isEphemeral() {
        if (update.hasMessage()) {
            return update.getMessage().getEphemeralMessageId() != null;
        }
        return getCallbackMessage()
            .filter(Message.class::isInstance)
            .map(tapped -> ((Message) tapped).getEphemeralMessageId() != null)
            .orElse(false);
    }

    public boolean isCommand() {
        return (update.hasMessage() && update.getMessage().isCommand()) || messageDescriptor.isCommand();
    }

    public String getCommand() {
        return messageDescriptor.getCommand();
    }

    /** The bot a typed group command names ({@code /order@MyBot}); empty when it names none. */
    public Optional<String> getAddressee() {
        return Optional.ofNullable(messageDescriptor.getAddressee());
    }

    /** The user who acted (sent, tapped, edited, reacted, paid, …); {@code null} when the update has none. */
    public User getFrom() {
        return UpdateKinds.from(update);
    }

    public List<String> getAnswers() {
        return messageDescriptor.getAnswers();
    }

    public Optional<MaybeInaccessibleMessage> getCallbackMessage() {
        return Optional.of(update)
            .filter(Update::hasCallbackQuery)
            .map(Update::getCallbackQuery)
            .map(CallbackQuery::getMessage);
    }

    public Optional<Document> getDocument() {
        return Optional.ofNullable(update.getMessage()).map(Message::getDocument);
    }

    public Optional<Contact> getContact() {
        return Optional.ofNullable(update.getMessage()).map(Message::getContact);
    }

    public Optional<List<PhotoSize>> getPhotos() {
        return Optional.ofNullable(update.getMessage())
            .filter(Message::hasPhoto)
            .map(Message::getPhoto);
    }

    public Optional<String> getCaption() {
        return Optional.ofNullable(update.getMessage()).map(Message::getCaption);
    }

    public Optional<String> getMediaGroupId() {
        return Optional.ofNullable(update.getMessage()).map(Message::getMediaGroupId);
    }

    public DynamicParameters getDynamicParams() {
        return messageDescriptor.getDynamicParams();
    }

    /** Callback data is wire text the bot built; message text is whatever the user typed. */
    private static MessageDescriptor describe(Update update) {
        if (update.hasCallbackQuery()) {
            return Optional.ofNullable(update.getCallbackQuery().getData())
                .filter(StringUtils::hasText)
                .map(MessageDescriptor::parse)
                .orElseGet(MessageDescriptor::empty);
        }
        if (update.hasMessage()) {
            return Optional.ofNullable(update.getMessage().getText())
                .filter(StringUtils::hasText)
                .map(MessageDescriptor::parseTyped)
                .orElseGet(MessageDescriptor::empty);
        }
        return MessageDescriptor.empty();
    }
}
