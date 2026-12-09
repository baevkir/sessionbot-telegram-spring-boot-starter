package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import io.github.baevkir.sessionbot.screen.Button;
import io.github.baevkir.sessionbot.screen.Media;
import io.github.baevkir.sessionbot.screen.Screen;
import io.github.baevkir.sessionbot.text.Text;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.methods.ParseMode;
import org.telegram.telegrambots.meta.api.methods.send.SendAnimation;
import org.telegram.telegrambots.meta.api.methods.send.SendAudio;
import org.telegram.telegrambots.meta.api.methods.send.SendDocument;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.send.SendPhoto;
import org.telegram.telegrambots.meta.api.methods.send.SendSticker;
import org.telegram.telegrambots.meta.api.methods.send.SendVideo;
import org.telegram.telegrambots.meta.api.methods.send.SendVideoNote;
import org.telegram.telegrambots.meta.api.methods.send.SendVoice;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditEphemeralMessageCaption;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditEphemeralMessageMedia;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageCaption;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageMedia;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.media.InputMedia;
import org.telegram.telegrambots.meta.api.objects.media.InputMediaAnimation;
import org.telegram.telegrambots.meta.api.objects.media.InputMediaAudio;
import org.telegram.telegrambots.meta.api.objects.media.InputMediaDocument;
import org.telegram.telegrambots.meta.api.objects.media.InputMediaPhoto;
import org.telegram.telegrambots.meta.api.objects.media.InputMediaVideo;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

