package io.github.baevkir.sessionbot;

import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.objects.Update;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UpdateWrapperTest {

    @Test
    @DisplayName("wrap rejects null update")
    void wrapNull() {
        assertThatThrownBy(() -> UpdateWrapper.wrap(null))
            .isInstanceOf(NullPointerException.class)
            .hasMessage("Update is null.");
    }

    @Test
    @DisplayName("wrap of update with neither message nor callback wraps as an empty, non-command descriptor")
    void wrapNoTextWrapsAsEmptyDescriptor() {
        var update = new Update();
        update.setUpdateId(1);
        var wrapper = UpdateWrapper.wrap(update);
        assertThat(wrapper.isCommand()).isFalse();
        assertThat(wrapper.getAnswers()).isEmpty();
    }

    @Test
    void anEphemeralMessageHasNoMessageId() {
        var update = Fixtures.wrap(Fixtures.groupEphemeralCommandUpdate(1, 7001, Fixtures.alice(), "/order"));

        assertThat(update.isEphemeral()).isTrue();
        assertThat(update.getMessageId()).isEmpty();
    }

    @Test
    void aTapOnAnEphemeralMessageIsEphemeral() {
        assertThat(Fixtures.wrap(Fixtures.groupEphemeralTapUpdate(1, 900, Fixtures.alice(), "book")).isEphemeral())
            .isTrue();
        assertThat(Fixtures.wrap(Fixtures.groupTapUpdate(1, 500, Fixtures.alice(), "book")).isEphemeral()).isFalse();
        assertThat(Fixtures.wrap(Fixtures.groupMessageUpdate(1, 100, Fixtures.alice(), "/order")).isEphemeral())
            .isFalse();
    }

    @Nested
    @DisplayName("getChatId")
    class ChatId {

        @Test
        void fromMessage() {
            var wrapper = UpdateWrapper.wrap(Fixtures.messageUpdate(1, 99L, 10, "/order"));
            assertThat(wrapper.getChatId()).isEqualTo("99");
        }

        @Test
        void fromCallbackQuery() {
            var wrapper = UpdateWrapper.wrap(Fixtures.callbackUpdate(2, 77L, 10, "book"));
            assertThat(wrapper.getChatId()).isEqualTo("77");
        }
    }

    @Nested
    @DisplayName("isCommand OR-logic")
    class IsCommand {

        @Test
        void trueWhenDescriptorIsCommand() {
            assertThat(UpdateWrapper.wrap(Fixtures.messageUpdate(1, 1L, 1, "/order")).isCommand()).isTrue();
        }

        @Test
        void falseForPlainText() {
            assertThat(UpdateWrapper.wrap(Fixtures.messageUpdate(1, 1L, 1, "book")).isCommand()).isFalse();
        }

        @Test
        void trueWhenCallbackDataIsCommand() {
            assertThat(UpdateWrapper.wrap(Fixtures.callbackUpdate(2, 1L, 1, "/order")).isCommand()).isTrue();
        }

        @Test
        void falseForCallbackAnswerData() {
            assertThat(UpdateWrapper.wrap(Fixtures.callbackUpdate(2, 1L, 1, "book")).isCommand()).isFalse();
        }
    }

    @Nested
    @DisplayName("typed text vs callback data")
    class TypedVersusCallback {

        @Test
        void typedTextIsOneAnswerWithoutControlParams() {
            var wrapper = UpdateWrapper.wrap(Fixtures.messageUpdate(1, 1L, 1, "Tom & Jerry#approved"));
            assertThat(wrapper.getAnswers()).containsExactly("Tom & Jerry#approved");
            assertThat(wrapper.getDynamicParams().hasParam("approved")).isFalse();
        }

        @Test
        @DisplayName("a typed command's # is literal text in the answer, never a control param")
        void typedCommandCannotSetControlParams() {
            var wrapper = UpdateWrapper.wrap(Fixtures.messageUpdate(1, 1L, 1, "/order?buy#approved"));
            assertThat(wrapper.getCommand()).isEqualTo("order");
            assertThat(wrapper.getAnswers()).containsExactly("buy#approved");
            assertThat(wrapper.getDynamicParams().hasParam("approved")).isFalse();
        }

        @Test
        void callbackDataCarriesAnswersAndControlParams() {
            var wrapper = UpdateWrapper.wrap(Fixtures.callbackUpdate(2, 1L, 1, "buy&book#approved"));
            assertThat(wrapper.getAnswers()).containsExactly("buy", "book");
            assertThat(wrapper.getDynamicParams().hasParam("approved")).isTrue();
        }
    }

    @Nested
    @DisplayName("getFrom")
    class From {

        @Test
        void fromMessage() {
            var wrapper = UpdateWrapper.wrap(Fixtures.messageUpdate(1, 1L, 1, "/order"));
            assertThat(wrapper.getFrom().getUserName()).isEqualTo("tester");
        }

        @Test
        void fromCallback() {
            var wrapper = UpdateWrapper.wrap(Fixtures.callbackUpdate(2, 1L, 1, "book"));
            assertThat(wrapper.getFrom().getUserName()).isEqualTo("tester");
        }
    }

    @Test
    @DisplayName("getCallbackMessage present for callback, empty for message")
    void callbackMessage() {
        var callbackWrapper = UpdateWrapper.wrap(Fixtures.callbackUpdate(2, 1L, 33, "book"));
        assertThat(callbackWrapper.getCallbackMessage()).isPresent();
        assertThat(callbackWrapper.getCallbackMessage().get().getMessageId()).isEqualTo(33);

        var messageWrapper = UpdateWrapper.wrap(Fixtures.messageUpdate(1, 1L, 1, "/order"));
        assertThat(messageWrapper.getCallbackMessage()).isEmpty();
    }

    @Test
    @DisplayName("getMessageId present for message, empty for callback")
    void messageId() {
        assertThat(UpdateWrapper.wrap(Fixtures.messageUpdate(1, 1L, 12, "/order")).getMessageId()).contains(12);
        assertThat(UpdateWrapper.wrap(Fixtures.callbackUpdate(2, 1L, 1, "book")).getMessageId()).isEmpty();
    }

    @Test
    @DisplayName("getAnswers and getCommand delegate to descriptor")
    void delegation() {
        var wrapper = UpdateWrapper.wrap(Fixtures.messageUpdate(1, 1L, 1, "/order?buy&book"));
        assertThat(wrapper.getCommand()).isEqualTo("order");
        assertThat(wrapper.getAnswers()).containsExactly("buy", "book");
    }

    @Test
    void wrapsDocumentMessageWithoutText() {
        var wrapper = UpdateWrapper.wrap(Fixtures.documentUpdate(1, 42L, 100, "data.csv"));
        assertThat(wrapper.isCommand()).isFalse();
        assertThat(wrapper.getDocument()).isPresent();
        assertThat(wrapper.getDocument().get().getFileName()).isEqualTo("data.csv");
        assertThat(wrapper.getChatId()).isEqualTo("42");
    }

    @Test
    void exposesPhotosCaptionAndMediaGroup() {
        var wrapper = UpdateWrapper.wrap(Fixtures.photoUpdate(1, 42L, 100, "борщ", "g1"));
        assertThat(wrapper.getPhotos()).isPresent();
        assertThat(wrapper.getPhotos().get()).hasSize(2);
        assertThat(wrapper.getCaption()).contains("борщ");
        assertThat(wrapper.getMediaGroupId()).contains("g1");
    }

    @Test
    void photosAbsentOnPlainTextMessage() {
        var wrapper = UpdateWrapper.wrap(Fixtures.messageUpdate(1, 42L, 100, "hello"));
        assertThat(wrapper.getPhotos()).isEmpty();
        assertThat(wrapper.getCaption()).isEmpty();
        assertThat(wrapper.getMediaGroupId()).isEmpty();
    }

    @Test
    void documentAbsentOnPlainTextMessage() {
        var wrapper = UpdateWrapper.wrap(Fixtures.messageUpdate(1, 42L, 100, "hello"));
        assertThat(wrapper.getDocument()).isEmpty();
    }

    @Test
    @DisplayName("getAddressee exposes the @bot a typed command names")
    void addressee() {
        assertThat(UpdateWrapper.wrap(Fixtures.messageUpdate(1, 1L, 1, "/order@MyBot")).getAddressee()).contains("MyBot");
        assertThat(UpdateWrapper.wrap(Fixtures.messageUpdate(1, 1L, 1, "/order")).getAddressee()).isEmpty();
        assertThat(UpdateWrapper.wrap(Fixtures.messageUpdate(1, 1L, 1, "hello")).getAddressee()).isEmpty();
    }

    @Test
    void anUpdateWithoutAChatHasNoChatId() {
        assertThat(UpdateWrapper.wrap(Fixtures.inlineQueryUpdate(1, "milk")).getChatId()).isNull();
    }
}
