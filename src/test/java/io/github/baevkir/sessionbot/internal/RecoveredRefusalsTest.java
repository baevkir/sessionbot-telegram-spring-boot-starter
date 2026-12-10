package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageExecutor;
import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import io.github.baevkir.sessionbot.i18n.BotLabels;
import io.github.baevkir.sessionbot.screen.Response;
import io.github.baevkir.sessionbot.screen.Screen;
import io.github.baevkir.sessionbot.testing.TelegramResponses;
import io.github.baevkir.sessionbot.text.Text;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageCaption;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.baevkir.sessionbot.fixtures.Fixtures.CHAT_ID;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.GROUP_ID;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.alice;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.groupEphemeralCommandUpdate;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.wrap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** A refusal the starter recovers from is no warning; one it does not recover from is warned once. */
@ExtendWith(OutputCaptureExtension.class)
class RecoveredRefusalsTest {

    private static final String CHAT = String.valueOf(CHAT_ID);
    private static final String TOO_OLD = "Bad Request: message can't be deleted for everyone";

    private final MessageExecutor executor = mock(MessageExecutor.class);
    private final MessageSender sender = new ExecutorMessageSender(executor, false);
    private final BotLabels labels = Fixtures.labels(Locale.ENGLISH);
    private final ScreenRenderer renderer = new ScreenRenderer(labels, type -> true);
    private final MessageScreenSender screens = new MessageScreenSender(sender, renderer);
    private final Screen screen = Screen.of(Text.of("Card"));
    private final MessageRef card = MessageRef.chat(CHAT, 5);

    @DisplayName("a card of another kind is replaced without a warning")
    @Test
    void aCardOfAnotherKindIsReplacedWithoutAWarning(CapturedOutput output) throws Exception {
        telegramAnswers(method -> {
            if (method instanceof EditMessageText) {
                throw TelegramResponses.kindMismatch();
            }
            return method instanceof SendMessage ? Fixtures.message(CHAT_ID, 6, "Card") : Boolean.TRUE;
        });

        StepVerifier.create(screens.show(card, screen, null)).expectNext(MessageRef.chat(CHAT, 6)).verifyComplete();

        verify(executor).executeOrThrow(any(DeleteMessage.class));
        assertThat(warnings(output)).isEmpty();
    }

    @DisplayName("a card gone from the chat gets a new message without a warning")
    @Test
    void aGoneCardGetsANewMessageWithoutAWarning(CapturedOutput output) throws Exception {
        telegramAnswers(method -> {
            if (method instanceof EditMessageText) {
                throw TelegramResponses.messageGone();
            }
            return Fixtures.message(CHAT_ID, 6, "Card");
        });

        StepVerifier.create(screens.show(card, screen, null)).expectNext(MessageRef.chat(CHAT, 6)).verifyComplete();

        assertThat(warnings(output)).isEmpty();
    }

    @DisplayName("a card edit refused with nothing to recover is warned once")
    @Test
    void aRefusedCardEditWithNothingToRecoverIsWarnedOnce(CapturedOutput output) throws Exception {
        telegramAnswers(method -> {
            throw TelegramResponses.messageGone();
        });

        StepVerifier.create(screens.show(card, Screen.caption(Text.of("Stale")), null))
            .expectError(MessageUnavailableException.class)
            .verify();

        verify(executor).executeOrThrow(any(EditMessageCaption.class));
        assertThat(warnings(output)).singleElement().asString().contains("editmessagecaption failed in chat");
    }

    @DisplayName("a private reply Telegram refuses is sent standalone without a warning")
    @Test
    void aRefusedPrivateReplyIsSentStandaloneWithoutAWarning(CapturedOutput output) throws Exception {
        var sends = new AtomicInteger();
        telegramAnswers(method -> {
            if (sends.getAndIncrement() == 0) {
                throw TelegramResponses.refused(400, "Bad Request: message to be replied not found");
            }
            return Fixtures.groupEphemeralMessage(901, Fixtures.bot(), alice(), "Card");
        });

        StepVerifier.create(screens.sendEphemeral(askedInPrivate(), screen))
            .expectNext(MessageRef.ephemeral(String.valueOf(GROUP_ID), 7L, 901))
            .verifyComplete();

        assertThat(sends).hasValue(2);
        assertThat(warnings(output)).isEmpty();
    }

