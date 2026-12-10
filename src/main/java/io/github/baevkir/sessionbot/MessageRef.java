package io.github.baevkir.sessionbot;

import org.telegram.telegrambots.meta.api.methods.botapimethods.BotApiMethod;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.business.DeleteBusinessMessages;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteEphemeralMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditEphemeralMessageCaption;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditEphemeralMessageMedia;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditEphemeralMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditEphemeralMessageText;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageCaption;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageLiveLocation;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageMedia;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.media.InputMedia;
import org.telegram.telegrambots.meta.api.objects.message.MaybeInaccessibleMessage;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;

import java.io.Serializable;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A message as Telegram addresses it for edits and deletes: one in a chat, one only a single member sees
 * (ephemeral), or one sent through inline mode. Each kind builds its own telegrambots methods.
 */
public sealed interface MessageRef permits MessageRef.Chat, MessageRef.Ephemeral, MessageRef.Inline {

    /**
     * The ref of a message Telegram gave the bot. A message with only one of an ephemeral id and a receiver is
     * refused rather than taken for a chat message, whose fallbacks reach the whole chat.
     */
    static MessageRef of(MaybeInaccessibleMessage message) {
        Objects.requireNonNull(message, "message");
        var chatId = String.valueOf(message.getChatId());
        if (!(message instanceof Message sent)) {
            return new Chat(chatId, message.getMessageId(), null);
        }
        var ephemeralMessageId = sent.getEphemeralMessageId();
        var receiver = sent.getReceiverUser();
        if (ephemeralMessageId == null && receiver == null) {
            return new Chat(chatId, sent.getMessageId(), sent.getBusinessConnectionId());
        }
        if (ephemeralMessageId == null || receiver == null) {
            throw new IllegalArgumentException("An ephemeral message in chat " + chatId
                + " needs both its id and its receiver; it has id " + ephemeralMessageId + " and receiver "
                + (receiver == null ? null : receiver.getId()));
        }
        return new Ephemeral(chatId, receiver.getId(), ephemeralMessageId);
    }

    static MessageRef chat(String chatId, int messageId) {
        return new Chat(chatId, messageId, null);
    }

    static MessageRef ephemeral(String chatId, long receiverUserId, int ephemeralMessageId) {
        return new Ephemeral(chatId, receiverUserId, ephemeralMessageId);
    }

    static MessageRef inline(String inlineMessageId) {
        return new Inline(inlineMessageId);
    }

    /** Replaces the message's text and keyboard; a {@code null} keyboard removes it. */
    BotApiMethod<? extends Serializable> editText(String text, String parseMode, InlineKeyboardMarkup keyboard);

    /** Replaces the message's file, its caption with it, and its keyboard; a {@code null} keyboard removes it. */
    PartialBotApiMethod<? extends Serializable> editMedia(InputMedia media, InlineKeyboardMarkup keyboard);

    /** Replaces the caption of the message's file, and its keyboard; {@code null} removes either. */
    BotApiMethod<? extends Serializable> editCaption(String caption, String parseMode, InlineKeyboardMarkup keyboard);

    /** Replaces the message's keyboard; {@code null} removes it. */
    BotApiMethod<? extends Serializable> editKeyboard(InlineKeyboardMarkup keyboard);

    /**
     * Moves the message's live location, and replaces its keyboard; empty for an ephemeral message, which Telegram
     * cannot edit so.
     */
    Optional<BotApiMethod<? extends Serializable>> editLiveLocation(double latitude, double longitude,
                                                                    InlineKeyboardMarkup keyboard);

    /** Deletes the message; empty for an inline message, which Telegram cannot delete. */
    Optional<BotApiMethod<Boolean>> delete();

    /** A message in a chat; {@code businessConnectionId} is set when the bot sent it for a business account. */
    record Chat(String chatId, int messageId, String businessConnectionId) implements MessageRef {

        public Chat {
            Objects.requireNonNull(chatId, "chatId");
        }

        @Override
        public BotApiMethod<? extends Serializable> editText(String text, String parseMode,
                                                           InlineKeyboardMarkup keyboard) {
            return EditMessageText.builder()
                .chatId(chatId)
                .messageId(messageId)
                .businessConnectionId(businessConnectionId)
                .text(text)
                .parseMode(parseMode)
                .replyMarkup(keyboard)
                .build();
        }

        @Override
        public PartialBotApiMethod<? extends Serializable> editMedia(InputMedia media, InlineKeyboardMarkup keyboard) {
            return EditMessageMedia.builder()
                .chatId(chatId)
                .messageId(messageId)
                .businessConnectionId(businessConnectionId)
                .media(media)
                .replyMarkup(keyboard)
                .build();
        }

        @Override
        public BotApiMethod<? extends Serializable> editCaption(String caption, String parseMode,
                                                              InlineKeyboardMarkup keyboard) {
            return EditMessageCaption.builder()
                .chatId(chatId)
                .messageId(messageId)
                .businessConnectionId(businessConnectionId)
                .caption(caption)
                .parseMode(parseMode)
                .replyMarkup(keyboard)
                .build();
        }

        @Override
        public BotApiMethod<? extends Serializable> editKeyboard(InlineKeyboardMarkup keyboard) {
            return EditMessageReplyMarkup.builder()
                .chatId(chatId)
                .messageId(messageId)
                .businessConnectionId(businessConnectionId)
                .replyMarkup(keyboard)
                .build();
        }

