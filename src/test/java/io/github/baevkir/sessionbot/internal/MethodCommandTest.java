package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.annotation.OnCommand;
import io.github.baevkir.sessionbot.fixtures.FixtureCommandConfig;
import io.github.baevkir.sessionbot.fixtures.TrainingCommands;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import reactor.core.publisher.Flux;

import java.util.Arrays;
import java.util.List;

import static io.github.baevkir.sessionbot.fixtures.Fixtures.CHAT_ID;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.buttonCommandWrapper;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.commandWrapper;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.messageUpdate;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.wrap;
import static org.assertj.core.api.Assertions.assertThat;

class MethodCommandTest {

    private AnnotationConfigApplicationContext context;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigApplicationContext();
        context.register(FixtureCommandConfig.class);
        context.refresh();
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void aCommandWithoutParametersRuns() {
        var conversation = ConversationState.forCommand(commandWrapper("/today"));
        assertThat(texts(process(command("today"), conversation))).containsExactly("today:tester");
        assertThat(conversation.getState()).isEqualTo(ContextState.close);
    }

    @Test
    void aMissingParameterIsAsked() {
        var command = command("train");
        var conversation = ConversationState.forCommand(commandWrapper("/train"));
        assertThat(texts(process(command, conversation))).isNotEmpty().noneMatch(text -> text.startsWith("train:"));
        assertThat(conversation.getState()).isEqualTo(ContextState.progress);

        conversation.addUpdate(wrap(messageUpdate(2, CHAT_ID, 101, "push")));
        assertThat(texts(process(command, conversation))).containsExactly("train:push");
    }

    @Test
    void aTypedArgumentRunsAtOnce() {
        var conversation = ConversationState.forCommand(commandWrapper("/train push"));
        assertThat(texts(process(command("train"), conversation))).containsExactly("train:push");
    }

    @Test
    void theBareOverloadRunsWithoutAnswers() {
        var conversation = ConversationState.forCommand(commandWrapper("/start"));
        assertThat(texts(process(command("start"), conversation))).containsExactly("start");
    }

    @Test
    void theOverloadWithAnArgumentRunsWithOne() {
        var conversation = ConversationState.forCommand(commandWrapper("/start ABC"));
        assertThat(texts(process(command("start"), conversation))).containsExactly("start:ABC");
    }

    @Test
    void extraTypedAnswersAreDropped() {
        var conversation = ConversationState.forCommand(commandWrapper("/today kitchen"));
        assertThat(texts(process(command("today"), conversation))).containsExactly("today:tester");
    }

    @Test
    void anOldButtonWithMoreAnswersRunsTheCommandAfresh() {
        var today = ConversationState.forCommand(buttonCommandWrapper("/today?module&5&mcp&on"));
        assertThat(texts(process(command("today"), today))).containsExactly("today:tester");

        var start = ConversationState.forCommand(buttonCommandWrapper("/start?a&b"));
        assertThat(texts(process(command("start"), start))).containsExactly("start");
    }

    @Test
    void anOldButtonOfACommandWithParametersAsksAfresh() {
        var command = command("train");
        var conversation = ConversationState.forCommand(buttonCommandWrapper("/train?buy&old"));
        assertThat(texts(process(command, conversation))).isNotEmpty().noneMatch(text -> text.startsWith("train:"));
        assertThat(conversation.getState()).isEqualTo(ContextState.progress);

        conversation.addUpdate(wrap(messageUpdate(2, CHAT_ID, 101, "push")));
        assertThat(texts(process(command, conversation))).containsExactly("train:push");
    }

    @Test
    void aRejectedAnswerIsAskedAgain() {
        var command = command("count");
        var conversation = ConversationState.forCommand(commandWrapper("/count"));
        assertThat(process(command, conversation)).isNotEmpty();

        conversation.addUpdate(wrap(messageUpdate(2, CHAT_ID, 101, "abc")));
        assertThat(texts(process(command, conversation))).singleElement().asString()
            .contains("Please enter a valid value");
        assertThat(conversation.getState()).isEqualTo(ContextState.progress);

        conversation.addUpdate(wrap(messageUpdate(3, CHAT_ID, 102, "3")));
        assertThat(texts(process(command, conversation))).containsExactly("count:3");
    }

    @Test
    void aRecordIsAskedAndBuilt() {
        var command = command("plan");
        var conversation = ConversationState.forCommand(commandWrapper("/plan"));
        assertThat(texts(process(command, conversation))).isNotEmpty().noneMatch(text -> text.startsWith("plan:"));
        assertThat(conversation.getState()).isEqualTo(ContextState.progress);

        conversation.addUpdate(wrap(messageUpdate(2, CHAT_ID, 101, "push")));
        assertThat(texts(process(command, conversation))).isNotEmpty().noneMatch(text -> text.startsWith("plan:"));

        conversation.addUpdate(wrap(messageUpdate(3, CHAT_ID, 102, "4")));
        assertThat(texts(process(command, conversation))).containsExactly("plan:push/4");
    }

    @Test
    void aTypedRecordRunsAtOnce() {
        var conversation = ConversationState.forCommand(commandWrapper("/plan?push&4"));
        assertThat(texts(process(command("plan"), conversation))).containsExactly("plan:push/4");
    }

    @Test
    void describesItselfFromItsAnnotations() {
        var start = command("start");
        assertThat(start.getCommandIdentifier()).isEqualTo("start");
        assertThat(start.getDescription(null)).isEqualTo("Join the bot");
        assertThat(start.hidden()).isFalse();
        assertThat(start.ephemeral()).isFalse();

        var secret = command("secret");
        assertThat(secret.hidden()).isTrue();
        assertThat(secret.ephemeral()).isTrue();
    }

    private MethodCommand command(String name) {
        var methods = Arrays.stream(TrainingCommands.class.getMethods())
            .filter(method -> method.isAnnotationPresent(OnCommand.class)
                && method.getAnnotation(OnCommand.class).value().equals(name))
            .toList();
        return new MethodCommand(new TrainingCommands(), name, methods, context, true);
    }

    private static List<PartialBotApiMethod<?>> process(MethodCommand command, ConversationState conversation) {
        return Flux.from(command.process(conversation)).<PartialBotApiMethod<?>>map(method -> method)
            .collectList()
            .block();
    }

    private static List<String> texts(List<PartialBotApiMethod<?>> results) {
        return results.stream()
            .filter(SendMessage.class::isInstance)
            .map(message -> ((SendMessage) message).getText())
            .toList();
    }
}
