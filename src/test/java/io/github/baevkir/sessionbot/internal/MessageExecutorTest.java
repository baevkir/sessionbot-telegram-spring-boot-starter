package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageExecutor;
import io.github.baevkir.sessionbot.error.BotAuthErrorHandler;
import io.github.baevkir.sessionbot.error.BotCommandErrorHandler;
import io.github.baevkir.sessionbot.error.ErrorHandler;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.methods.send.SendAnimation;
import org.telegram.telegrambots.meta.api.objects.message.SendMessageResult;
import org.telegram.telegrambots.meta.api.methods.send.CallbackReplyMethod;
import org.telegram.telegrambots.meta.api.objects.ephemeral.EphemeralMessageParameters;
import org.mockito.Mockito;
import org.telegram.telegrambots.meta.api.methods.botapimethods.BotApiMethod;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendDocument;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.send.SendPhoto;
import org.telegram.telegrambots.meta.api.methods.send.SendVideoNote;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditEphemeralMessageMedia;
import org.telegram.telegrambots.meta.api.objects.InputFile;
import org.telegram.telegrambots.meta.api.objects.media.InputMediaPhoto;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;
import org.telegram.telegrambots.meta.generics.TelegramClient;

import java.io.Serializable;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

class MessageExecutorTest {

    /** Telegram's answer to a callback-only reply: the ephemeral message it showed the tapper. */
    private static final String SHOWN_EPHEMERAL = """
        {"ok":true,"result":{"message_id":0,"ephemeral_message_id":7001,"date":1765000000,
        "chat":{"id":-1001,"type":"supergroup"},"receiver_user":{"id":7,"is_bot":false,"first_name":"Alice"},
        "text":"only you"}}""";
    private static final String REFUSED = """
        {"ok":false,"error_code":400,"description":"Bad Request: query is too old"}""";

    private TelegramClient telegramClient;
    private ErrorHandlerFactory errorHandlerFactory;
    private MessageExecutor executor;

    @BeforeEach
    void setUp() {
        telegramClient = Mockito.mock(TelegramClient.class);
        errorHandlerFactory = new ErrorHandlerFactory(
            List.<ErrorHandler<?>>of(new BotCommandErrorHandler(Fixtures.labels(Locale.ENGLISH)), new BotAuthErrorHandler(Fixtures.labels(Locale.ENGLISH))));
        errorHandlerFactory.init();
        executor = new TelegramClientMessageExecutor(telegramClient, errorHandlerFactory);
    }

    @DisplayName("a BotApiMethod dispatches to the generic TelegramClient.execute overload and returns its result")
    @Test
    void botApiMethodDispatchesToGenericOverload() throws Exception {
        var sent = Fixtures.message(Fixtures.CHAT_ID, 999, "sent");
        Mockito.when(telegramClient.execute(any(BotApiMethod.class))).thenReturn(sent);

        Message result = executor.execute(SendMessage.builder()
            .chatId(String.valueOf(Fixtures.CHAT_ID)).text("hi").build());

        assertThat(result).isSameAs(sent);
        verify(telegramClient).execute(any(BotApiMethod.class));
    }

    @DisplayName("a media send goes through executeWithResult, not the deprecated typed overloads")
    @Test
    void aMediaSendGoesThroughExecuteWithResult() throws Exception {
        var sent = Fixtures.message(Fixtures.CHAT_ID, 1, "media");
        Mockito.when(telegramClient.executeWithResult(any(CallbackReplyMethod.class))).thenReturn(SendMessageResult.message(sent));
        var chatId = String.valueOf(Fixtures.CHAT_ID);
        List<PartialBotApiMethod<Message>> sends = List.of(
            SendPhoto.builder().chatId(chatId).photo(new InputFile("file_id_photo")).build(),
            SendDocument.builder().chatId(chatId).document(new InputFile("file_id_doc")).build(),
            SendVideoNote.builder().chatId(chatId).videoNote(new InputFile("file_id_note")).build(),
            SendAnimation.builder().chatId(chatId).animation(new InputFile("file_id_animation")).build());

        for (var send : sends) {
            assertThat(executor.executeOrThrow(send)).isSameAs(sent);
        }

        verify(telegramClient, Mockito.times(4)).executeWithResult(any(CallbackReplyMethod.class));
    }

    @DisplayName("an ephemeral media edit, a multipart call, goes to its own overload")
    @Test
    void anEphemeralMediaEditGoesToItsOverload() throws Exception {
        var edit = EditEphemeralMessageMedia.builder().chatId("42").receiverUserId(8L).ephemeralMessageId(9)
            .media(new InputMediaPhoto("file")).build();
        Mockito.when(telegramClient.execute(edit)).thenReturn(true);

        assertThat(executor.executeOrThrow(edit)).isTrue();
    }