    @DisplayName("a private screen Telegram refuses standalone too is warned once")
    @Test
    void aPrivateScreenRefusedStandaloneTooIsWarnedOnce(CapturedOutput output) throws Exception {
        telegramAnswers(method -> {
            throw TelegramResponses.refused(400, "Bad Request: BOT_NOT_ADMIN");
        });

        StepVerifier.create(screens.sendEphemeral(askedInPrivate(), screen)).verifyComplete();

        assertThat(warnings(output)).singleElement().asString().contains("was not sent only to its member");
    }

    @DisplayName("a replaced card too old to delete keeps no keyboard, without a warning")
    @Test
    void aReplacedCardTooOldToDeleteLeavesNoWarning(CapturedOutput output) throws Exception {
        telegramAnswers(method -> {
            if (method instanceof EditMessageText) {
                throw TelegramResponses.kindMismatch();
            }
            if (method instanceof DeleteMessage) {
                throw TelegramResponses.refused(400, TOO_OLD);
            }
            return method instanceof SendMessage ? Fixtures.message(CHAT_ID, 6, "Card") : Boolean.TRUE;
        });

        StepVerifier.create(screens.show(card, screen, null)).expectNext(MessageRef.chat(CHAT, 6)).verifyComplete();

        verify(executor).executeOrThrow(any(EditMessageReplyMarkup.class));
        assertThat(warnings(output)).isEmpty();
    }

    @DisplayName("a deleted card too old to delete loses its keyboard without a warning")
    @Test
    void aDeletedCardTooOldToDeleteLosesItsKeyboardWithoutAWarning(CapturedOutput output) throws Exception {
        telegramAnswers(method -> {
            if (method instanceof DeleteMessage) {
                throw TelegramResponses.refused(400, TOO_OLD);
            }
            return Boolean.TRUE;
        });
        var responses = new ResponseExecutor(renderer, screens, sender, labels);

        StepVerifier.create(responses.execute(Response.deleteCard(),
            ConversationState.forCommand(Fixtures.buttonCommandWrapper("/x")))).verifyComplete();

        verify(executor).executeOrThrow(any(EditMessageReplyMarkup.class));
        assertThat(warnings(output)).isEmpty();
    }

    @DisplayName("a closed message too old to delete loses its close button without a warning")
    @Test
    void aClosedMessageTooOldToDeleteLosesItsCloseButtonWithoutAWarning(CapturedOutput output) throws Exception {
        telegramAnswers(method -> {
            if (method instanceof DeleteMessage) {
                throw TelegramResponses.refused(400, TOO_OLD);
            }
            return Boolean.TRUE;
        });
        var close = InlineKeyboardButton.builder().text("Close").callbackData(DeletionTimers.CLOSE_DATA).build();
        var keyboard = InlineKeyboardMarkup.builder().keyboardRow(new InlineKeyboardRow(close)).build();

        StepVerifier.create(new DeletionTimers(sender, Schedulers.immediate()).close(card, keyboard))
            .verifyComplete();

        verify(executor).executeOrThrow(any(EditMessageReplyMarkup.class));
        assertThat(warnings(output)).isEmpty();
    }

    private void telegramAnswers(Telegram telegram) throws TelegramApiException {
        doAnswer(invocation -> telegram.answer(invocation.getArgument(0))).when(executor).executeOrThrow(any());
    }

    private static List<String> warnings(CapturedOutput output) {
        return Arrays.stream(output.getOut().split("\n")).filter(line -> line.contains(" WARN ")).toList();
    }

    private static ConversationState askedInPrivate() {
        return ConversationState.forCommand(wrap(groupEphemeralCommandUpdate(1, 7001, alice(), "/x")));
    }

    /** What Telegram answers a call: a result, or a refusal it throws. */
    @FunctionalInterface
    private interface Telegram {
        Object answer(PartialBotApiMethod<?> method) throws TelegramApiException;
    }
}
