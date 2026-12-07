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
import io.github.baevkir.sessionbot.handler.TextHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.telegram.telegrambots.meta.api.methods.botapimethods.BotApiMethod;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMediaGroup;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteEphemeralMessage;
import org.telegram.telegrambots.meta.api.objects.ApiResponse;
import org.telegram.telegrambots.meta.api.objects.ephemeral.EphemeralMessageParameters;
import org.telegram.telegrambots.meta.api.objects.media.InputMediaPhoto;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ForceReplyKeyboard;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;
import org.telegram.telegrambots.meta.generics.TelegramClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import static io.github.baevkir.sessionbot.fixtures.Fixtures.GROUP_ID;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.alice;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.groupEphemeralCommandUpdate;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.groupEphemeralReplyUpdate;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.groupEphemeralTapUpdate;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.groupMessageUpdate;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.wrap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class TelegramUpdateHandlerEphemeralTest {

    private static final AuthInterceptor ALLOW = context -> Mono.just(true);

    private final AdjustableClock clock = new AdjustableClock(Instant.parse("2026-12-07T10:00:00Z"));
    private final AtomicInteger nextMessageId = new AtomicInteger(500);
    private final AtomicInteger nextEphemeralId = new AtomicInteger(900);
    /** The texts sent with no ephemeral parameters at the moment they were sent. */
    private final List<String> publicTexts = new CopyOnWriteArrayList<>();
    private Predicate<SendMessage> refused = send -> false;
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
            if (!(invocation.getArgument(0) instanceof SendMessage sent)) {
                return Boolean.TRUE;
            }
            if (refused.test(sent)) {
                throw new TelegramApiRequestException("Error executing", ApiResponse.builder()
                    .ok(false).errorCode(400).errorDescription("Bad Request: BOT_NOT_ADMIN").build());
            }
            var parameters = sent.getEphemeralMessageParameters();
            if (parameters == null) {
                publicTexts.add(sent.getText());
                return Fixtures.groupMessage(nextMessageId.getAndIncrement(), Fixtures.bot(), sent.getText());
            }
            return Fixtures.groupEphemeralMessage(nextEphemeralId.getAndIncrement(), Fixtures.bot(),
                Fixtures.user(parameters.getReceiverUserId(), "member"), sent.getText());
        });
    }

    @AfterEach
    void tearDown() {
        springContext.close();
    }

    @Test
    void aPrivateCommandAsksPrivately() {
        var updates = Flux.just(wrap(groupEphemeralCommandUpdate(1, 7001, alice(), "/order?buy")));

        StepVerifier.create(sends(handler().handleUpdates(updates)))
            .assertNext(prompt -> {
                assertThat(prompt.getEphemeralMessageParameters().getReceiverUserId()).isEqualTo(7L);
                assertThat(prompt.getReplyParameters().getEphemeralMessageId()).isEqualTo(7001);
                assertThat(prompt.getReplyMarkup()).isInstanceOf(ForceReplyKeyboard.class);
            })
            .verifyComplete();
        assertThat(publicTexts).isEmpty();
    }

    @Test
    void aTypedAnswerCompletesItPrivatelyAndDeletesThePrompt() throws Exception {
        var updates = Flux.just(
            wrap(groupEphemeralCommandUpdate(1, 7001, alice(), "/order?buy")),
            wrap(groupEphemeralReplyUpdate(2, 7002, alice(), "book", 900)));

        StepVerifier.create(sends(handler().handleUpdates(updates)))
            .expectNextCount(1)
            .assertNext(result -> {
                assertThat(result.getText()).isEqualTo("buy:book");
                assertThat(result.getEphemeralMessageParameters().getReceiverUserId()).isEqualTo(7L);
                assertThat(result.getReplyParameters().getEphemeralMessageId()).isEqualTo(7002);
            })
            .verifyComplete();
        assertThat(publicTexts).isEmpty();
        assertThat(executed()).filteredOn(DeleteEphemeralMessage.class::isInstance)
            .singleElement()
            .isInstanceOfSatisfying(DeleteEphemeralMessage.class, delete -> {
                assertThat(delete.getEphemeralMessageId()).isEqualTo(900);
                assertThat(delete.getReceiverUserId()).isEqualTo(7L);
            });
    }

    @Test
    void aTapOnAPrivatePromptIsAnsweredThroughTheTap() {
        var updates = Flux.just(
            wrap(groupEphemeralCommandUpdate(1, 7001, alice(), "/order?buy")),
            wrap(groupEphemeralTapUpdate(2, 900, alice(), "book")));

        StepVerifier.create(sends(handler().handleUpdates(updates)))
            .expectNextCount(1)
            .assertNext(result -> {
                assertThat(result.getText()).isEqualTo("buy:book");
                assertThat(result.getEphemeralMessageParameters().getReceiverUserId()).isEqualTo(7L);
                assertThat(result.getEphemeralMessageParameters().getCallbackQueryId()).isEqualTo("cb-2");
            })
            .verifyComplete();
        assertThat(publicTexts).isEmpty();
    }

    @Test
    void aPublicCommandStaysPublic() {
        var updates = Flux.just(wrap(groupMessageUpdate(1, 100, alice(), "/order?buy")));

        StepVerifier.create(sends(handler().handleUpdates(updates)))
            .assertNext(prompt -> assertThat(prompt.getEphemeralMessageParameters()).isNull())
            .verifyComplete();
    }

    @Test
    void aRefusedPrivateReplyIsSentStandalone() {
        refused = send -> send.getReplyParameters() != null
            && send.getReplyParameters().getEphemeralMessageId() != null;
        var updates = Flux.just(
            wrap(groupEphemeralCommandUpdate(1, 7001, alice(), "/order?buy")),
            wrap(groupEphemeralTapUpdate(2, 900, alice(), "book")));

        StepVerifier.create(sends(handler().handleUpdates(updates)))
            .assertNext(prompt -> {
                assertThat(prompt.getEphemeralMessageParameters().getReceiverUserId()).isEqualTo(7L);
                assertThat(prompt.getReplyParameters()).isNull();
            })
            .assertNext(result -> assertThat(result.getText()).isEqualTo("buy:book"))
            .verifyComplete();
        assertThat(publicTexts).isEmpty();
    }

    @Test
    void aPrivateMessageNobodyCanDeliverIsDropped() {
        refused = send -> send.getEphemeralMessageParameters() != null;
        var updates = Flux.just(wrap(groupEphemeralCommandUpdate(1, 7001, alice(), "/order?buy")));

        StepVerifier.create(sends(handler().handleUpdates(updates)))
            .expectNextCount(1)
            .verifyComplete();
        assertThat(publicTexts).isEmpty();
    }

    @Test
    void anAlbumInAPrivateConversationIsNotSent() throws Exception {
        var album = SendMediaGroup.builder()
            .chatId(GROUP_ID)
            .medias(List.of(new InputMediaPhoto("first"), new InputMediaPhoto("second")))
            .build();
        TextHandler albums = (context, text) -> Mono.just(album);
        var updates = Flux.just(wrap(groupEphemeralReplyUpdate(1, 7001, alice(), "hi", 950)));

        StepVerifier.create(handler(ALLOW, List.of(albums)).handleUpdates(updates))
            .expectNext(album)
            .verifyComplete();
        verify(telegramClient, never()).execute(any(SendMediaGroup.class));
    }

    @Test
    void aFailureInAPrivateConversationIsAnsweredPrivately() {
        var checks = new AtomicInteger();
        AuthInterceptor throwingOnTheAnswer = context -> {
            if (checks.incrementAndGet() == 2) {
                throw new IllegalStateException("the user store is down");
            }
            return Mono.just(true);
        };
        var updates = Flux.just(
            wrap(groupEphemeralCommandUpdate(1, 7001, alice(), "/order?buy")),
            wrap(groupEphemeralReplyUpdate(2, 7002, alice(), "book", 900)));
        var failed = SendMessage.builder().chatId(GROUP_ID).text("failed").build();

        StepVerifier.create(sends(handler(throwingOnTheAnswer, List.of())
                .handleUpdates(updates, error -> Mono.just(failed))))
            .expectNextCount(1)
            .expectNext(failed)
            .verifyComplete();
        assertThat(failed.getEphemeralMessageParameters().getReceiverUserId()).isEqualTo(7L);
        assertThat(failed.getReplyParameters().getEphemeralMessageId()).isEqualTo(7002);
        assertThat(publicTexts).isEmpty();
    }

    @Test
    void anUnknownPrivateCommandGetsPrivateHelp() {
        var updates = Flux.just(wrap(groupEphemeralCommandUpdate(1, 7001, alice(), "/nope@" + Fixtures.BOT_USERNAME)));

        StepVerifier.create(sends(handler().handleUpdates(updates)))
            .assertNext(help -> {
                assertThat(help.getEphemeralMessageParameters().getReceiverUserId()).isEqualTo(7L);
                assertThat(help.getReplyParameters().getEphemeralMessageId()).isEqualTo(7001);
            })
            .verifyComplete();
        assertThat(publicTexts).isEmpty();
    }

    @Test
    void aReAskInAPrivateConversationIsPrivateAndRecorded() {
        var updates = Flux.just(
            wrap(groupEphemeralCommandUpdate(1, 7001, alice(), "/order?size")),
            wrap(groupEphemeralReplyUpdate(2, 7002, alice(), "xl", 900)),
            wrap(groupEphemeralReplyUpdate(3, 7003, alice(), "s", 901)));

        StepVerifier.create(sends(handler().handleUpdates(updates)))
            .expectNextCount(1)
            .assertNext(reAsk -> {
                assertThat(reAsk.getEphemeralMessageParameters().getReceiverUserId()).isEqualTo(7L);
                assertThat(reAsk.getReplyParameters().getEphemeralMessageId()).isEqualTo(7002);
                assertThat(reAsk.getReplyMarkup()).isInstanceOf(InlineKeyboardMarkup.class);
            })
            .assertNext(result -> assertThat(result.getText()).isEqualTo("size:s"))
            .verifyComplete();
        assertThat(publicTexts).isEmpty();
    }

    @Test
    void aSendWithItsOwnEphemeralParametersIsSentAsBuilt() {
        var own = SendMessage.builder()
            .chatId(GROUP_ID)
            .text("for bob")
            .ephemeralMessageParameters(EphemeralMessageParameters.builder().receiverUserId(8L).build())
            .build();
        TextHandler forBob = (context, text) -> Mono.just(own);
        var updates = Flux.just(wrap(groupEphemeralReplyUpdate(1, 7001, alice(), "hi", 950)));

        StepVerifier.create(sends(handler(ALLOW, List.of(forBob)).handleUpdates(updates)))
            .assertNext(sent -> {
                assertThat(sent.getEphemeralMessageParameters().getReceiverUserId()).isEqualTo(8L);
                assertThat(sent.getEphemeralMessageParameters().getCallbackQueryId()).isNull();
                assertThat(sent.getReplyParameters()).isNull();
            })
            .verifyComplete();
    }

    private TelegramUpdateHandler handler() {
        return handler(ALLOW, List.of());
    }

    private TelegramUpdateHandler handler(AuthInterceptor auth, List<TextHandler> textHandlers) {
        var executor = new TelegramClientMessageExecutor(telegramClient, errorHandlerFactory);
        return new TelegramUpdateHandler(commandsFactory, auth, executor,
            List.of(), List.of(), textHandlers, List.of(), List.of(),
            new HelpGuardDeniedHandler(commandsFactory.getHelpCommand()), Fixtures.BOT_USERNAME, List.of(), List.of(),
            new DeletionTimers(new ExecutorMessageSender(executor), Schedulers.parallel()),
            new CallbackAnswers(executor, Duration.ofSeconds(3), Schedulers.parallel()),
            List.of(), List.of(), Fixtures.labels(Locale.ENGLISH), Duration.ofMinutes(30), clock);
    }

    private List<BotApiMethod<?>> executed() throws Exception {
        ArgumentCaptor<BotApiMethod<?>> calls = ArgumentCaptor.captor();
        verify(telegramClient, Mockito.atLeast(0)).execute(calls.capture());
        return calls.getAllValues();
    }

    private static Flux<SendMessage> sends(Flux<PartialBotApiMethod<?>> results) {
        return results.filter(SendMessage.class::isInstance).map(SendMessage.class::cast);
    }
}
