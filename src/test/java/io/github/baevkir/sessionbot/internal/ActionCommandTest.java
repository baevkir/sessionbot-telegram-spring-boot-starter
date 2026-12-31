package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.annotation.OnCallback;
import io.github.baevkir.sessionbot.fixtures.BoardActions;
import io.github.baevkir.sessionbot.fixtures.CountList;
import io.github.baevkir.sessionbot.fixtures.FixtureCommandConfig;
import io.github.baevkir.sessionbot.fixtures.MoveList;
import io.github.baevkir.sessionbot.fixtures.NamedList;
import io.github.baevkir.sessionbot.fixtures.OpenBoard;
import io.github.baevkir.sessionbot.fixtures.RenameList;
import io.github.baevkir.sessionbot.fixtures.SearchList;
import io.github.baevkir.sessionbot.guard.CommandGuard;
import io.github.baevkir.sessionbot.guard.GuardContext;
import io.github.baevkir.sessionbot.guard.Guarded;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.baevkir.sessionbot.fixtures.Fixtures.CHAT_ID;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.buttonCommandWrapper;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.commandWrapper;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.messageUpdate;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.wrap;
import static org.assertj.core.api.Assertions.assertThat;

class ActionCommandTest {

    private AnnotationConfigApplicationContext context;
    private BoardActions actions;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigApplicationContext();
        context.register(FixtureCommandConfig.class);
        context.registerBean(AllowGuard.class, AllowGuard::new);
        context.registerBean(OtherGuard.class, OtherGuard::new);
        context.refresh();
        actions = new BoardActions();
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void aTapRunsTheHandlerWithTheDecodedAction() {
        var conversation = ConversationState.forCommand(buttonCommandWrapper("/sb?42"));
        assertThat(texts(process(command("open", OpenBoard.class), conversation))).containsExactly("open:42:tester");
        assertThat(conversation.getState()).isEqualTo(ContextState.close);
    }

    @Test
    void aParameterIsAskedAfterTheComponents() {
        var command = command("rename", RenameList.class);
        var conversation = ConversationState.forCommand(buttonCommandWrapper("/rn?7"));
        assertThat(process(command, conversation)).isNotEmpty();
        assertThat(conversation.getState()).isEqualTo(ContextState.progress);
        assertThat(actions.calls()).isZero();

        conversation.addUpdate(wrap(messageUpdate(2, CHAT_ID, 101, "Groceries")));
        assertThat(texts(process(command, conversation))).containsExactly("rename:7:Groceries");
    }

    @Test
    void anActionsParameterIsAskedAgain() {
        var command = command("count", CountList.class);
        var conversation = ConversationState.forCommand(buttonCommandWrapper("/ct?7"));
        assertThat(process(command, conversation)).isNotEmpty();

        conversation.addUpdate(wrap(messageUpdate(2, CHAT_ID, 101, "abc")));
        assertThat(texts(process(command, conversation))).singleElement().asString().contains("Please enter a valid value");
        assertThat(conversation.getState()).isEqualTo(ContextState.progress);
        assertThat(actions.calls()).isZero();

        conversation.addUpdate(wrap(messageUpdate(3, CHAT_ID, 102, "3")));
        assertThat(texts(process(command, conversation))).containsExactly("count:7:3");
    }

    @Test
    void answersBeyondTheComponentsGoToTheParameters() {
        var conversation = ConversationState.forCommand(buttonCommandWrapper("/rn?7&Groceries"));
        assertThat(texts(process(command("rename", RenameList.class), conversation))).containsExactly("rename:7:Groceries");
    }

    @Test
    void anAppendedComponentIsNullAndTheReplyGoesToTheParameter() {
        var command = command("search", SearchList.class);
        var conversation = ConversationState.forCommand(buttonCommandWrapper("/se?7"));
        assertThat(process(command, conversation)).isNotEmpty();
        assertThat(conversation.getState()).isEqualTo(ContextState.progress);

        conversation.addUpdate(wrap(messageUpdate(2, CHAT_ID, 101, "milk")));
        assertThat(texts(process(command, conversation))).containsExactly("search:7:null:milk");
    }

    @Test
    void aMissingPrimitiveIsStale() {
        assertStale(command("open", OpenBoard.class), "/sb");
    }

    @Test
    void anOpeningTapWithAPositionIsStale() {
        assertStale(command("move", MoveList.class), "/mv?7#at:1");
    }

    @Test
    void anUndecodableComponentIsStale() {
        assertStale(command("open", OpenBoard.class), "/sb?abc");
    }

    @Test
    void aRecordIsAskedAfterTheComponents() {
        var command = command("move", MoveList.class);
        var conversation = ConversationState.forCommand(buttonCommandWrapper("/mv?7"));
        assertThat(process(command, conversation)).isNotEmpty();
        assertThat(conversation.getState()).isEqualTo(ContextState.progress);
        assertThat(actions.calls()).isZero();

        conversation.addUpdate(wrap(messageUpdate(2, CHAT_ID, 101, "Archive")));
        assertThat(texts(process(command, conversation))).containsExactly("move:7:Archive");
    }

    @Test
    void aTapWithTheRecordsAnswersRunsAtOnce() {
        var conversation = ConversationState.forCommand(buttonCommandWrapper("/mv?7&Archive"));
        assertThat(texts(process(command("move", MoveList.class), conversation))).containsExactly("move:7:Archive");
    }

