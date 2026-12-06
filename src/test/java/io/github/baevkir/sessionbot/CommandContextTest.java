package io.github.baevkir.sessionbot;

import io.github.baevkir.sessionbot.fixtures.Fixtures;
import io.github.baevkir.sessionbot.internal.ConversationState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.objects.CallbackQuery;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.chat.Chat;
import org.telegram.telegrambots.meta.api.objects.message.InaccessibleMessage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandContextTest {

    private static final String CHAT = String.valueOf(Fixtures.CHAT_ID);

    @Test
    @DisplayName("of(Update) opens a command context for a command")
    void ofCommandUpdate() {
        var context = CommandContext.of(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "/order?buy"));

        assertThat(context.getCommand()).isEqualTo("order");
        assertThat(context.getAnswers()).containsExactly("buy");
        assertThat(context.getChatId()).isEqualTo(String.valueOf(Fixtures.CHAT_ID));
        assertThat(context.getUser().getUserName()).isEqualTo("tester");
        assertThat(context.getCurrentUpdate()).isEmpty();
    }

    @Test
    @DisplayName("of(Update) opens a bare context for anything else")
    void ofBareUpdate() {
        var context = CommandContext.of(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "hello"));

        assertThat(context.getCommand()).isNull();
        assertThat(context.getAnswers()).containsExactly("hello");
        assertThat(context.getCurrentUpdate()).isPresent();
    }

    @Test
    @DisplayName("a bare context exposes its update as the command update, so getCommandUpdate().getFrom() works")
    void bareContextExposesItsUpdateAsCommandUpdate() {
        var context = CommandContext.of(Fixtures.documentUpdate(1, Fixtures.CHAT_ID, 100, "data.csv"));

        assertThat(context.getCommandUpdate()).isNotNull();
        assertThat(context.getCommandUpdate().getFrom().getUserName()).isEqualTo("tester");
        assertThat(context.getUser().getUserName()).isEqualTo("tester");
    }

    @Test
    @DisplayName("getCallbackMessage prefers the latest update's tapped message")
    void callbackMessageFromCurrentUpdate() {
        var context = ConversationState.forCommand(Fixtures.buttonCommandWrapper("/order"))
            .addUpdate(Fixtures.answerWrapper(2, 555, "book"));

        assertThat(context.getCallbackMessage()).get()
            .extracting(message -> message.getMessageId()).isEqualTo(555);
    }

    @Test
    @DisplayName("getCallbackMessage falls back to the command's tapped message")
    void callbackMessageFallsBackToCommand() {
        var context = ConversationState.forCommand(Fixtures.buttonCommandWrapper("/order"))
            .addUpdate(Fixtures.wrap(Fixtures.messageUpdate(2, Fixtures.CHAT_ID, 101, "typed")));

        assertThat(context.getCallbackMessage()).get()
            .extracting(message -> message.getMessageId()).isEqualTo(100);
    }

    @Test
    @DisplayName("getCallbackMessage is empty for a typed command")
    void noCallbackMessageForTypedCommand() {
        assertThat(CommandContext.of(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "/order")).getCallbackMessage())
            .isEmpty();
    }

    @Test
    @DisplayName("getOpeningCallbackMessage is the opening card after a tap on a prompt")
    void openingCallbackMessageIsTheCardAfterAPromptTap() {
        var context = ConversationState.forCommand(Fixtures.buttonCommandWrapper("/order"))
            .addUpdate(Fixtures.answerWrapper(2, 555, "book"));

        assertThat(context.getOpeningCallbackMessage()).get()
            .extracting(message -> message.getMessageId()).isEqualTo(100);
        assertThat(context.getCallbackMessage()).get()
            .extracting(message -> message.getMessageId()).isEqualTo(555);
    }

    @Test
    @DisplayName("getOpeningCallbackMessage is the opening card after a typed answer")
    void openingCallbackMessageIsTheCardAfterATypedAnswer() {
        var context = ConversationState.forCommand(Fixtures.buttonCommandWrapper("/order"))
            .addUpdate(Fixtures.wrap(Fixtures.messageUpdate(2, Fixtures.CHAT_ID, 101, "typed")));

        assertThat(context.getOpeningCallbackMessage()).get()
            .extracting(message -> message.getMessageId()).isEqualTo(100);
    }

    @Test
    @DisplayName("getOpeningCallbackMessage is empty for a typed command")
    void noOpeningCallbackMessageForTypedCommand() {
        var context = CommandContext.of(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "/order"));

        assertThat(context.getOpeningCallbackMessage()).isEmpty();
    }

    @Test
    @DisplayName("getOpeningCallbackMessage is the tapped message of a bare tap")
    void openingCallbackMessageOfABareTap() {
        var context = CommandContext.of(Fixtures.callbackUpdate(1, Fixtures.CHAT_ID, 300, "stray"));

        assertThat(context.getOpeningCallbackMessage()).get()
            .extracting(message -> message.getMessageId()).isEqualTo(300);
    }

    @Test
    @DisplayName("getOpeningCallbackMessage is empty before any update")
    void noOpeningCallbackMessageBeforeAnyUpdate() {
        assertThat(ConversationState.empty().getOpeningCallbackMessage()).isEmpty();
    }

    @Test
    @DisplayName("the ids: the opening card's and the latest tapped message's, after a tap on a prompt")
    void messageIdsAfterAPromptTap() {
        var context = ConversationState.forCommand(Fixtures.buttonCommandWrapper("/order"))
            .addUpdate(Fixtures.answerWrapper(2, 555, "book"));

        assertThat(context.getOpeningCallbackMessageId()).contains(100);
        assertThat(context.getCallbackMessageId()).contains(555);
    }

    @Test
    @DisplayName("the ids of a tap that opened the context are the same message")
    void messageIdsOfAnOpeningTap() {
        var context = ConversationState.forCommand(Fixtures.buttonCommandWrapper("/order"));

        assertThat(context.getOpeningCallbackMessageId()).contains(100);
        assertThat(context.getCallbackMessageId()).contains(100);
    }

    @Test
    @DisplayName("no ids for a typed command")
    void noMessageIdsForATypedCommand() {
        var context = CommandContext.of(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "/order"));

        assertThat(context.getOpeningCallbackMessageId()).isEmpty();
        assertThat(context.getCallbackMessageId()).isEmpty();
    }

    @Test
    @DisplayName("an inaccessible tapped message still has its id")
    void anInaccessibleMessageHasItsId() {
        var callback = new CallbackQuery();
        callback.setId("cb-1");
        callback.setData("stray");
        callback.setFrom(Fixtures.user("tester"));
        callback.setMessage(InaccessibleMessage.builder()
            .chat(Chat.builder().id(Fixtures.CHAT_ID).type("private").build())
            .messageId(300)
            .date(0)
            .build());
        var update = new Update();
        update.setUpdateId(1);
        update.setCallbackQuery(callback);

        assertThat(CommandContext.of(update).getOpeningCallbackMessageId()).contains(300);
    }

    @Test
    @DisplayName("getAnswers is unmodifiable")
    void answersAreUnmodifiable() {
        var context = CommandContext.of(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "/order?buy"));

        assertThatThrownBy(() -> context.getAnswers().add("x")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("a tap on a chat message gives its chat ref")
    void aTapOnAChatMessageGivesItsChatRef() {
        var context = CommandContext.of(Fixtures.callbackUpdate(1, Fixtures.CHAT_ID, 5, "/go"));

        assertThat(context.getOpeningCallbackMessageRef()).contains(MessageRef.chat(CHAT, 5));
        assertThat(context.getCallbackMessageRef()).contains(MessageRef.chat(CHAT, 5));
    }

    @Test
    @DisplayName("a tap on an inline-mode message gives its inline ref")
    void aTapOnAnInlineMessageGivesItsInlineRef() {
        var context = CommandContext.of(Fixtures.inlineTapUpdate(1, "inl-1", "/go"));

        assertThat(context.getOpeningCallbackMessageRef()).contains(MessageRef.inline("inl-1"));
    }

    @Test
    @DisplayName("a tap on an ephemeral message gives its ephemeral ref")
    void aTapOnAnEphemeralMessageGivesItsEphemeralRef() {
        var update = Fixtures.ephemeralTapUpdate(1, Fixtures.CHAT_ID, 9, Fixtures.user(8L, "member"), "/go");

        assertThat(CommandContext.of(update).getOpeningCallbackMessageRef())
            .contains(MessageRef.ephemeral(CHAT, 8L, 9));
    }

    @Test
    @DisplayName("a tapped ephemeral message without its receiver is the tapper's")
    void anEphemeralReplyWithoutReceiverTakesTheTapper() {
        var update = Fixtures.ephemeralTapUpdate(1, Fixtures.CHAT_ID, 9, null, "/go");

        assertThat(CommandContext.of(update).getOpeningCallbackMessageRef())
            .contains(MessageRef.ephemeral(CHAT, 7L, 9));
    }

    @Test
    @DisplayName("without a tap there is no ref")
    void withoutATapThereIsNoRef() {
        var context = CommandContext.of(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "/order"));

        assertThat(context.getCallbackMessageRef()).isEmpty();
        assertThat(context.getOpeningCallbackMessageRef()).isEmpty();
    }

    @Test
    @DisplayName("the latest tap's ref wins over the opening one's")
    void theLatestTapWinsOverTheOpeningOne() {
        var opening = Fixtures.wrap(Fixtures.callbackUpdate(1, Fixtures.CHAT_ID, 5, "/order"));
        var context = ConversationState.forCommand(opening).addUpdate(Fixtures.answerWrapper(2, 6, "buy"));

        assertThat(context.getCallbackMessageRef()).contains(MessageRef.chat(CHAT, 6));
        assertThat(context.getOpeningCallbackMessageRef()).contains(MessageRef.chat(CHAT, 5));
    }
}
