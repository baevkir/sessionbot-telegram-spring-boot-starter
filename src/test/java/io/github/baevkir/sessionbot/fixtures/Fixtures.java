package io.github.baevkir.sessionbot.fixtures;

import io.github.baevkir.sessionbot.internal.ConversationState;
import io.github.baevkir.sessionbot.i18n.BotLabels;
import io.github.baevkir.sessionbot.i18n.ConfiguredLocaleProvider;
import io.github.baevkir.sessionbot.i18n.LocaleProvider;
import io.github.baevkir.sessionbot.UpdateWrapper;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.mockito.Mockito;
import org.telegram.telegrambots.meta.api.objects.CallbackQuery;
import org.telegram.telegrambots.meta.api.objects.ChatJoinRequest;
import org.telegram.telegrambots.meta.api.objects.chatmember.ChatMember;
import org.telegram.telegrambots.meta.api.objects.chatmember.ChatMemberUpdated;
import org.telegram.telegrambots.meta.api.objects.location.Location;
import org.telegram.telegrambots.meta.api.objects.Contact;
import org.telegram.telegrambots.meta.api.objects.Document;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.chat.Chat;
import org.telegram.telegrambots.meta.api.objects.inlinequery.InlineQuery;
import org.telegram.telegrambots.meta.api.objects.message.MessageGenerationStopped;
import org.telegram.telegrambots.meta.api.objects.reactions.MessageReactionUpdated;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.photo.PhotoSize;

import java.util.List;
import java.util.Locale;

/** Builds Telegram DTOs and session objects from wire strings for tests. */
public final class Fixtures {

    public static final long CHAT_ID = 4242L;
    public static final long GROUP_ID = -1004242L;
    public static final String BOT_USERNAME = "TestBot";

    private Fixtures() {
    }

    public static User user(String username) {
        return user(7L, username);
    }

    public static User user(long id, String username) {
        return User.builder()
            .id(id)
            .userName(username)
            .firstName("Test")
            .isBot(false)
            .build();
    }

    public static User alice() {
        return user(7L, "alice");
    }

    public static User bob() {
        return user(8L, "bob");
    }

    /** The bot itself, as Telegram names it in the messages it sent. */
    public static User bot() {
        return User.builder()
            .id(4200L)
            .userName(BOT_USERNAME)
            .firstName("Bot")
            .isBot(true)
            .build();
    }

    /** A message {@code from} sent in the supergroup {@link #GROUP_ID}. */
    public static Message groupMessage(int messageId, User from, String text) {
        return Message.builder()
            .messageId(messageId)
            .chat(Chat.builder().id(GROUP_ID).type("supergroup").build())
            .from(from)
            .text(text)
            .build();
    }

    public static Update groupMessageUpdate(int updateId, int messageId, User from, String text) {
        var update = new Update();
        update.setUpdateId(updateId);
        update.setMessage(groupMessage(messageId, from, text));
        return update;
    }

    /** {@code from}'s reply in the supergroup to the bot's message {@code repliedToMessageId}. */
    public static Update groupReplyUpdate(int updateId, int messageId, User from, String text,
                                          int repliedToMessageId) {
        var update = groupMessageUpdate(updateId, messageId, from, text);
        update.getMessage().setReplyToMessage(groupMessage(repliedToMessageId, bot(), "prompt"));
        return update;
    }

    /** {@code from}'s tap on a button of the bot's message {@code tappedMessageId} in the supergroup. */
    public static Update groupTapUpdate(int updateId, int tappedMessageId, User from, String data) {
        var callback = new CallbackQuery();
        callback.setId("cb-" + updateId);
        callback.setData(data);
        callback.setFrom(from);
        callback.setMessage(groupMessage(tappedMessageId, bot(), "question"));
        var update = new Update();
        update.setUpdateId(updateId);
        update.setCallbackQuery(callback);
        return update;
    }