    @DisplayName("a callback-only reply is refused before it is sent, as the deprecated overloads refused it")
    @Test
    void aCallbackOnlyReplyIsRefusedBeforeItIsSent() throws Exception {
        var photo = SendPhoto.builder()
            .chatId(String.valueOf(Fixtures.CHAT_ID))
            .photo(new InputFile("file_id_photo"))
            .ephemeralMessageParameters(EphemeralMessageParameters.builder().callbackQueryId("cb-1").build())
            .build();

        assertThatThrownBy(() -> executor.executeOrThrow(photo))
            .isInstanceOf(TelegramApiException.class)
            .hasMessageContaining("callback-only")
            .hasMessageContaining("sendOrThrow");
        verify(telegramClient, Mockito.never()).executeWithResult(any(CallbackReplyMethod.class));
    }

    @DisplayName("a client that answers a media send with nothing fails the send, it does not throw from execute")
    @Test
    void aNullResultFailsTheSend() throws Exception {
        Mockito.when(telegramClient.executeWithResult(any(CallbackReplyMethod.class))).thenReturn(null);
        var photo = SendPhoto.builder().chatId(String.valueOf(Fixtures.CHAT_ID)).photo(new InputFile("file_id_photo")).build();

        assertThatThrownBy(() -> executor.executeOrThrow(photo)).isInstanceOf(TelegramApiException.class);
        assertThat(executor.execute(photo)).isNull();
    }

    @DisplayName("a custom client without executeWithResult fails a media send saying so, not as an unsupported type")
    @Test
    void aClientWithoutExecuteWithResultSaysSo() throws Exception {
        Mockito.when(telegramClient.executeWithResult(any(CallbackReplyMethod.class)))
            .thenThrow(new UnsupportedOperationException("This client does not support unified send results"));
        var photo = SendPhoto.builder().chatId(String.valueOf(Fixtures.CHAT_ID)).photo(new InputFile("file_id_photo")).build();

        assertThatThrownBy(() -> executor.executeOrThrow(photo))
            .isInstanceOf(TelegramApiException.class)
            .hasMessageContaining("executeWithResult");
    }

    @DisplayName("the default executeOrThrow fails when execute returns null")
    @Test
    void defaultExecuteOrThrowFailsOnANullResult() {
        MessageExecutor silent = new MessageExecutor() {
            @Override
            public <T extends Serializable> T execute(PartialBotApiMethod<T> message) {
                return null;
            }
        };

        assertThatThrownBy(() -> silent.executeOrThrow(sendMessage()))
            .isInstanceOf(TelegramApiException.class)
            .hasMessageContaining("sendmessage");
    }

    @DisplayName("the default executeOrThrow returns what execute returns")
    @Test
    void defaultExecuteOrThrowReturnsTheResult() throws Exception {
        var sent = Fixtures.message(Fixtures.CHAT_ID, 5, "sent");
        MessageExecutor answering = new MessageExecutor() {
            @Override
            @SuppressWarnings("unchecked")
            public <T extends Serializable> T execute(PartialBotApiMethod<T> message) {
                return (T) sent;
            }
        };

        assertThat(answering.executeOrThrow(sendMessage())).isSameAs(sent);
    }

    @DisplayName("executeOrThrow lets the client's failure through")
    @Test
    void executeOrThrowRethrowsTheClientsFailure() throws Exception {
        var refusal = new TelegramApiRequestException("Bad Request: chat not found");
        Mockito.when(telegramClient.execute(any(BotApiMethod.class))).thenThrow(refusal);

        assertThatThrownBy(() -> executor.executeOrThrow(sendMessage())).isSameAs(refusal);
    }

    @DisplayName("execute still returns null on a failure")
    @Test
    void executeStillReturnsNullOnAFailure() throws Exception {
        Mockito.when(telegramClient.execute(any(BotApiMethod.class)))
            .thenThrow(new TelegramApiRequestException("Bad Request: chat not found"));

        Message result = executor.execute(sendMessage());

        assertThat(result).isNull();
    }

    @DisplayName("executeOrThrow rejects a method type the client cannot execute")
    @Test
    void executeOrThrowRejectsAnUnsupportedMethodType() {
        var custom = new PartialBotApiMethod<Boolean>() {
            @Override
            public Boolean deserializeResponse(String answer) {
                return Boolean.TRUE;
            }

            @Override
            public String getMethod() {
                return "custom";
            }

            @Override
            public void validate() {
            }
        };

        assertThatThrownBy(() -> executor.executeOrThrow(custom)).isInstanceOf(UnsupportedOperationException.class);
    }

    private static SendMessage sendMessage() {
        return SendMessage.builder().chatId(String.valueOf(Fixtures.CHAT_ID)).text("hi").build();
    }

