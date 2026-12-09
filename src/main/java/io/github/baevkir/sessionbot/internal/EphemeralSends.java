package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.UpdateWrapper;
import org.telegram.telegrambots.meta.api.methods.CopyMessage;
import org.telegram.telegrambots.meta.api.methods.CopyMessages;
import org.telegram.telegrambots.meta.api.methods.ForwardMessages;
import org.telegram.telegrambots.meta.api.methods.botapimethods.BotApiMethodMessage;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.checklist.EditMessageChecklist;
import org.telegram.telegrambots.meta.api.methods.send.CallbackReplyMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendAnimation;
import org.telegram.telegrambots.meta.api.methods.send.SendAudio;
import org.telegram.telegrambots.meta.api.methods.send.SendContact;
import org.telegram.telegrambots.meta.api.methods.send.SendDocument;
import org.telegram.telegrambots.meta.api.methods.send.SendLivePhoto;
import org.telegram.telegrambots.meta.api.methods.send.SendLocation;
import org.telegram.telegrambots.meta.api.methods.send.SendMediaGroup;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.send.SendPaidMedia;
import org.telegram.telegrambots.meta.api.methods.send.SendPhoto;
import org.telegram.telegrambots.meta.api.methods.send.SendRichMessage;
import org.telegram.telegrambots.meta.api.methods.send.SendSticker;
import org.telegram.telegrambots.meta.api.methods.send.SendVenue;
import org.telegram.telegrambots.meta.api.methods.send.SendVideo;
import org.telegram.telegrambots.meta.api.methods.send.SendVideoNote;
import org.telegram.telegrambots.meta.api.methods.send.SendVoice;
import org.telegram.telegrambots.meta.api.objects.ReplyParameters;
import org.telegram.telegrambots.meta.api.objects.ephemeral.EphemeralMessageParameters;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The forms of a send only one member sees: a reply to their tap or to their ephemeral message, which any bot may
 * send, or a standalone ephemeral message, which needs admin rights. Every form names the receiver.
 */
final class EphemeralSends {

    private EphemeralSends() {
    }

    /** A method that posts in the chat but cannot be ephemeral, so a private conversation must not send it. */
    static boolean postsPublicly(PartialBotApiMethod<?> method) {
        if (method instanceof CallbackReplyMethod) {
            return false;
        }
        return method instanceof BotApiMethodMessage && !(method instanceof EditMessageChecklist)
            || method instanceof SendMediaGroup || method instanceof SendPaidMedia
            || method instanceof CopyMessage || method instanceof CopyMessages || method instanceof ForwardMessages;
    }

    /** A method addressed to the conversation's own chat; one for another chat goes out as built. */
    static boolean inChatOf(CommandContext context, PartialBotApiMethod<?> method) {
        return context.getChatId().equals(TelegramCallClassifier.chatIdOf(method));
    }

    /** A send that can be ephemeral and does not name its receiver already. */
    static boolean deliverable(PartialBotApiMethod<?> method) {
        return method instanceof CallbackReplyMethod reply && reply.getEphemeralMessageParameters() == null;
    }

    /**
     * Makes {@code send} a reply only the acting member sees, to their tap or else to their ephemeral message, or
     * else a standalone ephemeral message. Returns whether it replies, so that a refusal is worth a standalone retry.
     */
    static boolean asReply(PartialBotApiMethod<?> send, CommandContext context) {
        var acting = actingUpdate(context);
        var fields = fields(send);
        var member = acting.getFrom().getId();
        if (acting.getUpdate().hasCallbackQuery()) {
            fields.parameters().accept(EphemeralMessageParameters.builder()
                .receiverUserId(member)
                .callbackQueryId(acting.getUpdate().getCallbackQuery().getId())
                .build());
            return true;
        }
        if (acting.isEphemeral() && !fields.repliesOnItsOwn()) {
            fields.parameters().accept(EphemeralMessageParameters.builder().receiverUserId(member).build());
            fields.setReply().accept(ReplyParameters.builder()
                .ephemeralMessageId(acting.getUpdate().getMessage().getEphemeralMessageId())
                .build());
            return true;
        }
        asStandalone(send, context);
        return false;
    }

