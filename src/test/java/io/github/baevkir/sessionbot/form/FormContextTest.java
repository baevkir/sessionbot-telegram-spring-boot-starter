package io.github.baevkir.sessionbot.form;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.UpdateWrapper;
import io.github.baevkir.sessionbot.annotation.CallbackAction;
import io.github.baevkir.sessionbot.annotation.Form;
import io.github.baevkir.sessionbot.annotation.OnCallback;
import io.github.baevkir.sessionbot.annotation.OnCommand;
import io.github.baevkir.sessionbot.annotation.Parameter;
import io.github.baevkir.sessionbot.annotation.ShowWhen;
import io.github.baevkir.sessionbot.fixtures.FixtureCommandConfig;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import io.github.baevkir.sessionbot.internal.ActionCommand;
import io.github.baevkir.sessionbot.internal.ActionType;
import io.github.baevkir.sessionbot.internal.ConversationState;
import io.github.baevkir.sessionbot.internal.DispatcherBotCommand;
import io.github.baevkir.sessionbot.internal.MethodCommand;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** {@link FormContext} as a card's beans and options providers read it. */
class FormContextTest {

    private AnnotationConfigApplicationContext springContext;

    @BeforeEach
    void setUp() {
        springContext = new AnnotationConfigApplicationContext();
        springContext.register(FixtureCommandConfig.class);
        springContext.registerBean(Never.class, Never::new);
        springContext.registerBean(Capture.class, Capture::new);
        springContext.refresh();
    }

    @AfterEach
    void tearDown() {
        springContext.close();
    }

    @Test
    void answerReadsTheRawAnswerByPath() {
        var form = shown(Fixtures.commandWrapper("/plan?Milk"));

        assertThat(form.answer("title")).contains("Milk");
        assertThat(form.answer("reward.amount")).isEmpty();
    }

    @Test
    void valueConvertsItAsTheRecordWill() {
        var form = shown(Fixtures.commandWrapper("/plan?Milk&&&5"));

        assertThat(form.value("reward.amount", Integer.class)).contains(5);
    }

    @Test
    void aValueThatDoesNotConvertReadsEmpty() {
        var form = shown(Fixtures.commandWrapper("/plan?Milk&&&5"));
        ((ConversationState) form.context()).write(3, List.of("abc"));

        assertThat(form.value("reward.amount", Integer.class)).isEmpty();
        assertThat(form.answer("reward.amount")).contains("abc");
    }

    @Test
    void aMemberHiddenEarlierReadsEmpty() {
        var form = shown(Fixtures.commandWrapper("/plan?Milk&hush"));

        assertThat(springContext.getBean(Capture.class).secret.get()).isEmpty();
        assertThat(form.answer("secret")).isEmpty();
        assertThat(form.answer("title")).contains("Milk");
    }

    @Test
    void actionReadsTheOpeningAction() throws Exception {
        var method = Picks.class.getMethod("pick", Pick.class, Plan.class);
        var command = new ActionCommand(new Picks(), method, ActionType.of(Pick.class), springContext);

        var form = shown(command, Fixtures.answerWrapper(1, 500, "/pick?7"));

        assertThat(form.action(Pick.class)).contains(new Pick(7));
        assertThat(form.action(String.class)).isEmpty();
    }

    @Test
    void ofIsEmptyOutsideACard() {
        assertThat(FormContext.of(ConversationState.forCommand(Fixtures.commandWrapper("/plan?Milk")))).isEmpty();
        assertThat(FormContext.of(mock(CommandContext.class))).isEmpty();
    }

    private FormContext shown(UpdateWrapper command) {
        var methods = List.of(PlanCommands.class.getMethods()).stream()
            .filter(candidate -> candidate.isAnnotationPresent(OnCommand.class))
            .toList();
        return shown(new MethodCommand(new PlanCommands(), "plan", methods, springContext, true), command);
    }

    /** The card's context once the command's first step has drawn it. */
    private static FormContext shown(DispatcherBotCommand command, UpdateWrapper update) {
        var conversation = ConversationState.forCommand(update);
        Flux.from(command.process(conversation)).collectList().block(Duration.ofSeconds(5));
        return FormContext.of(conversation).orElseThrow();
    }

    @Form(layout = Form.Layout.CARD, title = "Plan")
    public record Plan(@Parameter(displayName = "Title") String title,
                       @Parameter(displayName = "Secret", required = false) @ShowWhen(Never.class) String secret,
                       @Parameter(displayName = "Note", required = false) @ShowWhen(Capture.class) String note,
                       Reward reward) {
    }

    public record Reward(@Parameter(displayName = "Amount", required = false) Integer amount) {
    }

    @CallbackAction("pick")
    public record Pick(int id) {
    }

    public static class Never implements FormCondition {

        @Override
        public Mono<Boolean> test(FormContext form) {
            return Mono.just(false);
        }
    }

    /** Shows its field, keeping what the secret read while it was evaluated. */
    public static class Capture implements FormCondition {

        private final AtomicReference<Optional<String>> secret = new AtomicReference<>();

        @Override
        public Mono<Boolean> test(FormContext form) {
            secret.set(form.answer("secret"));
            return Mono.just(true);
        }
    }

    public static class PlanCommands {

        @OnCommand(value = "plan", description = "Plan a task")
        public SendMessage plan(Plan plan, String chatId) {
            return SendMessage.builder().chatId(chatId).text("saved " + plan).build();
        }
    }

    public static class Picks {

        @OnCallback
        public SendMessage pick(Pick pick, Plan plan) {
            return SendMessage.builder().chatId(Fixtures.CHAT_ID).text("saved " + plan).build();
        }
    }
}
