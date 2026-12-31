package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.UpdateWrapper;
import io.github.baevkir.sessionbot.annotation.OnCommand;
import io.github.baevkir.sessionbot.error.BotAuthErrorHandler;
import io.github.baevkir.sessionbot.error.BotCommandErrorHandler;
import io.github.baevkir.sessionbot.error.ErrorHandler;
import io.github.baevkir.sessionbot.fixtures.FixtureCommandConfig;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import io.github.baevkir.sessionbot.guard.CommandGuard;
import io.github.baevkir.sessionbot.guard.GuardContext;
import io.github.baevkir.sessionbot.guard.Guarded;
import io.github.baevkir.sessionbot.handler.TextHandler;
import io.github.baevkir.sessionbot.handler.UpdateHandler;
import io.github.baevkir.sessionbot.i18n.BotLabels;
import io.github.baevkir.sessionbot.screen.Response;
import io.github.baevkir.sessionbot.screen.Screen;
import io.github.baevkir.sessionbot.text.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.reactivestreams.Publisher;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.botapimethods.BotApiMethod;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendChatAction;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.Update;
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
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.baevkir.sessionbot.internal.CardFormsTest.CARD;
import static io.github.baevkir.sessionbot.internal.CardFormsTest.tap;
import static io.github.baevkir.sessionbot.internal.CardFormsTest.typed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** {@code Response.start} from a bare handler, through {@link TelegramUpdateHandler} in a private chat. */
@ExtendWith(OutputCaptureExtension.class)
class ResponseStartTest {

    private final AtomicInteger nextMessageId = new AtomicInteger(1001);
    private final List<PartialBotApiMethod<?>> calls = Collections.synchronizedList(new ArrayList<>());
    private AnnotationConfigApplicationContext springContext;
    private TelegramClient telegramClient;
    private ErrorHandlerFactory errorHandlerFactory;
    private TextHandler textHandler = (context, text) -> Mono.just(Response.start("add", Map.of("title", text)));
    private Object taskCommands = new CardFormsTest.TaskCommands();
    private List<UpdateHandler> updateHandlers = List.of();

    @BeforeEach
    void setUp() throws Exception {
        springContext = new AnnotationConfigApplicationContext();
        springContext.register(FixtureCommandConfig.class);
        springContext.registerBean(Clock.class,
            () -> Clock.fixed(Instant.parse("2026-12-25T10:00:00Z"), ZoneOffset.UTC));
        springContext.registerBean(CardFormsTest.Today.class, CardFormsTest.Today::new);
        springContext.registerBean(Denied.class, Denied::new);
        telegramClient = mock(TelegramClient.class);
        when(telegramClient.execute(any(BotApiMethod.class)))
            .thenAnswer(invocation -> answer(invocation.getArgument(0)));
        springContext.registerBean(ResponseExecutor.class, () -> {
            var labels = springContext.getBean(BotLabels.class);
            var renderer = new ScreenRenderer(labels, type -> true);
            var sender = new ExecutorMessageSender(new TelegramClientMessageExecutor(telegramClient, errorHandlers()));
            return new ResponseExecutor(renderer, new MessageScreenSender(sender, renderer), sender, labels);
        });
        springContext.refresh();
    }

    @AfterEach
    void tearDown() {
        springContext.close();
    }

    @Test
    void aHandlerOpensACommandWithAnswers() {
        var card = CARD.replace("Title: —", "Title: Milk");

        assertThat(run(typed(1, "Milk"), tap(2, 1001, "dad#at:1&form")))
            .containsExactly("send: " + card, "edit 1001: " + card.replace("Who: Me", "Who: Dad")
                .replace("✓ Me=me#at:1&form, Dad=dad#at:1&form", "Me=me#at:1&form, ✓ Dad=dad#at:1&form"));
    }

    @Test
    void startRunsAfterTheResponsesOtherSteps() {
        textHandler = (context, text) -> Mono.just(Response.start("add", Map.of("title", text))
            .then(Response.send(Screen.of(Text.of("Got it")))));

        assertThat(run(typed(1, "Milk"))).containsExactly("send: Got it", "send: " + CARD.replace("Title: —", "Title: Milk"));
    }

    @Test
    void anUnknownCommandStartsNothing(CapturedOutput output) {
        textHandler = (context, text) -> Mono.just(Response.start("nope", Map.of("title", text)));

        assertThat(run(typed(1, "Milk"), Fixtures.commandWrapper("/add"))).containsExactly("send: " + CARD);
        assertThat(output).contains("WARN").contains("'nope'");
    }

    @Test
    void anUnknownAnswerNameIsDropped(CapturedOutput output) {
        textHandler = (context, text) -> Mono.just(Response.start("add", Map.of("title", text, "colour", "red")));

        assertThat(run(typed(1, "Milk"))).containsExactly("send: " + CARD.replace("Title: —", "Title: Milk"));
        assertThat(output).contains("WARN").contains("'colour'");
    }

    @Test
    void startInACommandsResponseIsDropped(CapturedOutput output) {
        assertThat(run(Fixtures.commandWrapper("/greet"))).containsExactly("send: Hello");
        assertThat(output).contains("WARN").contains("Response.start('add')");
    }

