package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.screen.Body;
import io.github.baevkir.sessionbot.screen.Media;
import org.telegram.telegrambots.meta.api.methods.ParseMode;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.polls.SendPoll;
import org.telegram.telegrambots.meta.api.methods.send.SendAnimation;
import org.telegram.telegrambots.meta.api.methods.send.SendAudio;
import org.telegram.telegrambots.meta.api.methods.send.SendContact;
import org.telegram.telegrambots.meta.api.methods.send.SendDice;
import org.telegram.telegrambots.meta.api.methods.send.SendDocument;
import org.telegram.telegrambots.meta.api.methods.send.SendLocation;
import org.telegram.telegrambots.meta.api.methods.send.SendMediaGroup;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.send.SendPhoto;
import org.telegram.telegrambots.meta.api.methods.send.SendSticker;
import org.telegram.telegrambots.meta.api.methods.send.SendVenue;
import org.telegram.telegrambots.meta.api.methods.send.SendVideo;
import org.telegram.telegrambots.meta.api.methods.send.SendVideoNote;
import org.telegram.telegrambots.meta.api.methods.send.SendVoice;
import org.telegram.telegrambots.meta.api.objects.InputFile;
import org.telegram.telegrambots.meta.api.objects.media.InputMedia;
import org.telegram.telegrambots.meta.api.objects.media.InputMediaAnimation;
import org.telegram.telegrambots.meta.api.objects.media.InputMediaAudio;
import org.telegram.telegrambots.meta.api.objects.media.InputMediaDocument;
import org.telegram.telegrambots.meta.api.objects.media.InputMediaPhoto;
import org.telegram.telegrambots.meta.api.objects.media.InputMediaVideo;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.polls.input.InputPollOption;

import java.io.ByteArrayInputStream;
import java.io.Serializable;
import java.time.Duration;
import java.util.Optional;

/**
 * The telegrambots methods a rendered screen becomes: a new message, or the edit its body picks for a card. Each
 * call builds new methods, since an upload's stream is read once.
 */
final class ScreenMethods {

    private ScreenMethods() {
    }

    /** A new message with the screen in {@code chatId}. */
    static PartialBotApiMethod<Message> send(ScreenRenderer.Rendered rendered, String chatId) {
        return message(rendered, chatId, null);
    }

    /** The album as one media group in {@code chatId}, each item with its own caption. */
    static SendMediaGroup sendAlbum(ScreenRenderer.Rendered rendered, String chatId) {
        var medias = rendered.items().stream()
            .map(item -> inputMedia((Body.MediaBody) item.body(), item.html()))
            .toList();
        return SendMediaGroup.builder().chatId(chatId).medias(medias)
            .disableNotification(rendered.silent() ? Boolean.TRUE : null).build();
    }

    /**
     * A new message with the screen where {@code card} is: in its chat and business account, or to its receiver,
     * which fails for a screen Telegram sends to no single member.
     */
    static PartialBotApiMethod<Message> sendInPlaceOf(ScreenRenderer.Rendered rendered, MessageRef card) {
        return switch (card) {
            case MessageRef.Chat chat -> message(rendered, chat.chatId(), chat.businessConnectionId());
            case MessageRef.Ephemeral ephemeral -> {
                var send = message(rendered, ephemeral.chatId(), null);
                if (!EphemeralSends.deliverable(send)) {
                    throw new IllegalArgumentException("Telegram sends no " + ScreenRenderer.kindOf(rendered.body())
                        + " privately, so one cannot take the place of ephemeral message "
                        + ephemeral.ephemeralMessageId());
                }
                EphemeralSends.forReceiver(send, ephemeral.receiverUserId());
                yield send;
            }
            case MessageRef.Inline inline -> throw new IllegalArgumentException(
                "Inline message " + inline.inlineMessageId() + " has no chat to send a screen to");
        };
    }

    /**
     * The edit that makes {@code card} show the screen, picked by the screen alone; empty when no edit turns a
     * message into it. An inline card takes no upload, so {@code Media.bytes} on one fails.
     */
    static Optional<PartialBotApiMethod<? extends Serializable>> edit(ScreenRenderer.Rendered rendered,
                                                                      MessageRef card) {
        var keyboard = rendered.keyboard();
        PartialBotApiMethod<? extends Serializable> edit = switch (rendered.body()) {
            case Body.TextBody ignored -> card.editText(rendered.html(), ParseMode.HTML, keyboard);
            case Body.MediaBody media -> {
                var input = inputMedia(media, rendered.html());
                if (input != null && card instanceof MessageRef.Inline && media.media() instanceof Media.Bytes bytes) {
                    throw new IllegalArgumentException("An inline message takes no upload: edit it with Media.id or "
                        + "Media.url, not " + bytes);
                }
                yield input == null ? null : card.editMedia(input, keyboard);
            }
            case Body.CaptionBody ignored -> card.editCaption(rendered.html(), parseMode(rendered.html()), keyboard);
            case Body.UnchangedBody ignored -> card.editKeyboard(keyboard);
            case Body.AlbumBody ignored -> throw severalMessages();
            case Body.LocationBody location -> location.livePeriod() == null ? null
                : card.editLiveLocation(location.latitude(), location.longitude(), keyboard).orElse(null);
            case Body.VenueBody ignored -> null;
            case Body.ContactBody ignored -> null;
            case Body.DiceBody ignored -> null;
            case Body.PollBody ignored -> null;
        };
        return Optional.ofNullable(edit);
    }

