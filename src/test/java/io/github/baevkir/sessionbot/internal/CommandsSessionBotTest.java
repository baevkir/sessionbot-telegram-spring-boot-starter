package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.OutboundMessageBus;
import io.github.baevkir.sessionbot.AuthInterceptor;
import io.github.baevkir.sessionbot.handler.DocumentHandler;
import io.github.baevkir.sessionbot.error.BotAuthErrorHandler;
import io.github.baevkir.sessionbot.error.BotCommandErrorHandler;
import io.github.baevkir.sessionbot.error.ErrorHandler;
import io.github.baevkir.sessionbot.fixtures.EchoCommand;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import io.github.baevkir.sessionbot.fixtures.FixtureCommandConfig;
import io.github.baevkir.sessionbot.fixtures.OrderCommand;
import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.InboundUpdateBus;
import io.github.baevkir.sessionbot.ChatUpdateStream;
import org.telegram.telegrambots.meta.api.objects.Update;
import reactor.core.publisher.Flux;
import io.github.baevkir.sessionbot.handler.TextHandler;
import io.github.baevkir.sessionbot.handler.UpdateHandler;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import reactor.core.scheduler.Schedulers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.reactivestreams.Publisher;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.telegram.telegrambots.meta.api.methods.botapimethods.BotApiMethod;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Document;
import org.telegram.telegrambots.meta.generics.TelegramClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atMost;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

class CommandsSessionBotTest {

    private static final AuthInterceptor ALLOW = ctx -> Mono.just(true);
    private static final AuthInterceptor DENY = ctx -> Mono.just(false);

    private AnnotationConfigApplicationContext springContext;
    private TelegramClient telegramClient;
    private CommandsFactory commandsFactory;
    private ErrorHandlerFactory errorHandlerFactory;
    private OutboundMessageBus outboundMessageBus;

    @BeforeEach
    void setUp() throws Exception {
        springContext = new AnnotationConfigApplicationContext(FixtureCommandConfig.class);

        List<RegisteredCommand> commands = List.of(
            new DispatcherBotCommand(springContext.getBean(OrderCommand.class), springContext),
            new DispatcherBotCommand(springContext.getBean(EchoCommand.class), springContext));
        var helpCommand = new HelpCommand(commands, testLabels());
        commandsFactory = new CommandsFactory(helpCommand, commands);
        commandsFactory.start();

        errorHandlerFactory = new ErrorHandlerFactory(
            List.<ErrorHandler<?>>of(new BotCommandErrorHandler(Fixtures.labels(Locale.ENGLISH)), new BotAuthErrorHandler(Fixtures.labels(Locale.ENGLISH))));
        errorHandlerFactory.init();

        telegramClient = Mockito.mock(TelegramClient.class);
        Mockito.when(telegramClient.execute(any(BotApiMethod.class)))
            .thenReturn(Fixtures.message(Fixtures.CHAT_ID, 999, "sent"));

        outboundMessageBus = new SinkOutboundMessageBus();
    }

    @AfterEach
    void tearDown() {
        springContext.close();
    }

    private CommandsSessionBot bot(AuthInterceptor auth) {
        return bot(auth, List.of());
    }

    private CommandsSessionBot bot(InboundUpdateBus bus) {
        var executor = new TelegramClientMessageExecutor(telegramClient, errorHandlerFactory);
        var updateHandler = new TelegramUpdateHandler(commandsFactory, ALLOW, executor, List.of(), List.of(), List.of(), List.of(), List.of());
        return new CommandsSessionBot(commandsFactory, errorHandlerFactory, executor, outboundMessageBus, updateHandler, bus, 256);
    }

    private static Update update(int updateId) {
        return Fixtures.messageUpdate(updateId, Fixtures.CHAT_ID, 100 + updateId, "text " + updateId);
    }

