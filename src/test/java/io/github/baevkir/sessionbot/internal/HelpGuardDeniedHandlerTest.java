package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Locale;

class HelpGuardDeniedHandlerTest {

    private final HelpGuardDeniedHandler denied =
        new HelpGuardDeniedHandler(new HelpCommand(List.of(), Fixtures.labels(Locale.ENGLISH)));

    @Test
    void aDeniedCommandForNoBotInAGroupGetsNothing() {
        var command = Fixtures.groupMessageUpdate(1, 100, Fixtures.alice(), "/secret");

        StepVerifier.create(denied.onDenied(contextOf(command))).verifyComplete();
    }

    @Test
    void aDeniedCommandForThisBotInAGroupGetsHelp() {
        var context = contextOf(Fixtures.groupMessageUpdate(1, 100, Fixtures.alice(), "/secret@TestBot"));

        StepVerifier.create(denied.onDenied(context))
            .expectNextMatches(SendMessage.class::isInstance)
            .verifyComplete();
    }

    @Test
    void aDeniedCommandInAPrivateChatGetsHelp() {
        StepVerifier.create(denied.onDenied(contextOf(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "/secret"))))
            .expectNextMatches(SendMessage.class::isInstance)
            .verifyComplete();
    }

    @Test
    void aDeniedTapInAGroupGetsHelp() {
        StepVerifier.create(denied.onDenied(contextOf(Fixtures.groupTapUpdate(1, 600, Fixtures.alice(), "/secret"))))
            .expectNextMatches(SendMessage.class::isInstance)
            .verifyComplete();
    }

    private static ConversationState contextOf(Update update) {
        return ConversationState.forCommand(Fixtures.wrap(update));
    }
}
