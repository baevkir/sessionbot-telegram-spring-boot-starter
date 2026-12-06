package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.AuthInterceptor;
import io.github.baevkir.sessionbot.error.BotAuthErrorHandler;
import io.github.baevkir.sessionbot.error.BotCommandErrorHandler;
import io.github.baevkir.sessionbot.error.ErrorHandler;
import io.github.baevkir.sessionbot.fixtures.AdjustableClock;
import io.github.baevkir.sessionbot.fixtures.EchoCommand;
import io.github.baevkir.sessionbot.fixtures.FixtureCommandConfig;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import io.github.baevkir.sessionbot.fixtures.OrderCommand;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.telegram.telegrambots.meta.api.methods.botapimethods.BotApiMethod;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.generics.TelegramClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.baevkir.sessionbot.fixtures.Fixtures.alice;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.bob;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.groupMessageUpdate;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.groupReplyUpdate;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.wrap;
import static org.mockito.ArgumentMatchers.any;

class TelegramUpdateHandlerGroupTest {

    private static final AuthInterceptor ALLOW = context -> Mono.just(true);

    private final AdjustableClock clock = new AdjustableClock(Instant.parse("2026-12-06T10:00:00Z"));
    private final AtomicInteger nextMessageId = new AtomicInteger(500);
    private AnnotationConfigApplicationContext springContext;
    private TelegramClient telegramClient;
    private CommandsFactory commandsFactory;
    private ErrorHandlerFactory errorHandlerFactory;

    @BeforeEach
    void setUp() throws Exception {
        springContext = new AnnotationConfigApplicationContext(FixtureCommandConfig.class);
        List<RegisteredCommand> commands = List.of(
            new DispatcherBotCommand(springContext.getBean(OrderCommand.class), springContext),
            new DispatcherBotCommand(springContext.getBean(EchoCommand.class), springContext));
        commandsFactory = new CommandsFactory(new HelpCommand(commands, Fixtures.labels(Locale.ENGLISH)), commands);
        commandsFactory.start();
        errorHandlerFactory = new ErrorHandlerFactory(List.<ErrorHandler<?>>of(
            new BotCommandErrorHandler(Fixtures.labels(Locale.ENGLISH)),
            new BotAuthErrorHandler(Fixtures.labels(Locale.ENGLISH))));
        errorHandlerFactory.init();
        telegramClient = Mockito.mock(TelegramClient.class);
        Mockito.when(telegramClient.execute(any(BotApiMethod.class))).thenAnswer(invocation -> {
            if (invocation.getArgument(0) instanceof SendMessage sent) {
                return Fixtures.groupMessage(nextMessageId.getAndIncrement(), Fixtures.bot(), sent.getText());
            }
            return Boolean.TRUE;
        });
    }

    @AfterEach
    void tearDown() {
        springContext.close();
    }

    @Test
    void twoMembersRunTheSameCommandAtOnce() {
        var updates = Flux.just(
            wrap(groupMessageUpdate(1, 100, alice(), "/order?buy")),
            wrap(groupMessageUpdate(2, 101, bob(), "/order?buy")),
            wrap(groupReplyUpdate(3, 102, alice(), "book", 500)),
            wrap(groupReplyUpdate(4, 103, bob(), "pen", 501)));

        StepVerifier.create(texts(handler().handleUpdates(updates)))
            .expectNextMatches(text -> text.contains("product"))
            .expectNextMatches(text -> text.contains("product"))
            .expectNext("buy:book", "buy:pen")
            .verifyComplete();
    }

    @Test
    void aClosedConversationDoesNotEndTheGroupsStream() {
        var updates = Flux.just(
            wrap(groupMessageUpdate(1, 100, alice(), "/order?buy&book")),
            wrap(groupMessageUpdate(2, 101, bob(), "/order?buy&pen")));

        StepVerifier.create(texts(handler().handleUpdates(updates)))
            .expectNext("buy:book", "buy:pen")
            .verifyComplete();
    }

    @Test
    void aMembersNewCommandReplacesOnlyTheirOwnConversation() {
        var updates = Flux.just(
            wrap(groupMessageUpdate(1, 100, alice(), "/order?buy")),
            wrap(groupMessageUpdate(2, 101, bob(), "/order?qty")),
            wrap(groupMessageUpdate(3, 102, bob(), "/order?buy")),
            wrap(groupReplyUpdate(4, 103, alice(), "book", 500)),
            wrap(groupReplyUpdate(5, 104, bob(), "pen", 502)));

        StepVerifier.create(texts(handler().handleUpdates(updates)))
            .expectNextCount(3)
            .expectNext("buy:book", "buy:pen")
            .verifyComplete();
    }

    private TelegramUpdateHandler handler() {
        var executor = new TelegramClientMessageExecutor(telegramClient, errorHandlerFactory);
        return new TelegramUpdateHandler(commandsFactory, ALLOW, executor,
            List.of(), List.of(), List.of(), List.of(), List.of(),
            new HelpGuardDeniedHandler(commandsFactory.getHelpCommand()), Fixtures.BOT_USERNAME, List.of(), List.of(),
            new DeletionTimers(new ExecutorMessageSender(executor), Schedulers.parallel()),
            new CallbackAnswers(executor, Duration.ofSeconds(3), Schedulers.parallel()),
            List.of(), List.of(), Fixtures.labels(Locale.ENGLISH), Duration.ofMinutes(30), clock);
    }

    private static Flux<String> texts(Flux<PartialBotApiMethod<?>> sent) {
        return sent.filter(SendMessage.class::isInstance).map(message -> ((SendMessage) message).getText());
    }

}