    /** A message only {@code receiver} sees in the supergroup {@link #GROUP_ID}; Telegram gives it message id 0. */
    public static Message groupEphemeralMessage(int ephemeralMessageId, User from, User receiver, String text) {
        return Message.builder()
            .messageId(0)
            .ephemeralMessageId(ephemeralMessageId)
            .chat(Chat.builder().id(GROUP_ID).type("supergroup").build())
            .from(from)
            .receiverUser(receiver)
            .text(text)
            .build();
    }

    /** {@code from}'s command picked from a menu that marks it ephemeral, so only the bot sees it. */
    public static Update groupEphemeralCommandUpdate(int updateId, int ephemeralMessageId, User from, String text) {
        var update = new Update();
        update.setUpdateId(updateId);
        update.setMessage(groupEphemeralMessage(ephemeralMessageId, from, bot(), text));
        return update;
    }

    /** {@code from}'s ephemeral reply to the bot's ephemeral prompt {@code promptEphemeralId}. */
    public static Update groupEphemeralReplyUpdate(int updateId, int ephemeralMessageId, User from, String text,
                                                   int promptEphemeralId) {
        var update = groupEphemeralCommandUpdate(updateId, ephemeralMessageId, from, text);
        update.getMessage().setReplyToMessage(groupEphemeralMessage(promptEphemeralId, bot(), from, "prompt"));
        return update;
    }

    /** {@code from}'s tap on a button of the bot's message {@code tappedEphemeralId}, which only they see. */
    public static Update groupEphemeralTapUpdate(int updateId, int tappedEphemeralId, User from, String data) {
        var callback = new CallbackQuery();
        callback.setId("cb-" + updateId);
        callback.setData(data);
        callback.setFrom(from);
        callback.setMessage(groupEphemeralMessage(tappedEphemeralId, bot(), from, "prompt"));
        var update = new Update();
        update.setUpdateId(updateId);
        update.setCallbackQuery(callback);
        return update;
    }

    /** An ephemeral message in the private chat {@link #CHAT_ID}, which Telegram is not known to send. */
    public static Update privateEphemeralMessageUpdate(int updateId, int ephemeralMessageId, String text) {
        var update = new Update();
        update.setUpdateId(updateId);
        update.setMessage(Message.builder()
            .messageId(0)
            .ephemeralMessageId(ephemeralMessageId)
            .chat(Chat.builder().id(CHAT_ID).type("private").build())
            .from(user("tester"))
            .receiverUser(bot())
            .text(text)
            .build());
        return update;
    }

    public static Message message(long chatId, int messageId, String text) {
        return Message.builder()
            .messageId(messageId)
            .chat(Chat.builder().id(chatId).type("private").build())
            .from(user("tester"))
            .text(text)
            .build();
    }

    /** A message the bot sent on behalf of a business account. */
    public static Message businessMessage(long chatId, int messageId, String businessConnectionId) {
        var message = message(chatId, messageId, "business");
        message.setBusinessConnectionId(businessConnectionId);
        return message;
    }

    /** A message only {@code receiver} sees in a group; Telegram's message id for it is unknown, so it has none. */
    public static Message ephemeralMessage(long chatId, int ephemeralMessageId, User receiver) {
        return Message.builder()
            .chat(Chat.builder().id(chatId).type("supergroup").build())
            .text("ephemeral")
            .ephemeralMessageId(ephemeralMessageId)
            .receiverUser(receiver)
            .build();
    }

    /** A message-based update; command-ness is driven by the leading '/' in text. */
    public static Update messageUpdate(int updateId, long chatId, int messageId, String text) {
        var update = new Update();
        update.setUpdateId(updateId);
        update.setMessage(message(chatId, messageId, text));
        return update;
    }

    /** A message in the private chat {@code chatId} replying to the bot's message {@code repliedToMessageId}. */
    public static Update replyUpdate(int updateId, long chatId, int messageId, String text, int repliedToMessageId) {
        var update = messageUpdate(updateId, chatId, messageId, text);
        update.getMessage().setReplyToMessage(message(chatId, repliedToMessageId, "prompt"));
        return update;
    }