    @Test
    void aStartedCommandIsGuarded() {
        taskCommands = new GuardedTaskCommands();
        var started = run(typed(1, "Milk"));
        calls.clear();
        var typedCommand = run(Fixtures.commandWrapper("/add"));

        assertThat(started).isEqualTo(typedCommand);
        assertThat(started.getFirst()).startsWith("send: <b>Help</b>");
    }

    @Test
    void anEditOpensACommandInAPrivateChat() {
        updateHandlers = List.of(new EditStarts());
        // a private chat's id is its member's
        var edit = Fixtures.wrap(Fixtures.editedMessageUpdate(1, 7L, 100, "Milk"));

        assertThat(run(edit)).containsExactly("send: " + CARD.replace("Title: —", "Title: Milk"));
    }

    @Test
    void anEditInAGroupStartsNothing(CapturedOutput output) {
        updateHandlers = List.of(new EditStarts());
        var update = Fixtures.groupMessageUpdate(1, 100, Fixtures.alice(), "Milk");
        update.setEditedMessage(update.getMessage());
        update.setMessage(null);

        assertThat(run(Fixtures.wrap(update))).isEmpty();
        assertThat(output).contains("WARN").contains("only in a private chat");
    }

    /** Runs the updates as one chat's stream and describes the calls Telegram got, but tap answers and typing. */
    private List<String> run(UpdateWrapper... updates) {
        handler().handleUpdates(Flux.just(updates), errorHandlerFactory::handle)
            .collectList()
            .block(Duration.ofSeconds(5));
        synchronized (calls) {
            return calls.stream()
                .filter(call -> !(call instanceof AnswerCallbackQuery) && !(call instanceof SendChatAction))
                .map(CardFormsTest::describe)
                .toList();
        }
    }

    private TelegramUpdateHandler handler() {
        var labels = springContext.getBean(BotLabels.class);
        List<RegisteredCommand> commands = new ArrayList<>(List.of(command(taskCommands, "add"),
            command(new StartingCommands(), "greet")));
        var commandsFactory = new CommandsFactory(new HelpCommand(commands, labels), commands);
        commandsFactory.start();
        errorHandlerFactory = errorHandlers();
        var executor = new TelegramClientMessageExecutor(telegramClient, errorHandlerFactory);
        return new TelegramUpdateHandler(commandsFactory, context -> Mono.just(true), executor,
            List.of(), List.of(), List.of(textHandler), List.of(), List.of(),
            new HelpGuardDeniedHandler(commandsFactory.getHelpCommand()), null, List.of(), List.of(),
            new DeletionTimers(new ExecutorMessageSender(executor), Schedulers.parallel()),
            new CallbackAnswers(executor, Duration.ofSeconds(30), Schedulers.parallel()), updateHandlers, List.of(),
            labels, Duration.ofMinutes(30), Clock.systemUTC(), springContext.getBean(ResponseExecutor.class));
    }

    private static ErrorHandlerFactory errorHandlers() {
        var factory = new ErrorHandlerFactory(List.<ErrorHandler<?>>of(
            new BotCommandErrorHandler(Fixtures.labels(Locale.ENGLISH)),
            new BotAuthErrorHandler(Fixtures.labels(Locale.ENGLISH))));
        factory.init();
        return factory;
    }

    /** The {@code @OnCommand} methods of {@code bean} named {@code name}, as one command. */
    private MethodCommand command(Object bean, String name) {
        var methods = Arrays.stream(bean.getClass().getMethods())
            .filter(method -> method.isAnnotationPresent(OnCommand.class)
                && method.getAnnotation(OnCommand.class).value().equals(name))
            .toList();
        return new MethodCommand(bean, name, methods, springContext, true);
    }

    /** Telegram's answer: a sent or edited message carrying its inline keyboard, {@code true} for anything else. */
    private Serializable answer(BotApiMethod<?> method) {
        calls.add(method);
        if (method instanceof SendMessage send) {
            var message = Fixtures.message(Fixtures.CHAT_ID, nextMessageId.getAndIncrement(), send.getText());
            if (send.getReplyMarkup() instanceof InlineKeyboardMarkup keyboard) {
                message.setReplyMarkup(keyboard);
            }
            return message;
        }
        if (method instanceof EditMessageText edit) {
            var message = Fixtures.message(Fixtures.CHAT_ID, edit.getMessageId(), edit.getText());
            message.setReplyMarkup(edit.getReplyMarkup());
            return message;
        }
        return Boolean.TRUE;
    }

    public static class StartingCommands {

        @OnCommand(value = "greet", description = "Greet")
        public Response greet() {
            return Response.send(Screen.of(Text.of("Hello"))).then(Response.start("add", Map.of()));
        }
    }

    /** Opens {@code /add} titled by an edited message's text. */
    public static class EditStarts implements UpdateHandler {

        @Override
        public boolean supports(Update update) {
            return update.hasEditedMessage();
        }

        @Override
        public Publisher<?> handle(CommandContext context, Update update) {
            return Mono.just(Response.start("add", Map.of("title", update.getEditedMessage().getText())));
        }
    }

    @Guarded(Denied.class)
    public static class GuardedTaskCommands extends CardFormsTest.TaskCommands {
    }

    public static class Denied implements CommandGuard {

        @Override
        public Mono<Boolean> permits(GuardContext context) {
            return Mono.just(false);
        }
    }
}