    @Test
    void answersBeyondComponentsAndRecordAreStale() {
        assertStale(command("move", MoveList.class), "/mv?7&Archive&extra");
    }

    @Test
    void extraAnswersWithoutParametersAreStale() {
        assertStale(command("open", OpenBoard.class), "/sb?42&1");
    }

    @Test
    void aRejectedRecordIsStale() {
        assertStale(command("named", NamedList.class), "/nl");
    }

    @Test
    void aTypedStaleActionAnswersNothing() {
        var conversation = ConversationState.forCommand(commandWrapper("/sb?abc"));
        assertThat(process(command("open", OpenBoard.class), conversation)).isEmpty();
        assertThat(conversation.getState()).isEqualTo(ContextState.close);
    }

    @Test
    void aProxiedHandlerRunsItsAdvice() {
        var adviceCalls = new AtomicInteger();
        var factory = new ProxyFactory(actions);
        factory.setProxyTargetClass(true);
        factory.addAdvice((MethodInterceptor) invocation -> {
            adviceCalls.incrementAndGet();
            return invocation.proceed();
        });
        var command = new ActionCommand(factory.getProxy(), method(BoardActions.class, "open"),
            ActionType.of(OpenBoard.class), context);

        var conversation = ConversationState.forCommand(buttonCommandWrapper("/sb?42"));
        assertThat(texts(process(command, conversation))).containsExactly("open:42:tester");
        assertThat(adviceCalls).hasValue(1);
    }

    @Test
    void anActionIsHidden() {
        var command = command("open", OpenBoard.class);
        assertThat(command.hidden()).isTrue();
        assertThat(command.getDescription(null)).isEmpty();
        assertThat(command.getCommandIdentifier()).isEqualTo("sb");
        assertThat(command.getAction().type()).isEqualTo(OpenBoard.class);
        assertThat(command.origin()).isEqualTo("OpenBoard (handled by BoardActions.open)");
    }

    @Test
    void aGuardOnTheBeanClassApplies() {
        var command = new ActionCommand(new GuardedActions(), method(GuardedActions.class, "open"),
            ActionType.of(OpenBoard.class), context);
        assertThat(command.guards()).containsExactly(context.getBean(AllowGuard.class));
    }

    @Test
    void aGuardOnTheMethodApplies() {
        var command = new ActionCommand(new MethodGuardedActions(), method(MethodGuardedActions.class, "open"),
            ActionType.of(OpenBoard.class), context);
        assertThat(command.guards()).containsExactly(context.getBean(AllowGuard.class));
    }

    @Test
    void theClassGuardsRunBeforeTheMethodGuards() {
        var command = new ActionCommand(new GuardedActions(), method(GuardedActions.class, "count"),
            ActionType.of(CountList.class), context);
        assertThat(command.guards())
            .containsExactly(context.getBean(AllowGuard.class), context.getBean(OtherGuard.class));
    }

    private void assertStale(ActionCommand command, String wire) {
        var conversation = ConversationState.forCommand(buttonCommandWrapper(wire));
        var results = process(command, conversation);
        assertThat(results).singleElement().isInstanceOfSatisfying(AnswerCallbackQuery.class, answer -> {
            assertThat(answer.getCallbackQueryId()).isEqualTo("cb-1");
            assertThat(answer.getText()).isEqualTo("This button is out of date");
        });
        assertThat(conversation.getState()).isEqualTo(ContextState.close);
        assertThat(actions.calls()).isZero();
    }

    private ActionCommand command(String methodName, Class<?> action) {
        return new ActionCommand(actions, method(BoardActions.class, methodName), ActionType.of(action), context);
    }

    private static Method method(Class<?> type, String name) {
        return Arrays.stream(type.getMethods()).filter(method -> method.getName().equals(name)).findFirst().orElseThrow();
    }

    private static List<PartialBotApiMethod<?>> process(ActionCommand command, ConversationState conversation) {
        return Flux.from(command.process(conversation)).<PartialBotApiMethod<?>>map(method -> method).collectList().block();
    }

    private static List<String> texts(List<PartialBotApiMethod<?>> results) {
        return results.stream()
            .filter(SendMessage.class::isInstance)
            .map(message -> ((SendMessage) message).getText())
            .toList();
    }

    @Guarded(AllowGuard.class)
    public static class GuardedActions {

        @OnCallback
        public SendMessage open(OpenBoard action) {
            return SendMessage.builder().chatId(CHAT_ID + "").text("guarded").build();
        }

        @OnCallback
        @Guarded(OtherGuard.class)
        public SendMessage count(CountList action) {
            return SendMessage.builder().chatId(CHAT_ID + "").text("counted").build();
        }
    }

    public static class MethodGuardedActions {

        @OnCallback
        @Guarded(AllowGuard.class)
        public SendMessage open(OpenBoard action) {
            return SendMessage.builder().chatId(CHAT_ID + "").text("guarded").build();
        }
    }

    public static class AllowGuard implements CommandGuard {

        @Override
        public Mono<Boolean> permits(GuardContext context) {
            return Mono.just(true);
        }
    }

    public static class OtherGuard implements CommandGuard {

        @Override
        public Mono<Boolean> permits(GuardContext context) {
            return Mono.just(true);
        }
    }
}
