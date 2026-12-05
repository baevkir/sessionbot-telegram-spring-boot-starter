package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageExecutor;
import lombok.extern.slf4j.Slf4j;
import org.telegram.telegrambots.meta.api.methods.SetMyProfilePhoto;
import org.telegram.telegrambots.meta.api.methods.botapimethods.BotApiMethod;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.business.SetBusinessAccountProfilePhoto;
import org.telegram.telegrambots.meta.api.methods.groupadministration.SetChatPhoto;
import org.telegram.telegrambots.meta.api.methods.send.CallbackReplyMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMediaGroup;
import org.telegram.telegrambots.meta.api.methods.send.SendPaidMedia;
import org.telegram.telegrambots.meta.api.methods.stickers.AddStickerToSet;
import org.telegram.telegrambots.meta.api.methods.stickers.CreateNewStickerSet;
import org.telegram.telegrambots.meta.api.methods.stickers.ReplaceStickerInSet;
import org.telegram.telegrambots.meta.api.methods.stickers.UploadStickerFile;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageMedia;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.message.SendMessageResult;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.generics.TelegramClient;

import java.io.Serializable;

/**
 * Default {@link MessageExecutor} dispatching over a thread-safe {@link TelegramClient}: every
 * multipart method gets its typed {@code execute} overload, everything else the generic one.
 * {@code SetWebhook} is deliberately unsupported, since the bot runs on long polling.
 */
@Slf4j
public class TelegramClientMessageExecutor implements MessageExecutor {

    private final TelegramClient telegramClient;
    private final ErrorHandlerFactory errorHandler;

    public TelegramClientMessageExecutor(TelegramClient telegramClient, ErrorHandlerFactory errorHandler) {
        this.telegramClient = telegramClient;
        this.errorHandler = errorHandler;
    }

    @Override
    public <T extends Serializable> T execute(PartialBotApiMethod<T> message) {
        try {
            return executeOrThrow(message);
        } catch (UnsupportedOperationException ex) {
            log.warn("Unsupported message type {}; routing through error handler", message.getClass().getSimpleName());
            errorHandler.handle(ex).subscribe(this::execute);
            return null;
        } catch (TelegramApiException ex) {
            log.error("Cannot execute message in chat (type={})", message.getClass().getSimpleName(), ex);
            return null;
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends Serializable> T executeOrThrow(PartialBotApiMethod<T> message) throws TelegramApiException {
        log.debug("Executing {}", message.getClass().getSimpleName());
        return switch (message) {
            case BotApiMethod<?> botApiMethod -> telegramClient.execute((BotApiMethod<T>) botApiMethod);
            // photo, document, video, audio, voice, sticker, animation, video note, live photo, rich message
            case CallbackReplyMethod reply -> (T) sentMessage(telegramClient.executeWithResult(reply), message);
            case SendMediaGroup sendMediaGroup -> (T) telegramClient.execute(sendMediaGroup);
            case SendPaidMedia sendPaidMedia -> (T) telegramClient.execute(sendPaidMedia);
            case EditMessageMedia editMessageMedia -> (T) telegramClient.execute(editMessageMedia);
            case SetChatPhoto setChatPhoto -> (T) telegramClient.execute(setChatPhoto);
            case SetMyProfilePhoto setMyProfilePhoto -> (T) telegramClient.execute(setMyProfilePhoto);
            case SetBusinessAccountProfilePhoto setProfilePhoto -> (T) telegramClient.execute(setProfilePhoto);
            case CreateNewStickerSet createNewStickerSet -> (T) telegramClient.execute(createNewStickerSet);
            case AddStickerToSet addStickerToSet -> (T) telegramClient.execute(addStickerToSet);
            case ReplaceStickerInSet replaceStickerInSet -> (T) telegramClient.execute(replaceStickerInSet);
            case UploadStickerFile uploadStickerFile -> (T) telegramClient.execute(uploadStickerFile);
            default -> throw new UnsupportedOperationException(
                "Message type " + message.getClass().getSimpleName() + " is not supported");
        };
    }

    /** The message a send produced; a callback-only ephemeral reply has none, which is not supported yet. */
    private static Message sentMessage(SendMessageResult result, PartialBotApiMethod<?> method) throws TelegramApiException {
        if (result.getMessage() == null) {
            throw new TelegramApiException("A callback-only reply to " + method.getClass().getSimpleName()
                + " has no message, and the starter does not support callback-only replies yet");
        }
        return result.getMessage();
    }
}
