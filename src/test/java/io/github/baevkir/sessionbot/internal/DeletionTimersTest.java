package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.ChatUnavailableException;
import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import io.github.baevkir.sessionbot.TelegramCallException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditEphemeralMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import reactor.test.scheduler.VirtualTimeScheduler;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DeletionTimersTest {

    private final InlineKeyboardButton close = button("Close", DeletionTimers.CLOSE_DATA);
    private final InlineKeyboardButton buttonA = button("A", "a");
    private final InlineKeyboardButton buttonB = button("B", "b");
    private final InlineKeyboardButton buttonC = button("C", "c");
    private final InlineKeyboardButton site = InlineKeyboardButton.builder().text("Site").url("https://example.org").build();

    private MessageSender sender;
    private VirtualTimeScheduler scheduler;
    private DeletionTimers timers;

    @BeforeEach
    void setUp() {
        sender = Mockito.mock(MessageSender.class);
        when(sender.delete(anyString(), anyInt())).thenReturn(Mono.empty());
        when(sender.edit(any())).thenReturn(Mono.empty());
        scheduler = VirtualTimeScheduler.create();
        timers = new DeletionTimers(sender, scheduler);
    }

    @DisplayName("a scheduled message is deleted after its TTL, not before, and leaves no entry")
    @Test
    void deletesAfterTheTtlNotBefore() {
        timers.schedule(MessageRef.chat("42", 7), Duration.ofSeconds(5));

        scheduler.advanceTimeBy(Duration.ofSeconds(4));
        verify(sender, never()).delete("42", 7);

        scheduler.advanceTimeBy(Duration.ofSeconds(1));
        verify(sender, times(1)).delete("42", 7);
        assertThat(timers.pendingCount()).isZero();
    }

    @DisplayName("a cancelled delete never runs and leaves no entry")
    @Test
    void cancelPreventsTheDelete() {
        timers.schedule(MessageRef.chat("42", 7), Duration.ofSeconds(5));

        timers.cancel(MessageRef.chat("42", 7));
        scheduler.advanceTimeBy(Duration.ofMinutes(1));

        verifyNoInteractions(sender);
        assertThat(timers.pendingCount()).isZero();
    }

    @DisplayName("a zero TTL deletes at once and leaves no entry")
    @Test
    void aZeroTtlLeavesNoEntry() {
        timers.schedule(MessageRef.chat("42", 7), Duration.ZERO);
        scheduler.advanceTime();

        verify(sender, times(1)).delete("42", 7);
        assertThat(timers.pendingCount()).isZero();
    }

    @DisplayName("a zero TTL whose delete is still in flight leaves no entry")
    @Test
    void anAsynchronousDeleteWithAZeroTtlLeavesNoEntry() {
        when(sender.delete("42", 7)).thenReturn(Mono.never());

        timers.schedule(MessageRef.chat("42", 7), Duration.ZERO);
        scheduler.advanceTime();

        verify(sender).delete("42", 7);
        assertThat(timers.pendingCount()).isZero();
    }

    @DisplayName("scheduling the same message again replaces its earlier delete")
    @Test
    void schedulingTheSameMessageAgainReplacesTheEarlierDelete() {
        timers.schedule(MessageRef.chat("42", 7), Duration.ofSeconds(5));
        timers.schedule(MessageRef.chat("42", 7), Duration.ofSeconds(10));

        scheduler.advanceTimeBy(Duration.ofSeconds(5));
        verify(sender, never()).delete("42", 7);
        scheduler.advanceTimeBy(Duration.ofSeconds(5));
        verify(sender, times(1)).delete("42", 7);
        assertThat(timers.pendingCount()).isZero();
    }

    @DisplayName("a delete that fails is completed quietly")
    @Test
    void aFailedDeleteIsCompletedQuietly() {
        when(sender.delete("42", 7))
            .thenReturn(Mono.error(new TelegramCallException(null, "42", 400, "x", null, null)));

        timers.schedule(MessageRef.chat("42", 7), Duration.ofSeconds(5));
        scheduler.advanceTimeBy(Duration.ofSeconds(5));

        verify(sender).delete("42", 7);
        assertThat(timers.pendingCount()).isZero();
    }

    @DisplayName("shutdown disposes every pending delete")
    @Test
    void shutdownDisposesEveryPendingDelete() {
        timers.schedule(MessageRef.chat("42", 7), Duration.ofSeconds(5));
        timers.schedule(MessageRef.chat("42", 8), Duration.ofSeconds(5));

        timers.shutdown();
        scheduler.advanceTimeBy(Duration.ofHours(1));

        verifyNoInteractions(sender);
        assertThat(timers.pendingCount()).isZero();
    }

    @DisplayName("closing deletes the message and cancels its pending delete")
    @Test
    void closeDeletesAndCancels() {
        timers.schedule(MessageRef.chat("42", 7), Duration.ofSeconds(5));

        StepVerifier.create(timers.close(MessageRef.chat("42", 7), null)).verifyComplete();
        scheduler.advanceTimeBy(Duration.ofSeconds(10));

        verify(sender, times(1)).delete("42", 7);
        verify(sender, never()).edit(any());
    }

    @DisplayName("closing a message that is already gone makes no edit")
    @Test
    void closeOfAGoneMessageMakesNoEdit() {
        StepVerifier.create(timers.close(MessageRef.chat("42", 7), keyboard(new InlineKeyboardRow(close))))
            .verifyComplete();

        verify(sender, never()).edit(any());
    }

    @DisplayName("a close Telegram refuses drops only the close button and the rows it leaves empty")
    @Test
    void aRefusedCloseDropsOnlyTheCloseButton() {
        refuseTheDelete();
        var keyboard = keyboard(
            new InlineKeyboardRow(buttonA, buttonB),
            new InlineKeyboardRow(close),
            new InlineKeyboardRow(buttonC, close, site));

        StepVerifier.create(timers.close(MessageRef.chat("42", 7), keyboard)).verifyComplete();

        var edit = editSent();
        assertThat(edit.getChatId()).isEqualTo("42");
        assertThat(edit.getMessageId()).isEqualTo(7);
        assertThat(edit.getReplyMarkup().getKeyboard())
            .containsExactly(new InlineKeyboardRow(buttonA, buttonB), new InlineKeyboardRow(buttonC, site));
    }

    @DisplayName("a close Telegram refuses on a keyboard of only the close button removes the keyboard")
    @Test
    void aRefusedCloseWithOnlyTheCloseButtonRemovesTheKeyboard() {
        refuseTheDelete();

        StepVerifier.create(timers.close(MessageRef.chat("42", 7), keyboard(new InlineKeyboardRow(close))))
            .verifyComplete();

        assertThat(editSent().getReplyMarkup()).isNull();
    }

    @DisplayName("a close Telegram refuses with an unknown keyboard makes no edit, since nothing proves a close button")
    @Test
    void aRefusedCloseWithAnUnknownKeyboardMakesNoEdit() {
        refuseTheDelete();

        StepVerifier.create(timers.close(MessageRef.chat("42", 7), null)).verifyComplete();

        verify(sender, never()).edit(any());
    }

    @DisplayName("any other failure of the delete makes no edit")
    @Test
    void anyOtherFailureMakesNoEdit() {
        when(sender.delete("42", 7)).thenReturn(
            Mono.error(new ChatUnavailableException(null, "42", 403, "Forbidden: bot was blocked by the user", null, null)));

        StepVerifier.create(timers.close(MessageRef.chat("42", 7), keyboard(new InlineKeyboardRow(close))))
            .verifyComplete();

        verify(sender, never()).edit(any());
    }

    @DisplayName("nothing is scheduled after shutdown")
    @Test
    void nothingIsScheduledAfterShutdown() {
        timers.shutdown();
        timers.schedule(MessageRef.chat("42", 7), Duration.ofSeconds(5));

        scheduler.advanceTimeBy(Duration.ofSeconds(5));

        verify(sender, never()).delete("42", 7);
        assertThat(timers.pendingCount()).isZero();
    }

    @DisplayName("an ephemeral message is deleted with its own method")
    @Test
    void anEphemeralMessageIsDeletedWithItsOwnRef() {
        var ref = MessageRef.ephemeral("42", 8L, 9);
        when(sender.delete(ref)).thenReturn(Mono.empty());

        timers.schedule(ref, Duration.ofSeconds(5));
        scheduler.advanceTimeBy(Duration.ofSeconds(5));

        verify(sender).delete(ref);
        assertThat(timers.pendingCount()).isZero();
    }

    @DisplayName("a close Telegram refuses on an ephemeral message drops the close button with the ephemeral edit")
    @Test
    void aRefusedCloseOfAnEphemeralMessageDropsTheCloseButtonWithItsOwnMethod() {
        var ref = MessageRef.ephemeral("42", 8L, 9);
        when(sender.delete(ref)).thenReturn(Mono.error(
            new MessageUnavailableException(null, "42", 400, "Bad Request: message can't be deleted", null, null)));

        StepVerifier.create(timers.close(ref, keyboard(new InlineKeyboardRow(buttonA), new InlineKeyboardRow(close))))
            .verifyComplete();

        var edit = ArgumentCaptor.forClass(EditEphemeralMessageReplyMarkup.class);
        verify(sender).edit(edit.capture());
        assertThat(edit.getValue().getReceiverUserId()).isEqualTo(8L);
        assertThat(edit.getValue().getEphemeralMessageId()).isEqualTo(9);
        assertThat(edit.getValue().getReplyMarkup().getKeyboard()).containsExactly(new InlineKeyboardRow(buttonA));
    }

    @DisplayName("a business message is deleted through its ref, not as a plain chat message")
    @Test
    void aBusinessMessageIsDeletedThroughItsRef() {
        var ref = new MessageRef.Chat("42", 7, "bc-1");
        when(sender.delete(ref)).thenReturn(Mono.empty());

        timers.schedule(ref, Duration.ofSeconds(5));
        scheduler.advanceTimeBy(Duration.ofSeconds(5));

        verify(sender).delete(ref);
        verify(sender, never()).delete(anyString(), anyInt());
    }

    private void refuseTheDelete() {
        when(sender.delete("42", 7)).thenReturn(
            Mono.error(new MessageUnavailableException(null, "42", 400, "Bad Request: message can't be deleted", null, null)));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private EditMessageReplyMarkup editSent() {
        ArgumentCaptor<PartialBotApiMethod> edits = ArgumentCaptor.forClass(PartialBotApiMethod.class);
        verify(sender).edit(edits.capture());
        return (EditMessageReplyMarkup) edits.getValue();
    }

    private static InlineKeyboardMarkup keyboard(InlineKeyboardRow... rows) {
        return InlineKeyboardMarkup.builder().keyboard(List.of(rows)).build();
    }

    private static InlineKeyboardButton button(String text, String data) {
        return InlineKeyboardButton.builder().text(text).callbackData(data).build();
    }
}