        @Override
        public Optional<BotApiMethod<? extends Serializable>> editLiveLocation(double latitude, double longitude,
                                                                               InlineKeyboardMarkup keyboard) {
            return Optional.of(EditMessageLiveLocation.builder()
                .chatId(chatId)
                .messageId(messageId)
                .businessConnectionId(businessConnectionId)
                .latitude(latitude)
                .longitude(longitude)
                .replyMarkup(keyboard)
                .build());
        }

        @Override
        public Optional<BotApiMethod<Boolean>> delete() {
            if (businessConnectionId != null) {
                return Optional.of(DeleteBusinessMessages.builder()
                    .businessConnectionId(businessConnectionId)
                    .messageIds(List.of(messageId))
                    .build());
            }
            return Optional.of(DeleteMessage.builder().chatId(chatId).messageId(messageId).build());
        }
    }

    /**
     * A message only {@code receiverUserId} sees in the chat. Telegram may reuse an ephemeral id once its message is
     * deleted or expires, so don't keep such a ref long.
     */
    record Ephemeral(String chatId, long receiverUserId, int ephemeralMessageId) implements MessageRef {

        public Ephemeral {
            Objects.requireNonNull(chatId, "chatId");
        }

        @Override
        public BotApiMethod<? extends Serializable> editText(String text, String parseMode,
                                                           InlineKeyboardMarkup keyboard) {
            return EditEphemeralMessageText.builder()
                .chatId(chatId)
                .receiverUserId(receiverUserId)
                .ephemeralMessageId(ephemeralMessageId)
                .text(text)
                .parseMode(parseMode)
                .replyMarkup(keyboard)
                .build();
        }

        @Override
        public PartialBotApiMethod<? extends Serializable> editMedia(InputMedia media, InlineKeyboardMarkup keyboard) {
            return EditEphemeralMessageMedia.builder()
                .chatId(chatId)
                .receiverUserId(receiverUserId)
                .ephemeralMessageId(ephemeralMessageId)
                .media(media)
                .replyMarkup(keyboard)
                .build();
        }

        @Override
        public BotApiMethod<? extends Serializable> editCaption(String caption, String parseMode,
                                                              InlineKeyboardMarkup keyboard) {
            return EditEphemeralMessageCaption.builder()
                .chatId(chatId)
                .receiverUserId(receiverUserId)
                .ephemeralMessageId(ephemeralMessageId)
                .caption(caption)
                .parseMode(parseMode)
                .replyMarkup(keyboard)
                .build();
        }

        @Override
        public BotApiMethod<? extends Serializable> editKeyboard(InlineKeyboardMarkup keyboard) {
            return EditEphemeralMessageReplyMarkup.builder()
                .chatId(chatId)
                .receiverUserId(receiverUserId)
                .ephemeralMessageId(ephemeralMessageId)
                .replyMarkup(keyboard)
                .build();
        }

        @Override
        public Optional<BotApiMethod<? extends Serializable>> editLiveLocation(double latitude, double longitude,
                                                                               InlineKeyboardMarkup keyboard) {
            return Optional.empty();
        }

        @Override
        public Optional<BotApiMethod<Boolean>> delete() {
            return Optional.of(DeleteEphemeralMessage.builder()
                .chatId(chatId)
                .receiverUserId(receiverUserId)
                .ephemeralMessageId(ephemeralMessageId)
                .build());
        }
    }

    /** A message sent through inline mode, which has no chat the bot knows. */
    record Inline(String inlineMessageId) implements MessageRef {

        public Inline {
            Objects.requireNonNull(inlineMessageId, "inlineMessageId");
        }

        @Override
        public BotApiMethod<? extends Serializable> editText(String text, String parseMode,
                                                           InlineKeyboardMarkup keyboard) {
            return EditMessageText.builder()
                .inlineMessageId(inlineMessageId)
                .text(text)
                .parseMode(parseMode)
                .replyMarkup(keyboard)
                .build();
        }

        @Override
        public PartialBotApiMethod<? extends Serializable> editMedia(InputMedia media, InlineKeyboardMarkup keyboard) {
            return EditMessageMedia.builder().inlineMessageId(inlineMessageId).media(media).replyMarkup(keyboard)
                .build();
        }

        @Override
        public BotApiMethod<? extends Serializable> editCaption(String caption, String parseMode,
                                                              InlineKeyboardMarkup keyboard) {
            return EditMessageCaption.builder()
                .inlineMessageId(inlineMessageId)
                .caption(caption)
                .parseMode(parseMode)
                .replyMarkup(keyboard)
                .build();
        }

        @Override
        public BotApiMethod<? extends Serializable> editKeyboard(InlineKeyboardMarkup keyboard) {
            return EditMessageReplyMarkup.builder().inlineMessageId(inlineMessageId).replyMarkup(keyboard).build();
        }

        @Override
        public Optional<BotApiMethod<? extends Serializable>> editLiveLocation(double latitude, double longitude,
                                                                               InlineKeyboardMarkup keyboard) {
            return Optional.of(EditMessageLiveLocation.builder()
                .inlineMessageId(inlineMessageId)
                .latitude(latitude)
                .longitude(longitude)
                .replyMarkup(keyboard)
                .build());
        }

        @Override
        public Optional<BotApiMethod<Boolean>> delete() {
            return Optional.empty();
        }
    }
}
