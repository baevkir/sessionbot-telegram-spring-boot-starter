package io.github.baevkir.sessionbot.internal;

import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.CopyMessage;
import org.telegram.telegrambots.meta.api.methods.checklist.EditMessageChecklist;
import org.telegram.telegrambots.meta.api.methods.polls.SendPoll;
import org.telegram.telegrambots.meta.api.methods.send.SendDice;
import org.telegram.telegrambots.meta.api.methods.send.SendMediaGroup;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.send.SendPhoto;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.InputFile;
import org.telegram.telegrambots.meta.api.objects.ReplyParameters;
import org.telegram.telegrambots.meta.api.objects.ephemeral.EphemeralMessageParameters;

import static io.github.baevkir.sessionbot.fixtures.Fixtures.GROUP_ID;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.alice;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.groupEphemeralCommandUpdate;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.groupEphemeralTapUpdate;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.groupMessageUpdate;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.groupTapUpdate;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.wrap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class EphemeralSendsTest {

    @Test
    void aSendForATapRepliesToTheTap() {
        var context = ephemeralCommand().addUpdate(wrap(groupEphemeralTapUpdate(2, 900, alice(), "book")));
        var send = send();

        assertThat(EphemeralSends.asReply(send, context)).isTrue();

        assertThat(send.getEphemeralMessageParameters().getReceiverUserId()).isEqualTo(7L);
        assertThat(send.getEphemeralMessageParameters().getCallbackQueryId()).isEqualTo("cb-2");
        assertThat(send.getReplyParameters()).isNull();
    }

    @Test
    void aSendForAnEphemeralMessageRepliesToIt() {
        var send = send();

        assertThat(EphemeralSends.asReply(send, ephemeralCommand())).isTrue();

        assertThat(send.getEphemeralMessageParameters().getReceiverUserId()).isEqualTo(7L);
        assertThat(send.getEphemeralMessageParameters().getCallbackQueryId()).isNull();
        assertThat(send.getReplyParameters().getEphemeralMessageId()).isEqualTo(7001);
    }

    @Test
    void aSendForAPublicMessageIsStandalone() {
        var context = ConversationState.forCommand(wrap(groupMessageUpdate(1, 100, alice(), "/order?buy")));
        var send = send();

        assertThat(EphemeralSends.asReply(send, context)).isFalse();

        assertThat(send.getEphemeralMessageParameters().getReceiverUserId()).isEqualTo(7L);
        assertThat(send.getEphemeralMessageParameters().getCallbackQueryId()).isNull();
        assertThat(send.getReplyParameters()).isNull();
    }

    @Test
    void standaloneDropsTheEphemeralReply() {
        var context = ephemeralCommand();
        var send = send();
        EphemeralSends.asReply(send, context);

        EphemeralSends.asStandalone(send, context);

        assertThat(send.getEphemeralMessageParameters().getReceiverUserId()).isEqualTo(7L);
        assertThat(send.getEphemeralMessageParameters().getCallbackQueryId()).isNull();
        assertThat(send.getReplyParameters()).isNull();
    }

    @Test
    void standaloneDropsTheTap() {
        var context = ephemeralCommand().addUpdate(wrap(groupEphemeralTapUpdate(2, 900, alice(), "book")));
        var send = send();
        EphemeralSends.asReply(send, context);

        EphemeralSends.asStandalone(send, context);

        assertThat(send.getEphemeralMessageParameters().getReceiverUserId()).isEqualTo(7L);
        assertThat(send.getEphemeralMessageParameters().getCallbackQueryId()).isNull();
    }

    @Test
    void aPhotoCanBeEphemeral() {
        var photo = SendPhoto.builder().chatId(GROUP_ID).photo(new InputFile("file-id")).build();

        assertThat(EphemeralSends.deliverable(photo)).isTrue();
        assertThat(EphemeralSends.asReply(photo, ephemeralCommand())).isTrue();

        assertThat(photo.getEphemeralMessageParameters().getReceiverUserId()).isEqualTo(7L);
        assertThat(photo.getReplyParameters().getEphemeralMessageId()).isEqualTo(7001);
    }

    @Test
    void aSendWithItsOwnParametersIsNotDeliverable() {
        var own = send();
        own.setEphemeralMessageParameters(EphemeralMessageParameters.builder().receiverUserId(8L).build());

        assertThat(EphemeralSends.deliverable(send())).isTrue();
        assertThat(EphemeralSends.deliverable(own)).isFalse();
        assertThat(EphemeralSends.deliverable(EditMessageText.builder().chatId(GROUP_ID).messageId(5).text("x")
            .build())).isFalse();
    }

    @Test
    void aSendWithItsOwnReplyIsStandalone() {
        var send = send();
        send.setReplyParameters(ReplyParameters.builder().messageId(42).build());

        assertThat(EphemeralSends.asReply(send, ephemeralCommand())).isFalse();

        assertThat(send.getEphemeralMessageParameters().getReceiverUserId()).isEqualTo(7L);
        assertThat(send.getReplyParameters().getMessageId()).isEqualTo(42);
        assertThat(send.getReplyParameters().getEphemeralMessageId()).isNull();
    }

    @Test
    void whatCannotBeEphemeralPostsPublicly() {
        assertThat(EphemeralSends.postsPublicly(mock(SendMediaGroup.class))).isTrue();
        assertThat(EphemeralSends.postsPublicly(mock(SendPoll.class))).isTrue();
        assertThat(EphemeralSends.postsPublicly(SendDice.builder().chatId(GROUP_ID).build())).isTrue();
        assertThat(EphemeralSends.postsPublicly(CopyMessage.builder().chatId(GROUP_ID).fromChatId(GROUP_ID)
            .messageId(5).build())).isTrue();

        assertThat(EphemeralSends.postsPublicly(send())).isFalse();
        assertThat(EphemeralSends.postsPublicly(EditMessageText.builder().chatId(GROUP_ID).messageId(5).text("x")
            .build())).isFalse();
        assertThat(EphemeralSends.postsPublicly(mock(EditMessageChecklist.class))).isFalse();
        assertThat(EphemeralSends.postsPublicly(DeleteMessage.builder().chatId(GROUP_ID).messageId(5).build()))
            .isFalse();
        assertThat(EphemeralSends.postsPublicly(AnswerCallbackQuery.builder().callbackQueryId("cb").build()))
            .isFalse();
    }

    @Test
    void aReplacementShowsInPlaceOfTheTappedCard() {
        var send = send();

        EphemeralSends.asReplacement(send, wrap(groupTapUpdate(2, 500, alice(), "/go")));

        assertThat(send.getEphemeralMessageParameters().getReceiverUserId()).isEqualTo(7L);
        assertThat(send.getEphemeralMessageParameters().getCallbackQueryId()).isEqualTo("cb-2");
        assertThat(send.getEphemeralMessageParameters().getReplaceCallbackQueryMessage()).isTrue();
    }

    private static ConversationState ephemeralCommand() {
        return ConversationState.forCommand(wrap(groupEphemeralCommandUpdate(1, 7001, alice(), "/order?buy")));
    }

    private static SendMessage send() {
        return SendMessage.builder().chatId(GROUP_ID).text("hello").build();
    }
}