    /** Makes {@code send} a standalone ephemeral message for the acting member, which needs admin rights. */
    static void asStandalone(PartialBotApiMethod<?> send, CommandContext context) {
        var fields = fields(send);
        fields.parameters().accept(EphemeralMessageParameters.builder()
            .receiverUserId(actingUpdate(context).getFrom().getId())
            .build());
        var reply = fields.reply().get();
        if (reply != null && reply.getEphemeralMessageId() != null) {
            fields.setReply().accept(null);
        }
    }

    /** Makes {@code send} a standalone ephemeral message for {@code receiverUserId}. */
    static void forReceiver(PartialBotApiMethod<?> send, long receiverUserId) {
        fields(send).parameters().accept(EphemeralMessageParameters.builder().receiverUserId(receiverUserId).build());
    }

    /** Makes {@code send} show in place of the tapped card, for the tapper only. */
    static void asReplacement(PartialBotApiMethod<?> send, UpdateWrapper tap) {
        fields(send).parameters().accept(EphemeralMessageParameters.builder()
            .receiverUserId(tap.getFrom().getId())
            .callbackQueryId(tap.getUpdate().getCallbackQuery().getId())
            .replaceCallbackQueryMessage(true)
            .build());
    }

    /** The update being handled: the latest one, else the one that opened the conversation. */
    static UpdateWrapper actingUpdate(CommandContext context) {
        return context.getCurrentUpdate().orElseGet(context::getCommandUpdate);
    }

    private static Fields fields(PartialBotApiMethod<?> send) {
        return switch (send) {
            case SendMessage message -> new Fields(message::setEphemeralMessageParameters,
                message::getReplyParameters, message::setReplyParameters, message::getReplyToMessageId);
            case SendPhoto photo -> new Fields(photo::setEphemeralMessageParameters,
                photo::getReplyParameters, photo::setReplyParameters, photo::getReplyToMessageId);
            case SendDocument document -> new Fields(document::setEphemeralMessageParameters,
                document::getReplyParameters, document::setReplyParameters, document::getReplyToMessageId);
            case SendAnimation animation -> new Fields(animation::setEphemeralMessageParameters,
                animation::getReplyParameters, animation::setReplyParameters, animation::getReplyToMessageId);
            case SendAudio audio -> new Fields(audio::setEphemeralMessageParameters,
                audio::getReplyParameters, audio::setReplyParameters, audio::getReplyToMessageId);
            case SendVideo video -> new Fields(video::setEphemeralMessageParameters,
                video::getReplyParameters, video::setReplyParameters, video::getReplyToMessageId);
            case SendVideoNote videoNote -> new Fields(videoNote::setEphemeralMessageParameters,
                videoNote::getReplyParameters, videoNote::setReplyParameters, videoNote::getReplyToMessageId);
            case SendVoice voice -> new Fields(voice::setEphemeralMessageParameters,
                voice::getReplyParameters, voice::setReplyParameters, voice::getReplyToMessageId);
            case SendSticker sticker -> new Fields(sticker::setEphemeralMessageParameters,
                sticker::getReplyParameters, sticker::setReplyParameters, sticker::getReplyToMessageId);
            case SendContact contact -> new Fields(contact::setEphemeralMessageParameters,
                contact::getReplyParameters, contact::setReplyParameters, contact::getReplyToMessageId);
            case SendLocation location -> new Fields(location::setEphemeralMessageParameters,
                location::getReplyParameters, location::setReplyParameters, location::getReplyToMessageId);
            case SendVenue venue -> new Fields(venue::setEphemeralMessageParameters,
                venue::getReplyParameters, venue::setReplyParameters, venue::getReplyToMessageId);
            case SendLivePhoto livePhoto -> new Fields(livePhoto::setEphemeralMessageParameters,
                livePhoto::getReplyParameters, livePhoto::setReplyParameters, () -> null);
            case SendRichMessage richMessage -> new Fields(richMessage::setEphemeralMessageParameters,
                richMessage::getReplyParameters, richMessage::setReplyParameters, () -> null);
            default -> throw new IllegalArgumentException(send.getMethod() + " cannot be ephemeral");
        };
    }

    /** The fields of a send that make it ephemeral, which telegrambots offers on no common type. */
    private record Fields(Consumer<EphemeralMessageParameters> parameters, Supplier<ReplyParameters> reply,
                          Consumer<ReplyParameters> setReply, Supplier<Integer> replyToMessageId) {

        boolean repliesOnItsOwn() {
            return reply.get() != null || replyToMessageId.get() != null;
        }
    }
}