import static io.github.baevkir.sessionbot.text.Text.bold;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScreenMethodsTest {

    private final ScreenRenderer renderer = new ScreenRenderer(Fixtures.labels(Locale.ENGLISH), type -> true);
    private final MessageRef chatCard = MessageRef.chat("42", 7);

    @Test
    void aPhotoIsSentWithItsCaptionKeyboardAndSilence() {
        var rendered = render(Screen.photo(Media.id("file"), bold("chart")).row(Button.data("Go", "/go")).silent());

        var send = (SendPhoto) ScreenMethods.send(rendered, "42");

        assertThat(send.getChatId()).isEqualTo("42");
        assertThat(send.getPhoto().getAttachName()).isEqualTo("file");
        assertThat(send.getCaption()).isEqualTo("<b>chart</b>");
        assertThat(send.getParseMode()).isEqualTo(ParseMode.HTML);
        assertThat(send.getReplyMarkup()).isSameAs(rendered.keyboard());
        assertThat(send.getDisableNotification()).isTrue();
    }

    @Test
    void aMediaScreenWithoutCaptionIsSentWithoutOne() {
        var send = (SendDocument) ScreenMethods.send(render(Screen.document(Media.url("https://e.com/a.pdf"))), "42");

        assertThat(send.getDocument().getAttachName()).isEqualTo("https://e.com/a.pdf");
        assertThat(send.getCaption()).isNull();
        assertThat(send.getParseMode()).isNull();
        assertThat(send.getDisableNotification()).isNull();
    }

    @Test
    void aTextScreenIsSentAsAMessage() {
        var send = (SendMessage) ScreenMethods.send(render(Screen.of(bold("x"))), "42");

        assertThat(send.getText()).isEqualTo("<b>x</b>");
        assertThat(send.getParseMode()).isEqualTo(ParseMode.HTML);
    }

    @Test
    void eachMediaKindIsSentWithItsMethod() {
        var media = Media.id("file");

        assertThat(List.of(Screen.photo(media), Screen.document(media), Screen.video(media), Screen.animation(media),
                Screen.audio(media), Screen.voice(media), Screen.videoNote(media), Screen.sticker(media)))
            .<Class<?>>map(screen -> ScreenMethods.send(render(screen), "42").getClass())
            .containsExactly(SendPhoto.class, SendDocument.class, SendVideo.class, SendAnimation.class,
                SendAudio.class, SendVoice.class, SendVideoNote.class, SendSticker.class);
    }

    @Test
    void bytesBecomeAFreshUploadEachTime() throws IOException {
        var rendered = render(Screen.photo(Media.bytes("chart.png", new byte[] {1, 2, 3})));

        var first = (SendPhoto) ScreenMethods.send(rendered, "42");
        var second = (SendPhoto) ScreenMethods.send(rendered, "42");

        assertThat(first.getPhoto().getNewMediaStream()).isNotSameAs(second.getPhoto().getNewMediaStream());
        assertThat(first.getPhoto().getNewMediaStream().readAllBytes()).containsExactly(1, 2, 3);
        assertThat(second.getPhoto().getNewMediaStream().readAllBytes()).containsExactly(1, 2, 3);
        assertThat(second.getPhoto().getMediaName()).isEqualTo("chart.png");
    }

    @Test
    void anAlbumIsOneSendMediaGroupWithEachItemsCaption() throws IOException {
        var rendered = render(Screen.album(Screen.photo(Media.bytes("a.png", new byte[] {1}), bold("first")),
            Screen.video(Media.id("clip")), Screen.photo(Media.url("https://e.com/c.png"))).silent());

        var group = ScreenMethods.sendAlbum(rendered, "42");
        var again = ScreenMethods.sendAlbum(rendered, "42");

        assertThat(group.getChatId()).isEqualTo("42");
        assertThat(group.getDisableNotification()).isTrue();
        assertThat(group.getMedias()).<Class<?>>map(Object::getClass)
            .containsExactly(InputMediaPhoto.class, InputMediaVideo.class, InputMediaPhoto.class);
        assertThat(group.getMedias()).extracting(InputMedia::getCaption).containsExactly("<b>first</b>", null, null);
        assertThat(group.getMedias()).extracting(InputMedia::getParseMode).containsExactly(ParseMode.HTML, null, null);
        assertThat(group.getMedias()).extracting(InputMedia::getMedia)
            .containsExactly("attach://a.png", "clip", "https://e.com/c.png");
        assertThat(group.getMedias().getFirst().getNewMediaStream().readAllBytes()).containsExactly(1);
        assertThat(again.getMedias().getFirst().getNewMediaStream().readAllBytes()).containsExactly(1);
        assertThat(ScreenMethods.sendAlbum(render(Screen.album(Screen.document(Media.id("a")),
            Screen.document(Media.id("b")))), "42").getDisableNotification()).isNull();
    }

    @Test
    void anAlbumIsNoSingleMessageOrEdit() {
        var album = render(Screen.album(Screen.photo(Media.id("a")), Screen.photo(Media.id("b"))));

        assertThatThrownBy(() -> ScreenMethods.send(album, "42")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ScreenMethods.edit(album, chatCard)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aCaptionOrUnchangedScreenCannotBeSent() {
        assertThatThrownBy(() -> ScreenMethods.send(render(Screen.caption(Text.of("c"))), "42"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ScreenMethods.send(render(Screen.unchanged()), "42"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aTextScreenEditsTheText() {
        var rendered = render(Screen.of(bold("x")).row(Button.data("Go", "/go")));

        assertThat(ScreenMethods.edit(rendered, chatCard)).get().usingRecursiveComparison()
            .isEqualTo(chatCard.editText("<b>x</b>", ParseMode.HTML, rendered.keyboard()));
    }

    @Test
    void aMediaScreenEditsTheMediaCaptionAndKeyboardAtOnce() {
        var rendered = render(Screen.photo(Media.id("file"), bold("chart")).row(Button.data("Go", "/go")));

        var edit = (EditMessageMedia) ScreenMethods.edit(rendered, chatCard).orElseThrow();

        assertThat(edit.getChatId()).isEqualTo("42");
        assertThat(edit.getMessageId()).isEqualTo(7);
        assertThat(edit.getReplyMarkup()).isSameAs(rendered.keyboard());
        assertThat(edit.getMedia()).isInstanceOf(InputMediaPhoto.class);
        assertThat(edit.getMedia().getMedia()).isEqualTo("file");
        assertThat(edit.getMedia().getCaption()).isEqualTo("<b>chart</b>");
        assertThat(edit.getMedia().getParseMode()).isEqualTo(ParseMode.HTML);
    }

    @Test
    void eachEditableMediaKindEditsWithItsInputMedia() {
        var media = Media.id("file");

        assertThat(List.of(Screen.photo(media), Screen.document(media), Screen.video(media), Screen.animation(media),
                Screen.audio(media)))
            .<Class<?>>map(screen -> ((EditMessageMedia) ScreenMethods.edit(render(screen), chatCard).orElseThrow())
                .getMedia().getClass())
            .containsExactly(InputMediaPhoto.class, InputMediaDocument.class, InputMediaVideo.class,
                InputMediaAnimation.class, InputMediaAudio.class);
    }

    @Test
    void aVoiceVideoNoteOrStickerHasNoEdit() {
        var media = Media.id("file");

        assertThat(List.of(Screen.voice(media), Screen.videoNote(media), Screen.sticker(media)))
            .allSatisfy(screen -> assertThat(ScreenMethods.edit(render(screen), chatCard)).isEmpty());
    }

    @Test
    void aCaptionScreenEditsTheCaption() {
        var rendered = render(Screen.caption(bold("stale")).row(Button.data("Go", "/go")));

        var edit = (EditMessageCaption) ScreenMethods.edit(rendered, chatCard).orElseThrow();

        assertThat(edit.getCaption()).isEqualTo("<b>stale</b>");
        assertThat(edit.getParseMode()).isEqualTo(ParseMode.HTML);
        assertThat(edit.getReplyMarkup()).isSameAs(rendered.keyboard());
    }

    @Test
    void anUnchangedScreenEditsTheKeyboardOnly() {
        var rendered = render(Screen.unchanged().row(Button.data("Go", "/go")));

        assertThat(ScreenMethods.edit(rendered, chatCard)).get().usingRecursiveComparison()
            .isEqualTo(EditMessageReplyMarkup.builder().chatId("42").messageId(7).replyMarkup(rendered.keyboard())
                .build());
    }

    @Test
    void anEphemeralCardIsEditedWithTheEphemeralMethods() {
        var card = MessageRef.ephemeral("42", 8L, 9);

        var media = (EditEphemeralMessageMedia) ScreenMethods.edit(render(Screen.photo(Media.id("file"))), card)
            .orElseThrow();
        var caption = (EditEphemeralMessageCaption) ScreenMethods.edit(render(Screen.caption(Text.of("c"))), card)
            .orElseThrow();

        assertThat(media.getReceiverUserId()).isEqualTo(8L);
        assertThat(media.getEphemeralMessageId()).isEqualTo(9);
        assertThat(media.getMedia().getMedia()).isEqualTo("file");
        assertThat(caption.getReceiverUserId()).isEqualTo(8L);
        assertThat(caption.getCaption()).isEqualTo("c");
    }

    @Test
    void aBusinessCardIsEditedThroughItsConnection() {
        var card = new MessageRef.Chat("42", 7, "bc-1");

        var edit = (EditMessageMedia) ScreenMethods.edit(render(Screen.photo(Media.id("file"))), card).orElseThrow();

        assertThat(edit.getBusinessConnectionId()).isEqualTo("bc-1");
    }

    @Test
    void bytesOnAnInlineCardFailBeforeAnyCall() {
        var card = MessageRef.inline("inl-1");
        var rendered = render(Screen.photo(Media.bytes("chart.png", new byte[] {1})));

        assertThatThrownBy(() -> ScreenMethods.edit(rendered, card)).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("inline");
        var edit = (EditMessageMedia) ScreenMethods.edit(render(Screen.photo(Media.id("file"))), card).orElseThrow();
        assertThat(edit.getInlineMessageId()).isEqualTo("inl-1");
    }

    @Test
    void aSendInPlaceOfAChatCardKeepsItsBusinessConnection() {
        var send = (SendPhoto) ScreenMethods.sendInPlaceOf(render(Screen.photo(Media.id("file"))),
            new MessageRef.Chat("42", 7, "bc-1"));

        assertThat(send.getChatId()).isEqualTo("42");
        assertThat(send.getBusinessConnectionId()).isEqualTo("bc-1");
        assertThat(send.getEphemeralMessageParameters()).isNull();
    }

    @Test
    void aSendInPlaceOfAnEphemeralCardGoesToItsReceiver() {
        var send = (SendPhoto) ScreenMethods.sendInPlaceOf(render(Screen.photo(Media.id("file"))),
            MessageRef.ephemeral("42", 8L, 9));

        assertThat(send.getChatId()).isEqualTo("42");
        assertThat(send.getEphemeralMessageParameters().getReceiverUserId()).isEqualTo(8L);
    }

    @Test
    void aSendInPlaceOfAnInlineCardFails() {
        assertThatThrownBy(() -> ScreenMethods.sendInPlaceOf(render(Screen.of(Text.of("x"))),
            MessageRef.inline("inl-1"))).isInstanceOf(IllegalArgumentException.class);
    }

    private ScreenRenderer.Rendered render(Screen screen) {
        return renderer.render(screen, null);
    }
}
