package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.SelfDeletingMessages;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.SentMessage;
import io.github.baevkir.sessionbot.TelegramCallException;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import io.github.baevkir.sessionbot.screen.Button;
import io.github.baevkir.sessionbot.screen.Media;
import io.github.baevkir.sessionbot.screen.Screen;
import io.github.baevkir.sessionbot.text.Text;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.telegram.telegrambots.meta.api.methods.ParseMode;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMediaGroup;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.send.SendPhoto;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.ephemeral.EphemeralMessageParameters;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.message.SendMessageResult;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.KeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.KeyboardRow;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import reactor.test.publisher.PublisherProbe;
import reactor.test.scheduler.VirtualTimeScheduler;

import java.io.Serializable;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TimedSelfDeletingMessagesTest {

    private static final Duration TTL = Duration.ofSeconds(5);

    private final Message sent = Fixtures.message(42, 500, "sent");
    private final InlineKeyboardButton buttonA = InlineKeyboardButton.builder().text("A").callbackData("a").build();
    /** Renders in the viewer's language, and in Ukrainian, the bot's, for no viewer. */
    private final ScreenRenderer renderer = new ScreenRenderer(Fixtures.labels(viewer -> viewer == null
        ? Locale.forLanguageTag("uk") : Locale.forLanguageTag(viewer.getLanguageCode())), type -> true);

    private MessageSender sender;
    private VirtualTimeScheduler scheduler;
    private DeletionTimers timers;
    private SelfDeletingMessages selfDeletingMessages;

    @BeforeEach
    void setUp() {
        sender = Mockito.mock(MessageSender.class);
        when(sender.send(any())).thenReturn(Mono.just(sent));
        when(sender.delete(anyString(), anyInt())).thenReturn(Mono.empty());
        scheduler = VirtualTimeScheduler.create();
        timers = new DeletionTimers(sender, scheduler);
        selfDeletingMessages =
            new TimedSelfDeletingMessages(sender, timers, Fixtures.labels(Locale.forLanguageTag("uk")), renderer);
    }

    @DisplayName("send emits the message and deletes it after the TTL, not before")
    @Test
    void sendEmitsTheMessageAndDeletesItAfterTheTtl() {
        StepVerifier.create(selfDeletingMessages.send(text(), TTL)).expectNext(sent).verifyComplete();

        scheduler.advanceTimeBy(Duration.ofSeconds(4));
        verify(sender, never()).delete(anyString(), anyInt());
        scheduler.advanceTimeBy(Duration.ofSeconds(1));
        verify(sender).delete("42", 500);
    }

    @DisplayName("a send that fails fails the Mono and schedules nothing")
    @Test
    void aFailedSendSchedulesNothing() {
        when(sender.send(any())).thenReturn(Mono.error(new TelegramCallException(null, "42", 400, "x", null, null)));

        StepVerifier.create(selfDeletingMessages.send(text(), TTL)).expectError(TelegramCallException.class).verify();

        assertThat(timers.pendingCount()).isZero();
    }

    @DisplayName("nothing is sent before subscription")
    @Test
    void nothingIsSentBeforeSubscription() {
        PublisherProbe<Message> probe = PublisherProbe.of(Mono.just(sent));
        when(sender.send(any())).thenReturn(probe.mono());

        selfDeletingMessages.send(text(), TTL);
        selfDeletingMessages.sendClosable(text(), TTL);

        probe.assertWasNotSubscribed();
    }

    @DisplayName("a TTL that is not positive is rejected at the call")
    @Test
    void aTtlThatIsNotPositiveIsRejected() {
        for (Duration ttl : Arrays.asList(null, Duration.ZERO, Duration.ofSeconds(-1))) {
            assertThatThrownBy(() -> selfDeletingMessages.send(text(), ttl))
                .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> selfDeletingMessages.sendClosable(text(), ttl))
                .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> selfDeletingMessages.send("42", Screen.of(Text.of("x")), null, ttl))
                .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @DisplayName("sendClosable adds the close row last, under a keyboard built with immutable lists")
    @Test
    void sendClosableAddsTheCloseRowLast() {
        var message = text();
        message.setReplyMarkup(InlineKeyboardMarkup.builder().keyboardRow(new InlineKeyboardRow(buttonA)).build());

        StepVerifier.create(selfDeletingMessages.sendClosable(message, TTL)).expectNext(sent).verifyComplete();

        var rows = keyboardSent().getKeyboard();
        assertThat(rows).hasSize(2);
        assertThat(rows.getFirst()).containsExactly(buttonA);
        assertThat(rows.getLast()).singleElement().satisfies(close -> {
            assertThat(close.getText()).isEqualTo("Закрити");
            assertThat(close.getCallbackData()).isEqualTo("sessionbot:close");
        });
    }

    @DisplayName("sendClosable gives a message without a keyboard only the close row")
    @Test
    void sendClosableWithoutMarkupGetsOnlyTheCloseRow() {
        StepVerifier.create(selfDeletingMessages.sendClosable(text(), TTL)).expectNext(sent).verifyComplete();

        assertThat(keyboardSent().getKeyboard()).containsExactly(selfDeletingMessages.closeRow());
    }

    @DisplayName("sendClosable twice on the same message adds one close row")
    @Test
    void sendClosableTwiceAddsOneCloseRow() {
        var message = text();

        StepVerifier.create(selfDeletingMessages.sendClosable(message, TTL)).expectNext(sent).verifyComplete();
        StepVerifier.create(selfDeletingMessages.sendClosable(message, TTL)).expectNext(sent).verifyComplete();

        long closeButtons = message.getReplyMarkup() instanceof InlineKeyboardMarkup keyboard
            ? keyboard.getKeyboard().stream().flatMap(List::stream)
                .filter(button -> DeletionTimers.CLOSE_DATA.equals(button.getCallbackData())).count()
            : 0;
        assertThat(closeButtons).isEqualTo(1);
    }

    @DisplayName("sendClosable fails on a message with a reply keyboard and sends nothing")
    @Test
    void sendClosableRejectsAReplyKeyboard() {
        var message = text();
        message.setReplyMarkup(ReplyKeyboardMarkup.builder()
            .keyboardRow(new KeyboardRow(List.of(new KeyboardButton("x")))).build());

        StepVerifier.create(selfDeletingMessages.sendClosable(message, TTL))
            .expectError(IllegalArgumentException.class).verify();

        verify(sender, never()).send(any());
    }

    @DisplayName("the close row is one button with the bot-wide caption and the reserved callback data")
    @Test
    void closeRowUsesTheBotWideCaption() {
        assertThat(selfDeletingMessages.closeRow()).singleElement().satisfies(close -> {
            assertThat(close.getText()).isEqualTo("Закрити");
            assertThat(close.getCallbackData()).isEqualTo(DeletionTimers.CLOSE_DATA);
        });
    }

    @DisplayName("a message only one member sees is deleted as an ephemeral one")
    @Test
    void aMessageForOneMemberIsDeletedAsAnEphemeralOne() {
        var ephemeral = Fixtures.ephemeralMessage(42, 9, Fixtures.user(8L, "member"));
        when(sender.send(any())).thenReturn(Mono.just(ephemeral));
        when(sender.delete(MessageRef.ephemeral("42", 8L, 9))).thenReturn(Mono.empty());

        StepVerifier.create(selfDeletingMessages.send(text(), TTL)).expectNext(ephemeral).verifyComplete();
        scheduler.advanceTimeBy(TTL);

        verify(sender).delete(MessageRef.ephemeral("42", 8L, 9));
    }

    @DisplayName("a callback-only send completes empty and schedules nothing")
    @Test
    void aCallbackOnlySendCompletesEmptyAndSchedulesNothing() {
        when(sender.sendWithResult(any())).thenReturn(Mono.just(SentMessage.of(SendMessageResult.callbackSuccess())));
        var reply = SendMessage.builder().chatId("42").text("hi")
            .ephemeralMessageParameters(EphemeralMessageParameters.builder().callbackQueryId("cb-1").build())
            .build();

        StepVerifier.create(selfDeletingMessages.send(reply, TTL)).verifyComplete();
        scheduler.advanceTimeBy(TTL);

        assertThat(timers.pendingCount()).isZero();
        verify(sender).sendWithResult(reply);
        verify(sender, never()).send(any());
        verify(sender, never()).delete(any(MessageRef.class));
    }

    @DisplayName("a screen is sent rendered and deletes itself after the TTL")
    @Test
    void aScreenIsSentRenderedAndDeletesItself() {
        var screen = Screen.of(Text.of("Card")).row(Button.data("Go", "/go"));

        StepVerifier.create(selfDeletingMessages.send("42", screen, null, TTL)).expectNext(sent).verifyComplete();

        var send = sentMessage();
        assertThat(send.getChatId()).isEqualTo("42");
        assertThat(send.getText()).isEqualTo("Card");
        assertThat(send.getParseMode()).isEqualTo(ParseMode.HTML);
        assertThat(send.getDisableNotification()).isNull();
        assertThat(keyboardSent().getKeyboard().getFirst().getFirst().getCallbackData()).isEqualTo("/go");
        scheduler.advanceTimeBy(TTL);
        verify(sender).delete("42", 500);
    }

    @DisplayName("a photo screen is sent as a photo and deletes itself after the TTL")
    @Test
    void aPhotoScreenDeletesItself() {
        StepVerifier.create(selfDeletingMessages.send("42", Screen.photo(Media.id("chart")), null, TTL))
            .expectNext(sent)
            .verifyComplete();

        var send = ArgumentCaptor.forClass(SendPhoto.class);
        verify(sender).send(send.capture());
        assertThat(send.getValue().getPhoto().getAttachName()).isEqualTo("chart");
        scheduler.advanceTimeBy(TTL);
        verify(sender).delete("42", 500);
    }

    @DisplayName("a caption or keyboard change is no message, so it cannot be sent")
    @Test
    void aCaptionScreenCannotBeSent() {
        StepVerifier.create(selfDeletingMessages.send("42", Screen.caption(Text.of("c")), null, TTL))
            .expectError(IllegalArgumentException.class)
            .verify();

        verify(sender, never()).send(any());
    }

    @DisplayName("an album is several messages, so it cannot be sent to delete itself")
    @Test
    void anAlbumCannotBeSent() {
        var album = Screen.album(Screen.photo(Media.id("a")), Screen.photo(Media.id("b")));

        StepVerifier.create(selfDeletingMessages.send("42", album, null, TTL))
            .expectErrorSatisfies(error -> assertThat(error).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("album"))
            .verify();

        verify(sender, never()).send(any());
        verify(sender, never()).sendMediaGroup(any());
    }

    @DisplayName("a silent screen is sent without a sound")
    @Test
    void aSilentScreenIsSentWithoutASound() {
        StepVerifier.create(selfDeletingMessages.send("42", Screen.of(Text.of("Card")).silent(), null, TTL))
            .expectNext(sent)
            .verifyComplete();

        assertThat(sentMessage().getDisableNotification()).isTrue();
    }

    @DisplayName("a screen is rendered in its viewer's language, its close button too")
    @Test
    void aScreenIsRenderedInItsViewersLanguage() {
        var viewer = User.builder().id(7L).firstName("Ann").isBot(false).languageCode("en").build();
        var screen = Screen.of(Text.of("Card")).row(Button.close());

        StepVerifier.create(selfDeletingMessages.send("42", screen, viewer, TTL)).expectNext(sent).verifyComplete();

        assertThat(keyboardSent().getKeyboard().getFirst()).singleElement().satisfies(close -> {
            assertThat(close.getText()).isEqualTo("Close");
            assertThat(close.getCallbackData()).isEqualTo("sessionbot:close");
        });
    }

    @DisplayName("a screen that does not render fails the Mono and sends nothing")
    @Test
    void aBadScreenFailsTheMono() {
        StepVerifier.create(selfDeletingMessages.send("42", Screen.of(Text.of()), null, TTL))
            .expectError(IllegalArgumentException.class)
            .verify();

        verify(sender, never()).send(any());
    }

    @DisplayName("a screen's send is cold: nothing is sent until it is subscribed")
    @Test
    void aScreensSendIsCold() {
        selfDeletingMessages.send("42", Screen.of(Text.of("Card")), null, TTL);

        verify(sender, never()).send(any());
    }

    @DisplayName("a custom SelfDeletingMessages that does not send screens says so")
    @Test
    void aCustomSelfDeletingMessagesDoesNotSendScreens() {
        SelfDeletingMessages custom = new SelfDeletingMessages() {
            @Override
            public Mono<Message> send(PartialBotApiMethod<Message> method, Duration ttl) {
                return Mono.empty();
            }

            @Override
            public Mono<Message> sendClosable(SendMessage message, Duration ttl) {
                return Mono.empty();
            }

            @Override
            public InlineKeyboardRow closeRow() {
                return new InlineKeyboardRow();
            }
        };

        StepVerifier.create(custom.send("42", Screen.of(Text.of("Card")), null, TTL))
            .expectError(UnsupportedOperationException.class)
            .verify();
    }

    @DisplayName("a MessageSender with only the old methods still deletes a chat message")
    @Test
    void aSenderWithOnlyTheOldMethodsStillDeletesAChatMessage() {
        var oldSender = new OldSender(Fixtures.message(Fixtures.CHAT_ID, 5, "sent"));
        var oldTimers = new DeletionTimers(oldSender, scheduler);
        var messages = new TimedSelfDeletingMessages(oldSender, oldTimers, Fixtures.labels(Locale.ENGLISH), renderer);

        StepVerifier.create(messages.send(text(), TTL)).expectNextCount(1).verifyComplete();
        scheduler.advanceTimeBy(TTL);

        assertThat(oldSender.deletes).containsExactly(Fixtures.CHAT_ID + " 5");
    }

    private static SendMessage text() {
        return SendMessage.builder().chatId("42").text("hi").build();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private SendMessage sentMessage() {
        var sends = ArgumentCaptor.forClass(SendMessage.class);
        verify(sender).send(sends.capture());
        return sends.getValue();
    }

    private InlineKeyboardMarkup keyboardSent() {
        ArgumentCaptor<PartialBotApiMethod> sends = ArgumentCaptor.forClass(PartialBotApiMethod.class);
        verify(sender, Mockito.atLeastOnce()).send(sends.capture());
        return (InlineKeyboardMarkup) ((SendMessage) sends.getValue()).getReplyMarkup();
    }

    /** Implements only the methods MessageSender had before the ref-based ones, and records the deletes. */
    private static final class OldSender implements MessageSender {

        private final List<String> deletes = new ArrayList<>();
        private final Message sentMessage;

        private OldSender(Message sentMessage) {
            this.sentMessage = sentMessage;
        }

        @Override
        public Mono<Message> send(PartialBotApiMethod<Message> method) {
            return Mono.just(sentMessage);
        }

        @Override
        public Mono<List<Message>> sendMediaGroup(SendMediaGroup group) {
            return Mono.empty();
        }

        @Override
        public Mono<Void> edit(PartialBotApiMethod<? extends Serializable> edit) {
            return Mono.empty();
        }

        @Override
        public Mono<Void> delete(String chatId, Integer messageId) {
            deletes.add(chatId + " " + messageId);
            return Mono.empty();
        }

        @Override
        public Mono<Void> delete(String chatId, Collection<Integer> messageIds) {
            return Mono.empty();
        }

        @Override
        public <T extends Serializable> Mono<T> execute(PartialBotApiMethod<T> method) {
            return Mono.empty();
        }
    }
}