    private CommandsSessionBot bot(AuthInterceptor auth, List<DocumentHandler> documentHandlers) {
        var executor = new TelegramClientMessageExecutor(telegramClient, errorHandlerFactory);
        var updateHandler = new TelegramUpdateHandler(commandsFactory, auth, executor, documentHandlers, List.of(), List.of(), List.of(), List.of());
        var inboundUpdateBus = new SinkInboundUpdateBus(Duration.ofMinutes(30));
        return new CommandsSessionBot(
            commandsFactory, errorHandlerFactory, executor, outboundMessageBus, updateHandler,
            inboundUpdateBus, 256);
    }

    @DisplayName("a batch from one poll reaches the bus one at a time, in order")
    @Test
    void aBatchReachesTheBusInOrder() {
        var bus = new RecordingBus(null);
        var bot = bot(bus);
        var updates = List.of(update(1), update(2), update(3));

        try {
            bot.consume(updates);

            await().atMost(Duration.ofSeconds(5)).until(() -> bus.recorded.size() == 3);
            assertThat(bus.recorded).containsExactlyElementsOf(updates);
        } finally {
            bot.close();
        }
    }

    @DisplayName("an update on the free path is handled while a chat's dispatch is still running")
    @Test
    void aFreeUpdateDoesNotWaitForAChat() throws Exception {
        var chatBusy = new CountDownLatch(1);
        var inlineHandled = new CountDownLatch(1);
        TextHandler slow = (context, text) -> Mono.fromCallable(() -> {
            chatBusy.await(10, TimeUnit.SECONDS);
            return SendMessage.builder().chatId(context.getChatId()).text("slow").build();
        });
        UpdateHandler inline = new UpdateHandler() {
            @Override
            public boolean supports(Update update) {
                return update.hasInlineQuery();
            }

            @Override
            public Publisher<? extends PartialBotApiMethod<?>> handle(CommandContext context, Update update) {
                return Mono.fromRunnable(inlineHandled::countDown);
            }
        };
        var executor = new TelegramClientMessageExecutor(telegramClient, errorHandlerFactory);
        var updateHandler = new TelegramUpdateHandler(commandsFactory, ALLOW, executor, List.of(), List.of(), List.of(slow),
            List.of(), List.of(), new HelpGuardDeniedHandler(commandsFactory.getHelpCommand()), null, List.of(), List.of(),
            new DeletionTimers(new ExecutorMessageSender(executor), Schedulers.parallel()),
            new CallbackAnswers(executor, Duration.ofSeconds(3), Schedulers.parallel()), List.of(inline), List.of());
        var bot = new CommandsSessionBot(commandsFactory, errorHandlerFactory, executor, outboundMessageBus, updateHandler,
            new SinkInboundUpdateBus(Duration.ofMinutes(30)), 256);
        bot.init();
        try {
            bot.consume(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "hello"));
            bot.consume(Fixtures.inlineQueryUpdate(2, "milk"));

            assertThat(inlineHandled.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(chatBusy.getCount()).isEqualTo(1);
        } finally {
            chatBusy.countDown();
            bot.shutdown();
            bot.close();
        }
    }

    @DisplayName("an update that names no chat goes to emitFree, so a bus that only groups by chat never sees it")
    @Test
    void aFreeUpdateGoesToEmitFree() {
        var bus = new RecordingBus(null);
        UpdateHandler inline = new UpdateHandler() {
            @Override
            public boolean supports(Update update) {
                return update.hasInlineQuery();
            }

            @Override
            public Publisher<? extends PartialBotApiMethod<?>> handle(CommandContext context, Update update) {
                return Mono.empty();
            }
        };
        var executor = new TelegramClientMessageExecutor(telegramClient, errorHandlerFactory);
        var updateHandler = new TelegramUpdateHandler(commandsFactory, ALLOW, executor, List.of(), List.of(), List.of(),
            List.of(), List.of(), new HelpGuardDeniedHandler(commandsFactory.getHelpCommand()), null, List.of(), List.of(),
            new DeletionTimers(new ExecutorMessageSender(executor), Schedulers.parallel()),
            new CallbackAnswers(executor, Duration.ofSeconds(3), Schedulers.parallel()), List.of(inline), List.of());
        var bot = new CommandsSessionBot(commandsFactory, errorHandlerFactory, executor, outboundMessageBus, updateHandler, bus, 256);

        bot.consume(Fixtures.inlineQueryUpdate(1, "milk"));
        bot.consume(update(2));

        assertThat(bus.recorded).extracting(Update::getUpdateId).containsExactly(2);
        assertThat(bus.recordedFree).extracting(Update::getUpdateId).containsExactly(1);
    }