    @DisplayName("a callback-only SendMessage goes through executeWithResult, never the generic execute")
    @Test
    void aCallbackOnlySendMessageGoesThroughExecuteWithResult() throws Exception {
        var reply = callbackOnlyText();
        Mockito.when(telegramClient.executeWithResult(reply)).thenReturn(SendMessageResult.callbackSuccess());

        assertThat(executor.sendOrThrow(reply).callbackOnly()).isTrue();
        verify(telegramClient, Mockito.never()).execute(any(BotApiMethod.class));
    }

    @DisplayName("a callback-only photo goes through executeWithResult")
    @Test
    void aCallbackOnlyPhotoGoesThroughExecuteWithResult() throws Exception {
        var photo = SendPhoto.builder()
            .chatId(String.valueOf(Fixtures.CHAT_ID))
            .photo(new InputFile("file_id_photo"))
            .ephemeralMessageParameters(EphemeralMessageParameters.builder().callbackQueryId("cb-1").build())
            .build();
        Mockito.when(telegramClient.executeWithResult(photo)).thenReturn(SendMessageResult.callbackSuccess());

        assertThat(executor.sendOrThrow(photo).callbackOnly()).isTrue();
    }

    @DisplayName("sendOrThrow of an ordinary send gives its message")
    @Test
    void anOrdinarySendGivesItsMessage() throws Exception {
        var send = SendMessage.builder().chatId(String.valueOf(Fixtures.CHAT_ID)).text("hi").build();
        var sent = Fixtures.message(Fixtures.CHAT_ID, 5, "hi");
        Mockito.when(telegramClient.execute(send)).thenReturn(sent);

        assertThat(executor.sendOrThrow(send).message()).contains(sent);
        verify(telegramClient, Mockito.never()).executeWithResult(any(CallbackReplyMethod.class));
    }

    @DisplayName("a callback-only send that Telegram answers with nothing fails")
    @Test
    void aCallbackOnlySendWithoutAResultFails() throws Exception {
        var reply = callbackOnlyText();
        Mockito.when(telegramClient.executeWithResult(reply)).thenReturn(null);

        assertThatThrownBy(() -> executor.sendOrThrow(reply)).isInstanceOf(TelegramApiException.class);
    }

    @DisplayName("a callback-only send Telegram answers with the message it showed is sent, though telegrambots cannot read it")
    @Test
    void aCallbackOnlySendAnsweredWithItsMessageIsSent() throws Exception {
        var reply = callbackOnlyText();
        Mockito.when(telegramClient.executeWithResult(reply)).thenThrow(readingFails(reply, SHOWN_EPHEMERAL));

        assertThat(executor.sendOrThrow(reply).callbackOnly()).isTrue();
    }

    @DisplayName("a callback-only send Telegram refuses fails")
    @Test
    void aRefusedCallbackOnlySendFails() throws Exception {
        var reply = callbackOnlyText();
        Mockito.when(telegramClient.executeWithResult(reply)).thenThrow(readingFails(reply, REFUSED));

        assertThatThrownBy(() -> executor.sendOrThrow(reply)).isInstanceOf(TelegramApiRequestException.class);
    }

    @DisplayName("executeOrThrow refuses a callback-only SendMessage before sending it, pointing at sendOrThrow")
    @Test
    void executeOrThrowRefusesACallbackOnlySendMessageBeforeSendingIt() {
        assertThatThrownBy(() -> executor.executeOrThrow(callbackOnlyText()))
            .isInstanceOf(TelegramApiException.class)
            .hasMessageContaining("sendOrThrow");
        Mockito.verifyNoInteractions(telegramClient);
    }

    @DisplayName("the default sendOrThrow wraps the message executeOrThrow gives")
    @Test
    void theDefaultSendOrThrowWrapsExecuteOrThrow() throws Exception {
        var sent = Fixtures.message(Fixtures.CHAT_ID, 5, "hi");
        MessageExecutor plain = new MessageExecutor() {
            @Override
            @SuppressWarnings("unchecked")
            public <T extends Serializable> T execute(PartialBotApiMethod<T> message) {
                return (T) sent;
            }
        };

        var send = SendMessage.builder().chatId(String.valueOf(Fixtures.CHAT_ID)).text("hi").build();
        assertThat(plain.sendOrThrow(send).message()).contains(sent);
    }

    /** What telegrambots throws when it reads Telegram's {@code answer} to {@code send}. */
    private static TelegramApiRequestException readingFails(SendMessage send, String answer) {
        try {
            SendMessageResult.deserializeResponse(answer, send);
        } catch (TelegramApiRequestException ex) {
            return ex;
        }
        throw new AssertionError("telegrambots reads this answer now, so the workaround for #99 can go");
    }

    private static SendMessage callbackOnlyText() {
        return SendMessage.builder()
            .chatId(String.valueOf(Fixtures.CHAT_ID))
            .text("only you")
            .ephemeralMessageParameters(EphemeralMessageParameters.builder().callbackQueryId("cb-1").build())
            .build();
    }
}
