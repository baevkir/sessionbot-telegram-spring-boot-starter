package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.SelfDeletingMessages;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.TelegramCallException;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.message.Message;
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

import java.time.Duration;
import java.util.Arrays;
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
            new TimedSelfDeletingMessages(sender, timers, Fixtures.labels(Locale.forLanguageTag("uk")));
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

    private static SendMessage text() {
        return SendMessage.builder().chatId("42").text("hi").build();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private InlineKeyboardMarkup keyboardSent() {
        ArgumentCaptor<PartialBotApiMethod> sends = ArgumentCaptor.forClass(PartialBotApiMethod.class);
        verify(sender, Mockito.atLeastOnce()).send(sends.capture());
        return (InlineKeyboardMarkup) ((SendMessage) sends.getValue()).getReplyMarkup();
    }
}