    @DisplayName("an update no handler wants never reaches the bus, so it opens no chat stream")
    @Test
    void anUnwantedUpdateNeverReachesTheBus() {
        var bus = new RecordingBus(null);
        var bot = bot(bus);

        bot.consume(Fixtures.editedMessageUpdate(1, Fixtures.CHAT_ID, 100, "x"));
        bot.consume(update(2));

        assertThat(bus.recorded).extracting(Update::getUpdateId).containsExactly(2);
    }

    @DisplayName("an update the bus refuses is dropped, and the next ones still arrive")
    @Test
    void aRefusedUpdateDoesNotStopTheNext() {
        var bus = new RecordingBus(1);
        var bot = bot(bus);

        try {
            bot.consume(List.of(update(1), update(2)));

            await().atMost(Duration.ofSeconds(5)).until(() -> bus.recorded.size() == 1);
            assertThat(bus.recorded).extracting(Update::getUpdateId).containsExactly(2);
        } finally {
            bot.close();
        }
    }

    @DisplayName("after close, updates are dropped without an exception reaching the poll loop")
    @Test
    void afterCloseUpdatesAreDropped() {
        var bus = new RecordingBus(null);
        var bot = bot(bus);
        bot.close();

        bot.consume(List.of(update(1)));

        assertThat(bus.recorded).isEmpty();
    }

    @DisplayName("consume() drives an update end-to-end to telegramClient.execute")
    @Test
    void consumeEndToEnd() throws Exception {
        var bot = bot(ALLOW);
        bot.init(); // wires the reactive pipeline and emits SetMyCommands
        bot.consume(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "/order?buy"));