    private static PartialBotApiMethod<Message> message(ScreenRenderer.Rendered rendered, String chatId,
                                                        String businessConnectionId) {
        var html = rendered.html();
        var keyboard = rendered.keyboard();
        var silent = rendered.silent() ? Boolean.TRUE : null;
        return switch (rendered.body()) {
            case Body.TextBody ignored -> SendMessage.builder().chatId(chatId)
                .businessConnectionId(businessConnectionId).text(html).parseMode(ParseMode.HTML).replyMarkup(keyboard)
                .disableNotification(silent).build();
            case Body.MediaBody media -> {
                var file = inputFile(media.media());
                var parseMode = parseMode(html);
                yield switch (media.kind()) {
                    case PHOTO -> SendPhoto.builder().chatId(chatId).businessConnectionId(businessConnectionId)
                        .photo(file).caption(html).parseMode(parseMode).replyMarkup(keyboard)
                        .disableNotification(silent).build();
                    case DOCUMENT -> SendDocument.builder().chatId(chatId).businessConnectionId(businessConnectionId)
                        .document(file).caption(html).parseMode(parseMode).replyMarkup(keyboard)
                        .disableNotification(silent).build();
                    case VIDEO -> SendVideo.builder().chatId(chatId).businessConnectionId(businessConnectionId)
                        .video(file).caption(html).parseMode(parseMode).replyMarkup(keyboard)
                        .disableNotification(silent).build();
                    case ANIMATION -> SendAnimation.builder().chatId(chatId).businessConnectionId(businessConnectionId)
                        .animation(file).caption(html).parseMode(parseMode).replyMarkup(keyboard)
                        .disableNotification(silent).build();
                    case AUDIO -> SendAudio.builder().chatId(chatId).businessConnectionId(businessConnectionId)
                        .audio(file).caption(html).parseMode(parseMode).replyMarkup(keyboard)
                        .disableNotification(silent).build();
                    case VOICE -> SendVoice.builder().chatId(chatId).businessConnectionId(businessConnectionId)
                        .voice(file).caption(html).parseMode(parseMode).replyMarkup(keyboard)
                        .disableNotification(silent).build();
                    case VIDEO_NOTE -> SendVideoNote.builder().chatId(chatId).businessConnectionId(businessConnectionId)
                        .videoNote(file).replyMarkup(keyboard).disableNotification(silent).build();
                    case STICKER -> SendSticker.builder().chatId(chatId).businessConnectionId(businessConnectionId)
                        .sticker(file).replyMarkup(keyboard).disableNotification(silent).build();
                };
            }
            case Body.LocationBody location -> SendLocation.builder().chatId(chatId)
                .businessConnectionId(businessConnectionId).latitude(location.latitude())
                .longitude(location.longitude()).livePeriod(seconds(location.livePeriod())).replyMarkup(keyboard)
                .disableNotification(silent).build();
            case Body.VenueBody venue -> SendVenue.builder().chatId(chatId).businessConnectionId(businessConnectionId)
                .latitude(venue.latitude()).longitude(venue.longitude()).title(venue.title()).address(venue.address())
                .replyMarkup(keyboard).disableNotification(silent).build();
            case Body.ContactBody contact -> SendContact.builder().chatId(chatId)
                .businessConnectionId(businessConnectionId).phoneNumber(contact.phoneNumber())
                .firstName(contact.firstName()).replyMarkup(keyboard).disableNotification(silent).build();
            case Body.DiceBody dice -> SendDice.builder().chatId(chatId).businessConnectionId(businessConnectionId)
                .emoji(dice.emoji()).replyMarkup(keyboard).disableNotification(silent).build();
            case Body.PollBody poll -> SendPoll.builder().chatId(chatId).businessConnectionId(businessConnectionId)
                .question(poll.question())
                .options(poll.options().stream().map(option -> InputPollOption.builder().text(option).build()).toList())
                .isAnonymous(poll.anonymous()).replyMarkup(keyboard).disableNotification(silent).build();
            case Body.CaptionBody ignored -> throw notAMessage();
            case Body.UnchangedBody ignored -> throw notAMessage();
            case Body.AlbumBody ignored -> throw severalMessages();
        };
    }

    /** The file as Telegram's {@code InputMedia}; {@code null} for a kind no edit turns a message into. */
    private static InputMedia inputMedia(Body.MediaBody media, String caption) {
        InputMedia.InputMediaBuilder<?, ?> builder = switch (media.kind()) {
            case PHOTO -> InputMediaPhoto.builder();
            case DOCUMENT -> InputMediaDocument.builder();
            case VIDEO -> InputMediaVideo.builder();
            case ANIMATION -> InputMediaAnimation.builder();
            case AUDIO -> InputMediaAudio.builder();
            case VOICE, VIDEO_NOTE, STICKER -> null;
        };
        if (builder == null) {
            return null;
        }
        switch (media.media()) {
            case Media.Id id -> builder.media(id.fileId());
            case Media.Url url -> builder.media(url.url());
            case Media.Bytes bytes -> builder.media(new ByteArrayInputStream(bytes.bytes()), bytes.name());
        }
        return builder.caption(caption).parseMode(parseMode(caption)).build();
    }

    private static InputFile inputFile(Media media) {
        return switch (media) {
            case Media.Id id -> new InputFile(id.fileId());
            case Media.Url url -> new InputFile(url.url());
            case Media.Bytes bytes -> new InputFile(new ByteArrayInputStream(bytes.bytes()), bytes.name());
        };
    }

    private static Integer seconds(Duration period) {
        return period == null ? null : Math.toIntExact(period.toSeconds());
    }

    private static String parseMode(String html) {
        return html == null ? null : ParseMode.HTML;
    }

    private static IllegalArgumentException severalMessages() {
        return new IllegalArgumentException("An album is several messages: it is sent as one media group");
    }

    private static IllegalArgumentException notAMessage() {
        return new IllegalArgumentException(
            "Screen.caption and Screen.unchanged() change a message's caption or keyboard, so they are never sent");
    }
}
