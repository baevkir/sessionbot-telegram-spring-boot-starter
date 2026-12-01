package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageExecutor;
import io.github.baevkir.sessionbot.error.BotAuthErrorHandler;
import io.github.baevkir.sessionbot.error.BotCommandErrorHandler;
import io.github.baevkir.sessionbot.error.ErrorHandler;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.telegram.telegrambots.meta.api.methods.botapimethods.BotApiMethod;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendDocument;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.send.SendPhoto;
import org.telegram.telegrambots.meta.api.methods.send.SendVideoNote;
import org.telegram.telegrambots.meta.api.objects.InputFile;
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

    @DisplayName("SendPhoto dispatches to the typed TelegramClient.execute(SendPhoto) overload")
    @Test
    void sendPhotoDispatchesToTypedOverload() throws Exception {
        Mockito.when(telegramClient.execute(any(SendPhoto.class)))
            .thenReturn(Fixtures.message(Fixtures.CHAT_ID, 1, "photo"));

        executor.execute(SendPhoto.builder()
            .chatId(String.valueOf(Fixtures.CHAT_ID))
            .photo(new InputFile("file_id_photo"))
            .build());

        verify(telegramClient).execute(any(SendPhoto.class));
    }

    @DisplayName("SendDocument dispatches to the typed TelegramClient.execute(SendDocument) overload")
    @Test
    void sendDocumentDispatchesToTypedOverload() throws Exception {
        Mockito.when(telegramClient.execute(any(SendDocument.class)))
            .thenReturn(Fixtures.message(Fixtures.CHAT_ID, 2, "doc"));

        executor.execute(SendDocument.builder()
            .chatId(String.valueOf(Fixtures.CHAT_ID))
            .document(new InputFile("file_id_doc"))
            .build());

        verify(telegramClient).execute(any(SendDocument.class));
    }

    @DisplayName("SendVideoNote dispatches to its typed overload instead of the unsupported branch")
    @Test
    void sendVideoNoteDispatchesToTypedOverload() throws Exception {
        var sent = Fixtures.message(Fixtures.CHAT_ID, 3, "note");
        Mockito.when(telegramClient.execute(any(SendVideoNote.class))).thenReturn(sent);

        Message result = executor.execute(SendVideoNote.builder()
            .chatId(String.valueOf(Fixtures.CHAT_ID))
            .videoNote(new InputFile("file_id_note"))
            .build());

        assertThat(result).isSameAs(sent);
        verify(telegramClient).execute(any(SendVideoNote.class));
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
}