        // SetMyCommands at startup + the executed prompt from the in-progress command.
        verify(telegramClient, timeout(2000).atLeast(2)).execute(any(BotApiMethod.class));
    }

    @DisplayName("a chat whose handler errors does not terminate the updates subscription (failure isolation)")
    @Test
    void failureInOneChatDoesNotKillPipeline() throws Exception {
        var bot = bot(DENY); // auth denial makes the first chat's dispatch error
        bot.init();

        bot.consume(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "/order?buy&book"));
        long otherChat = Fixtures.CHAT_ID + 1;
        bot.consume(Fixtures.messageUpdate(2, otherChat, 200, "anything"));

        // SetMyCommands + the auth error message + chat B's help response all execute.
        verify(telegramClient, timeout(5000).atLeast(3)).execute(any(BotApiMethod.class));
    }

    @DisplayName("a member's failure in a group is answered, and the other members' conversations go on")
    @Test
    void aMemberFailureInAGroupIsAnsweredAndTheChatGoesOn() throws Exception {
        Mockito.when(telegramClient.execute(any(BotApiMethod.class))).thenAnswer(invocation ->
            invocation.getArgument(0) instanceof SendMessage sent
                ? Fixtures.groupMessage(999, Fixtures.bot(), sent.getText())
                : Boolean.TRUE);
        var alice = Fixtures.alice();
        AuthInterceptor refusingAlice = context -> Mono.just(!alice.getId().equals(context.getUser().getId()));
        var executor = new TelegramClientMessageExecutor(telegramClient, errorHandlerFactory);
        var updateHandler = new TelegramUpdateHandler(commandsFactory, refusingAlice, executor, List.of(), List.of(),
            List.of(), List.of(), List.of(), new HelpGuardDeniedHandler(commandsFactory.getHelpCommand()),
            Fixtures.BOT_USERNAME);
        var bot = new CommandsSessionBot(commandsFactory, errorHandlerFactory, executor, outboundMessageBus,
            updateHandler, new SinkInboundUpdateBus(Duration.ofMinutes(30)), 256);
        bot.init();

        bot.consume(Fixtures.groupMessageUpdate(1, 100, Fixtures.bob(), "/order?buy"));
        bot.consume(Fixtures.groupMessageUpdate(2, 101, Fixtures.alice(), "/order?buy&book"));
        bot.consume(Fixtures.groupReplyUpdate(3, 102, Fixtures.bob(), "pen", 999));

        verify(telegramClient, timeout(5000)).execute(Mockito.<BotApiMethod<?>>argThat(call ->
            call instanceof SendMessage sent && "buy:pen".equals(sent.getText())));
        verify(telegramClient).execute(Mockito.<BotApiMethod<?>>argThat(call ->
            call instanceof SendMessage sent && "You are not allowed to use this bot.".equals(sent.getText())));
    }

    @DisplayName("a document handler's raw RuntimeException still produces a reply, not silence")
    @Test
    void documentHandlerErrorProducesReply() throws Exception {
        DocumentHandler failingHandler = new DocumentHandler() {
            @Override public boolean supports(Document document) { return true; }
            @Override public Publisher<PartialBotApiMethod<?>> handle(CommandContext context, Document document) {
                return Mono.error(new RuntimeException("boom"));
            }
        };
        var bot = bot(ALLOW, List.of(failingHandler));
        bot.init();

        bot.consume(Fixtures.documentUpdate(1, Fixtures.CHAT_ID, 100, "data.csv"));

        var executed = ArgumentCaptor.forClass(BotApiMethod.class);
        // SetMyCommands at startup + the error handler's reply for the failed document import.
        verify(telegramClient, timeout(2000).atLeast(2)).execute(executed.capture());
        assertThat(executed.getAllValues())
            .anyMatch(m -> m instanceof SendMessage && "Something went wrong. Please try again later.".equals(((SendMessage) m).getText()));
    }

    @DisplayName("out-of-band messages pushed via OutboundMessageBus execute through the coordinator")
    @Test
    void outboundMessagesExecuteThroughCoordinator() throws Exception {
        var bot = bot(ALLOW);
        bot.init();

        outboundMessageBus.send(SendMessage.builder()
            .chatId(String.valueOf(Fixtures.CHAT_ID)).text("out-of-band").build());

        // SetMyCommands + the out-of-band SendMessage.
        verify(telegramClient, timeout(5000).atLeast(2)).execute(any(BotApiMethod.class));
    }

    private static io.github.baevkir.sessionbot.i18n.BotLabels testLabels() {
        var ms = new org.springframework.context.support.ResourceBundleMessageSource();
        ms.setBasenames("sessionbot-labels");
        ms.setDefaultEncoding("UTF-8");
        ms.setFallbackToSystemLocale(false);
        return new io.github.baevkir.sessionbot.i18n.BotLabels(ms, new io.github.baevkir.sessionbot.i18n.ConfiguredLocaleProvider(java.util.Locale.ENGLISH));
    }

    @DisplayName("@PreDestroy disposes the subscription composite")
    @Test
    void shutdownDisposesSubscriptions() throws Exception {
        var bot = bot(ALLOW);
        bot.init();
        bot.shutdown();

        // After disposal, a freshly consumed update is dropped by the (disposed) updates
        // subscription; only the synchronous startup SetMyCommands ever executed.
        bot.consume(Fixtures.messageUpdate(3, Fixtures.CHAT_ID, 300, "/order?buy"));
        verify(telegramClient, atMost(1)).execute(any(BotApiMethod.class));
    }

    /** Records what it is given; throws for the update id it is told to refuse. */
    private static final class RecordingBus implements InboundUpdateBus {

        private final List<Update> recorded = new CopyOnWriteArrayList<>();
        private final List<Update> recordedFree = new CopyOnWriteArrayList<>();
        private final Integer refused;

        private RecordingBus(Integer refused) {
            this.refused = refused;
        }

        @Override
        public void emit(Update update) {
            if (Integer.valueOf(update.getUpdateId()).equals(refused)) {
                throw new IllegalStateException("refused " + update.getUpdateId());
            }
            recorded.add(update);
        }

        @Override
        public void emitFree(Update update) {
            recordedFree.add(update);
        }

        @Override
        public Flux<ChatUpdateStream> updates() {
            return Flux.never();
        }
    }
}
