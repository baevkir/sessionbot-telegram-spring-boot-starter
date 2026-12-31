package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.UpdateWrapper;
import io.github.baevkir.sessionbot.annotation.OnCommand;
import io.github.baevkir.sessionbot.error.BotAuthErrorHandler;
import io.github.baevkir.sessionbot.error.BotCommandErrorHandler;
import io.github.baevkir.sessionbot.error.ErrorHandler;
import io.github.baevkir.sessionbot.fixtures.AdjustableClock;
import io.github.baevkir.sessionbot.fixtures.FixtureCommandConfig;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import io.github.baevkir.sessionbot.handler.TextHandler;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.botapimethods.BotApiMethod;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendChatAction;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ForceReplyKeyboard;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.generics.TelegramClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.Serializable;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.baevkir.sessionbot.fixtures.Fixtures.alice;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.bob;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.groupMessageUpdate;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.groupReplyUpdate;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.groupTapUpdate;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.wrap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;

/** A card form in a group, where a field's text prompt is a {@code ForceReply} one. */
class CardFormsGroupTest {

    private static final String CARD = "send: New task / Title: — / Who: Me / Every: — / Due: 25 Dec / Notify: Yes"
        + " [keyboard]";
    private static final String TITLE = "send: Please provide the field 'Title'. [reply]";

    private final AdjustableClock clock = new AdjustableClock(Instant.parse("2026-12-25T10:00:00Z"));
    private final AtomicInteger nextMessageId = new AtomicInteger(500);
    private final List<PartialBotApiMethod<?>> calls = Collections.synchronizedList(new ArrayList<>());
    private AnnotationConfigApplicationContext springContext;
    private TelegramClient telegramClient;
    private List<TextHandler> textHandlers = List.of();

    @BeforeEach
    void setUp() throws Exception {
        springContext = new AnnotationConfigApplicationContext();
        springContext.register(FixtureCommandConfig.class);
        springContext.registerBean(Clock.class,
            () -> Clock.fixed(Instant.parse("2026-12-25T10:00:00Z"), ZoneOffset.UTC));
        springContext.registerBean(CardFormsTest.Today.class, CardFormsTest.Today::new);
        springContext.refresh();
        telegramClient = Mockito.mock(TelegramClient.class);
        Mockito.when(telegramClient.execute(any(BotApiMethod.class)))
            .thenAnswer(invocation -> answer(invocation.getArgument(0)));
    }

    @AfterEach
    void tearDown() {
        springContext.close();
    }

    @Test
    void aTextPromptInAGroupCarriesASelectiveForceReply() {
        assertThat(run(wrap(groupMessageUpdate(1, 100, alice(), "/add")),
            wrap(groupTapUpdate(2, 500, alice(), "#at:0&form"))))
            .containsExactly(CARD, TITLE, "delete 500", "delete 501");
        var prompt = (SendMessage) calls.stream()
            .filter(call -> call instanceof SendMessage send && send.getText().startsWith("Please provide"))
            .findFirst()
            .orElseThrow();
        assertThat(prompt.getReplyMarkup()).isInstanceOfSatisfying(ForceReplyKeyboard.class,
            forceReply -> assertThat(forceReply.getSelective()).isTrue());
    }

    @Test
    void aMembersReplyToThePromptFillsTheField() {
        assertThat(run(wrap(groupMessageUpdate(1, 100, alice(), "/add")),
            wrap(groupTapUpdate(2, 500, alice(), "#at:0&form")),
            wrap(groupReplyUpdate(3, 101, alice(), "Milk", 501))))
            .containsExactly(CARD, TITLE,
                "edit 500: New task / Title: Milk / Who: Me / Every: — / Due: 25 Dec / Notify: Yes", "delete 501",
                "delete 500");
    }

    @Test
    void aReplyToTheCardNoFieldTakesGoesToTheHandlers() {
        textHandlers = List.of((context, text) -> Mono.just(
            SendMessage.builder().chatId(context.getChatId()).text("echo " + text).build()));

        assertThat(run(wrap(groupMessageUpdate(1, 100, alice(), "/add?Milk")),
            wrap(groupReplyUpdate(2, 101, alice(), "hello", 500))))
            // the card stays open until the stream ends, which deletes it
            .containsExactly(CARD.replace("Title: —", "Title: Milk"), "send: echo hello", "delete 500");
    }

    @Test
    void aCardInAGroupIsTheMembersOwn() {
        assertThat(run(wrap(groupMessageUpdate(1, 100, alice(), "/add?Milk")),
            wrap(groupTapUpdate(2, 500, bob(), "dad#at:1&form")),
            wrap(groupTapUpdate(3, 500, alice(), "#form:save"))))
            .containsExactly(CARD.replace("Title: —", "Title: Milk"),
                "send: saved NewTask[title=Milk, assignee=me, days=null, due=2026-12-25, remind=true]", "delete 500");
        assertThat(tapAnswers()).containsExactly("This question is for another member", null);
    }

