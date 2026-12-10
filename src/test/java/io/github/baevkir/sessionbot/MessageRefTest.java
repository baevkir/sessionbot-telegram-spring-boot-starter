package io.github.baevkir.sessionbot;

import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.methods.ParseMode;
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
import org.telegram.telegrambots.meta.api.objects.chat.Chat;
import org.telegram.telegrambots.meta.api.objects.media.InputMediaPhoto;
import org.telegram.telegrambots.meta.api.objects.message.InaccessibleMessage;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.util.List;

import static io.github.baevkir.sessionbot.fixtures.Fixtures.CHAT_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MessageRefTest {

    private static final String CHAT = String.valueOf(CHAT_ID);
    private final InlineKeyboardMarkup keyboard = InlineKeyboardMarkup.builder()
        .keyboardRow(new InlineKeyboardRow(InlineKeyboardButton.builder().text("Go").callbackData("/go").build()))
        .build();

    @DisplayName("a plain message is a chat ref")
    @Test
    void aPlainMessageIsAChatRef() {
        assertThat(MessageRef.of(Fixtures.message(CHAT_ID, 5, "x"))).isEqualTo(new MessageRef.Chat(CHAT, 5, null));
    }

    @DisplayName("a business message keeps its connection")
    @Test
    void aBusinessMessageKeepsItsConnection() {
        assertThat(MessageRef.of(Fixtures.businessMessage(CHAT_ID, 5, "bc-1")))
            .isEqualTo(new MessageRef.Chat(CHAT, 5, "bc-1"));
    }

    @DisplayName("an ephemeral message is an ephemeral ref to its receiver")
    @Test
    void anEphemeralMessageIsAnEphemeralRef() {
        assertThat(MessageRef.of(Fixtures.ephemeralMessage(CHAT_ID, 9, Fixtures.user(8L, "member"))))
            .isEqualTo(new MessageRef.Ephemeral(CHAT, 8L, 9));
    }

    @DisplayName("an ephemeral message without its receiver is refused rather than taken for a chat message")
    @Test
    void anEphemeralMessageWithoutItsReceiverIsRefused() {
        var message = Fixtures.ephemeralMessage(CHAT_ID, 9, null);

        assertThatThrownBy(() -> MessageRef.of(message)).isInstanceOf(IllegalArgumentException.class);
    }

    @DisplayName("a receiver without an ephemeral id is refused rather than taken for a chat message")
    @Test
    void aReceiverWithoutAnEphemeralIdIsRefused() {
        var message = Fixtures.message(CHAT_ID, 5, "x");
        message.setReceiverUser(Fixtures.user(8L, "member"));

        assertThatThrownBy(() -> MessageRef.of(message)).isInstanceOf(IllegalArgumentException.class);
    }

    @DisplayName("an inaccessible message is a chat ref")
    @Test
    void anInaccessibleMessageIsAChatRef() {
        var message = InaccessibleMessage.builder()
            .chat(Chat.builder().id(CHAT_ID).type("private").build())
            .messageId(5)
            .date(0)
            .build();

        assertThat(MessageRef.of(message)).isEqualTo(new MessageRef.Chat(CHAT, 5, null));
    }

    @DisplayName("a chat ref edits and deletes with the chat methods")
    @Test
    void aChatRefUsesTheChatMethods() {
        var ref = MessageRef.chat(CHAT, 5);

        assertThat(ref.editText("t", ParseMode.HTML, keyboard)).usingRecursiveComparison().isEqualTo(
            EditMessageText.builder().chatId(CHAT).messageId(5).text("t").parseMode(ParseMode.HTML)
                .replyMarkup(keyboard).build());
        assertThat(ref.editKeyboard(null)).usingRecursiveComparison().isEqualTo(
            EditMessageReplyMarkup.builder().chatId(CHAT).messageId(5).build());
        assertThat(ref.delete()).get().usingRecursiveComparison().isEqualTo(
            DeleteMessage.builder().chatId(CHAT).messageId(5).build());
    }

    @DisplayName("a business ref edits through its connection and deletes as the business account")
    @Test
    void aBusinessRefEditsThroughItsConnectionAndDeletesAsTheBusiness() {
        var ref = new MessageRef.Chat(CHAT, 5, "bc-1");

        assertThat(ref.editText("t", ParseMode.HTML, keyboard)).usingRecursiveComparison().isEqualTo(
            EditMessageText.builder().chatId(CHAT).messageId(5).text("t").parseMode(ParseMode.HTML)
                .replyMarkup(keyboard).businessConnectionId("bc-1").build());
        assertThat(ref.editKeyboard(keyboard)).usingRecursiveComparison().isEqualTo(
            EditMessageReplyMarkup.builder().chatId(CHAT).messageId(5).replyMarkup(keyboard)
                .businessConnectionId("bc-1").build());
        assertThat(ref.delete()).get().usingRecursiveComparison().isEqualTo(
            DeleteBusinessMessages.builder().businessConnectionId("bc-1").messageIds(List.of(5)).build());
    }

    @DisplayName("an ephemeral ref edits and deletes with the ephemeral methods")
    @Test
    void anEphemeralRefUsesTheEphemeralMethods() {
        var ref = MessageRef.ephemeral(CHAT, 8L, 9);

        assertThat(ref.editText("t", ParseMode.HTML, keyboard)).usingRecursiveComparison().isEqualTo(
            EditEphemeralMessageText.builder().chatId(CHAT).receiverUserId(8L).ephemeralMessageId(9).text("t")
                .parseMode(ParseMode.HTML).replyMarkup(keyboard).build());
        assertThat(ref.editKeyboard(keyboard)).usingRecursiveComparison().isEqualTo(
            EditEphemeralMessageReplyMarkup.builder().chatId(CHAT).receiverUserId(8L).ephemeralMessageId(9)
                .replyMarkup(keyboard).build());
        assertThat(ref.delete()).get().usingRecursiveComparison().isEqualTo(
            DeleteEphemeralMessage.builder().chatId(CHAT).receiverUserId(8L).ephemeralMessageId(9).build());
    }

    @DisplayName("an inline ref edits by its id and cannot be deleted")
    @Test
    void anInlineRefEditsByItsIdAndCannotBeDeleted() {
        var ref = MessageRef.inline("inl-1");

        assertThat(ref.editText("t", ParseMode.HTML, keyboard)).usingRecursiveComparison().isEqualTo(
            EditMessageText.builder().inlineMessageId("inl-1").text("t").parseMode(ParseMode.HTML)
                .replyMarkup(keyboard).build());
        assertThat(ref.editKeyboard(null)).usingRecursiveComparison().isEqualTo(
            EditMessageReplyMarkup.builder().inlineMessageId("inl-1").build());
        assertThat(ref.delete()).isEmpty();
    }

    @DisplayName("each ref edits media and captions with its own methods, a business one through its connection")
    @Test
    void eachRefEditsMediaAndCaptions() {
        var photo = new InputMediaPhoto("file");

        assertThat(new MessageRef.Chat(CHAT, 5, "bc-1").editMedia(photo, keyboard)).usingRecursiveComparison()
            .isEqualTo(EditMessageMedia.builder().chatId(CHAT).messageId(5).businessConnectionId("bc-1").media(photo)
                .replyMarkup(keyboard).build());
        assertThat(MessageRef.ephemeral(CHAT, 8L, 9).editMedia(photo, keyboard)).usingRecursiveComparison()
            .isEqualTo(EditEphemeralMessageMedia.builder().chatId(CHAT).receiverUserId(8L).ephemeralMessageId(9)
                .media(photo).replyMarkup(keyboard).build());
        assertThat(MessageRef.inline("inl-1").editMedia(photo, null)).usingRecursiveComparison()
            .isEqualTo(EditMessageMedia.builder().inlineMessageId("inl-1").media(photo).build());
        assertThat(new MessageRef.Chat(CHAT, 5, "bc-1").editCaption("c", ParseMode.HTML, keyboard))
            .usingRecursiveComparison().isEqualTo(EditMessageCaption.builder().chatId(CHAT).messageId(5)
                .businessConnectionId("bc-1").caption("c").parseMode(ParseMode.HTML).replyMarkup(keyboard).build());
        assertThat(MessageRef.ephemeral(CHAT, 8L, 9).editCaption("c", ParseMode.HTML, null))
            .usingRecursiveComparison().isEqualTo(EditEphemeralMessageCaption.builder().chatId(CHAT)
                .receiverUserId(8L).ephemeralMessageId(9).caption("c").parseMode(ParseMode.HTML).build());
        assertThat(MessageRef.inline("inl-1").editCaption(null, null, keyboard)).usingRecursiveComparison()
            .isEqualTo(EditMessageCaption.builder().inlineMessageId("inl-1").replyMarkup(keyboard).build());
    }

    @DisplayName("a chat or inline ref moves a live location; an ephemeral one cannot")
    @Test
    void eachRefButAnEphemeralOneEditsALiveLocation() {
        assertThat(new MessageRef.Chat(CHAT, 5, "bc-1").editLiveLocation(1.5, 2.5, keyboard)).get()
            .usingRecursiveComparison().isEqualTo(EditMessageLiveLocation.builder().chatId(CHAT).messageId(5)
                .businessConnectionId("bc-1").latitude(1.5).longitude(2.5).replyMarkup(keyboard).build());
        assertThat(MessageRef.inline("inl-1").editLiveLocation(1.5, 2.5, null)).get().usingRecursiveComparison()
            .isEqualTo(EditMessageLiveLocation.builder().inlineMessageId("inl-1").latitude(1.5).longitude(2.5).build());
        assertThat(MessageRef.ephemeral(CHAT, 8L, 9).editLiveLocation(1.5, 2.5, keyboard)).isEmpty();
    }

    @DisplayName("a ref needs what identifies its message")
    @Test
    void aRefNeedsItsIdentity() {
        assertThatThrownBy(() -> new MessageRef.Chat(null, 5, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new MessageRef.Ephemeral(null, 8L, 9)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new MessageRef.Inline(null)).isInstanceOf(NullPointerException.class);
    }
}
