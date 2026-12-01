package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.List;

class InvocationResultResolverTest {

    private final SendMessage before = SendMessage.builder().chatId("42").text("before").build();
    private final SendMessage after = SendMessage.builder().chatId("42").text("after").build();
    private final Message message = Fixtures.message(42, 500, "sent");

    @DisplayName("a publisher's elements that are not Telegram methods are skipped, the methods kept in order")
    @Test
    void skipsElementsThatAreNotTelegramMethods() {
        var resolved = InvocationResultResolver.of(Flux.just(before, message, Boolean.TRUE, List.of(message), after))
            .resolve();

        StepVerifier.create(Flux.<PartialBotApiMethod<?>>from(resolved)).expectNext(before, after).verifyComplete();
    }

    @DisplayName("a collection keeps its methods in order and skips the rest")
    @Test
    void aCollectionKeepsItsMethodsInOrder() {
        StepVerifier.create(Flux.<PartialBotApiMethod<?>>from(InvocationResultResolver.of(List.of(before, message, after)).resolve()))
            .expectNext(before, after)
            .verifyComplete();
    }

    @DisplayName("a single value that is not a Telegram method resolves to nothing")
    @Test
    void aSingleValueThatIsNotAMethodResolvesToNothing() {
        StepVerifier.create(InvocationResultResolver.of(message).resolve()).verifyComplete();
    }
}