    @Test
    void aFormsTapNobodyOwnsInAGroupIsExpired() {
        assertThat(run(wrap(groupTapUpdate(1, 500, alice(), "dad#at:1&form")))).containsExactly("keyboard 500");
        assertThat(tapAnswers()).containsExactly("This form has expired, start again");
    }

    @Test
    void aSecondSaveInAGroupIsExpired() {
        assertThat(run(wrap(groupMessageUpdate(1, 100, alice(), "/add?Milk")),
            wrap(groupTapUpdate(2, 500, alice(), "#form:save")),
            wrap(groupTapUpdate(3, 500, alice(), "#form:save"))))
            .containsExactly(CARD.replace("Title: —", "Title: Milk"),
                "send: saved NewTask[title=Milk, assignee=me, days=null, due=2026-12-25, remind=true]", "delete 500",
                "keyboard 500");
        assertThat(tapAnswers()).containsExactly(null, "This form has expired, start again");
    }

    /** The texts the taps were answered with, {@code null} for an answer without one. */
    private List<String> tapAnswers() {
        synchronized (calls) {
            return calls.stream()
                .filter(AnswerCallbackQuery.class::isInstance)
                .map(call -> ((AnswerCallbackQuery) call).getText())
                .toList();
        }
    }

    /**
     * Runs the updates as the group's stream and describes the calls Telegram got, but typing and tap answers; the
     * stream then ends, which deletes the open conversation's prompts.
     */
    private List<String> run(UpdateWrapper... updates) {
        handler().handleUpdates(Flux.just(updates)).collectList().block(Duration.ofSeconds(5));
        synchronized (calls) {
            return calls.stream().map(CardFormsGroupTest::describe).filter(Objects::nonNull).toList();
        }
    }

    private TelegramUpdateHandler handler() {
        var labels = Fixtures.labels(Locale.ENGLISH);
        var bean = new CardFormsTest.TaskCommands();
        var methods = Arrays.stream(bean.getClass().getMethods())
            .filter(method -> method.isAnnotationPresent(OnCommand.class)
                && method.getAnnotation(OnCommand.class).value().equals("add"))
            .toList();
        List<RegisteredCommand> commands = List.of(new MethodCommand(bean, "add", methods, springContext, true));
        var commandsFactory = new CommandsFactory(new HelpCommand(commands, labels), commands);
        commandsFactory.start();
        var errorHandlerFactory = new ErrorHandlerFactory(List.<ErrorHandler<?>>of(
            new BotCommandErrorHandler(labels), new BotAuthErrorHandler(labels)));
        errorHandlerFactory.init();
        var executor = new TelegramClientMessageExecutor(telegramClient, errorHandlerFactory);
        return new TelegramUpdateHandler(commandsFactory, context -> Mono.just(true), executor,
            List.of(), List.of(), textHandlers, List.of(), List.of(),
            new HelpGuardDeniedHandler(commandsFactory.getHelpCommand()), Fixtures.BOT_USERNAME, List.of(), List.of(),
            new DeletionTimers(new ExecutorMessageSender(executor), Schedulers.parallel()),
            new CallbackAnswers(executor, Duration.ofSeconds(3), Schedulers.parallel()),
            List.of(), List.of(), labels, Duration.ofMinutes(30), clock);
    }

    /** Telegram's answer: a sent or edited message carrying its inline keyboard, {@code true} for anything else. */
    private Serializable answer(BotApiMethod<?> method) {
        calls.add(method);
        if (method instanceof SendMessage send) {
            var message = Fixtures.groupMessage(nextMessageId.getAndIncrement(), Fixtures.bot(), send.getText());
            if (send.getReplyMarkup() instanceof InlineKeyboardMarkup keyboard) {
                message.setReplyMarkup(keyboard);
            }
            return message;
        }
        if (method instanceof EditMessageText edit) {
            var message = Fixtures.groupMessage(edit.getMessageId(), Fixtures.bot(), edit.getText());
            message.setReplyMarkup(edit.getReplyMarkup());
            return message;
        }
        return Boolean.TRUE;
    }

    private static String describe(PartialBotApiMethod<?> call) {
        return switch (call) {
            case SendMessage send -> "send: " + send.getText().replace("\n", " / ") + switch (send.getReplyMarkup()) {
                case ForceReplyKeyboard ignored -> " [reply]";
                case InlineKeyboardMarkup ignored -> " [keyboard]";
                case null, default -> "";
            };
            case EditMessageText edit -> "edit " + edit.getMessageId() + ": " + edit.getText().replace("\n", " / ");
            case DeleteMessage delete -> "delete " + delete.getMessageId();
            case EditMessageReplyMarkup edit -> "keyboard " + edit.getMessageId();
            case AnswerCallbackQuery ignored -> null;
            case SendChatAction ignored -> null;
            default -> call.getClass().getSimpleName();
        };
    }
}