    /** A message-based update carrying a document and no text. */
    public static Update documentUpdate(int updateId, long chatId, int messageId, String fileName) {
        var document = new Document();
        document.setFileId("file-" + updateId);
        document.setFileUniqueId("ufile-" + updateId);
        document.setFileName(fileName);
        var message = Message.builder()
            .messageId(messageId)
            .chat(Chat.builder().id(chatId).type("private").build())
            .from(user("tester"))
            .document(document)
            .build();
        var update = new Update();
        update.setUpdateId(updateId);
        update.setMessage(message);
        return update;
    }

    /** A message-based update carrying a two-size photo, an optional caption and media group, and no text. */
    public static Update photoUpdate(int updateId, long chatId, int messageId, String caption, String mediaGroupId) {
        var message = Message.builder()
            .messageId(messageId)
            .chat(Chat.builder().id(chatId).type("private").build())
            .from(user("tester"))
            .photo(List.of(
                PhotoSize.builder().fileId("small-" + updateId).fileUniqueId("usmall-" + updateId)
                    .width(90).height(90).fileSize(1000).build(),
                PhotoSize.builder().fileId("large-" + updateId).fileUniqueId("ularge-" + updateId)
                    .width(1280).height(1280).fileSize(90000).build()))
            .caption(caption)
            .mediaGroupId(mediaGroupId)
            .build();
        var update = new Update();
        update.setUpdateId(updateId);
        update.setMessage(message);
        return update;
    }

    /** A message-based update carrying a shared contact and no text. */
    public static Update contactUpdate(int updateId, long chatId, int messageId, long contactUserId) {
        var contact = new Contact();
        contact.setUserId(contactUserId);
        contact.setPhoneNumber("+380000000" + updateId);
        contact.setFirstName("Contact");
        var message = Message.builder()
            .messageId(messageId)
            .chat(Chat.builder().id(chatId).type("private").build())
            .from(user("tester"))
            .contact(contact)
            .build();
        var update = new Update();
        update.setUpdateId(updateId);
        update.setMessage(message);
        return update;
    }

    /** A callback-query update carrying wire data; its message is the question message. */
    public static Update callbackUpdate(int updateId, long chatId, int questionMessageId, String data) {
        var callback = new CallbackQuery();
        callback.setId("cb-" + updateId);
        callback.setData(data);
        callback.setFrom(user("tester"));
        callback.setMessage(message(chatId, questionMessageId, "question"));
        var update = new Update();
        update.setUpdateId(updateId);
        update.setCallbackQuery(callback);
        return update;
    }

    /** An edit of a message the tester sent in the chat. */
    public static Update editedMessageUpdate(int updateId, long chatId, int messageId, String text) {
        var update = new Update();
        update.setUpdateId(updateId);
        update.setEditedMessage(message(chatId, messageId, text));
        return update;
    }

    /** An inline query: no chat. */
    public static Update inlineQueryUpdate(int updateId, String query) {
        var update = new Update();
        update.setUpdateId(updateId);
        update.setInlineQuery(InlineQuery.builder().id("iq-" + updateId).from(user("tester")).query(query).offset("").build());
        return update;
    }

    /** A tap on a button of an inline message: the callback carries no message, so no chat. */
    public static Update inlineTapUpdate(int updateId, String inlineMessageId, String data) {
        var callback = new CallbackQuery();
        callback.setId("cb-" + updateId);
        callback.setData(data);
        callback.setFrom(user("tester"));
        callback.setInlineMessageId(inlineMessageId);
        var update = new Update();
        update.setUpdateId(updateId);
        update.setCallbackQuery(callback);
        return update;
    }

    /** The tester's tap on an ephemeral message only {@code receiver} sees; {@code receiver} may be left out. */
    public static Update ephemeralTapUpdate(int updateId, long chatId, int ephemeralMessageId, User receiver,
                                            String data) {
        var callback = new CallbackQuery();
        callback.setId("cb-" + updateId);
        callback.setData(data);
        callback.setFrom(user("tester"));
        callback.setMessage(ephemeralMessage(chatId, ephemeralMessageId, receiver));
        var update = new Update();
        update.setUpdateId(updateId);
        update.setCallbackQuery(callback);
        return update;
    }

    /** The tester's reaction to a message in the chat. */
    public static Update reactionUpdate(int updateId, long chatId, int messageId) {
        var update = new Update();
        update.setUpdateId(updateId);
        update.setMessageReaction(MessageReactionUpdated.builder()
            .chat(chat(chatId))
            .messageId(messageId)
            .user(user("tester"))
            .date(0)
            .oldReaction(List.of())
            .newReaction(List.of())
            .build());
        return update;
    }

    /** The user asked the bot to stop generating a draft in the chat. */
    public static Update stoppedGenerationUpdate(int updateId, long chatId) {
        var update = new Update();
        update.setUpdateId(updateId);
        update.setStoppedMessageGeneration(MessageGenerationStopped.builder().chat(chat(chatId)).draftId(1).build());
        return update;
    }

    /** A location the tester sent: a message with no text. */
    public static Update locationUpdate(int updateId, long chatId, int messageId) {
        var message = message(chatId, messageId, null);
        message.setLocation(Location.builder().latitude(50.45).longitude(30.52).build());
        var update = new Update();
        update.setUpdateId(updateId);
        update.setMessage(message);
        return update;
    }

    /** The bot's own status in the chat changed from {@code oldStatus} to {@code newStatus}, by the tester. */
    public static Update myChatMemberUpdate(int updateId, long chatId, String chatType, String oldStatus, String newStatus) {
        var update = new Update();
        update.setUpdateId(updateId);
        update.setMyChatMember(ChatMemberUpdated.builder()
            .chat(Chat.builder().id(chatId).type(chatType).build())
            .from(user("tester"))
            .date(0)
            .oldChatMember(member(oldStatus))
            .newChatMember(member(newStatus))
            .build());
        return update;
    }

    /** A stranger asks to join the group. */
    public static Update joinRequestUpdate(int updateId, long chatId) {
        var update = new Update();
        update.setUpdateId(updateId);
        var request = new ChatJoinRequest();
        request.setChat(Chat.builder().id(chatId).type("supergroup").build());
        request.setUser(user("stranger"));
        request.setUserChatId(7L);
        request.setDate(0);
        update.setChatJoinRequest(request);
        return update;
    }

    private static ChatMember member(String status) {
        var member = Mockito.mock(ChatMember.class);
        Mockito.when(member.getStatus()).thenReturn(status);
        return member;
    }

    private static Chat chat(long chatId) {
        return Chat.builder().id(chatId).type("private").build();
    }

    public static UpdateWrapper wrap(Update update) {
        return UpdateWrapper.wrap(update);
    }

    public static UpdateWrapper commandWrapper(String wire) {
        return wrap(messageUpdate(1, CHAT_ID, 100, wire));
    }

    /** A command pressed as an inline button: wire data, so it may carry dynamic params. */
    public static UpdateWrapper buttonCommandWrapper(String wire) {
        return wrap(callbackUpdate(1, CHAT_ID, 100, wire));
    }

    public static UpdateWrapper answerWrapper(int updateId, int questionMessageId, String wire) {
        return wrap(callbackUpdate(updateId, CHAT_ID, questionMessageId, wire));
    }

    public static ConversationState contextFor(String commandWire) {
        return ConversationState.forCommand(commandWrapper(commandWire));
    }

    /** Real library bundles resolved in {@code locale}, the way a bot configured with that language sees them. */
    public static BotLabels labels(Locale locale) {
        return labels(new ConfiguredLocaleProvider(locale));
    }

    /** The starter's labels in the locale {@code localeProvider} gives each user. */
    public static BotLabels labels(LocaleProvider localeProvider) {
        var messages = new ResourceBundleMessageSource();
        messages.setBasenames("sessionbot-labels");
        messages.setDefaultEncoding("UTF-8");
        messages.setFallbackToSystemLocale(false);
        return new BotLabels(messages, localeProvider);
    }
}