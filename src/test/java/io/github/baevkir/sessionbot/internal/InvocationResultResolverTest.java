package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import io.github.baevkir.sessionbot.screen.Response;
import io.github.baevkir.sessionbot.screen.Screen;
import io.github.baevkir.sessionbot.text.Text;
import org.reactivestreams.Publisher;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

class InvocationResultResolverTest {

    private static final Function<Response, Publisher<? extends PartialBotApiMethod<?>>> NO_RESPONSES =
        response -> Flux.empty();

    private final SendMessage before = SendMessage.builder().chatId("42").text("before").build();
    private final SendMessage after = SendMessage.builder().chatId("42").text("after").build();
    private final Message message = Fixtures.message(42, 500, "sent");

    @DisplayName("a publisher's elements that are not Telegram methods are skipped, the methods kept in order")
    @Test
    void skipsElementsThatAreNotTelegramMethods() {
        var resolved = InvocationResultResolver.of(Flux.just(before, message, Boolean.TRUE, List.of(message), after), NO_RESPONSES)
            .resolve();

        StepVerifier.create(Flux.<PartialBotApiMethod<?>>from(resolved)).expectNext(before, after).verifyComplete();
    }

    @DisplayName("a collection keeps its methods in order and skips the rest")
    @Test
    void aCollectionKeepsItsMethodsInOrder() {
        StepVerifier.create(Flux.<PartialBotApiMethod<?>>from(InvocationResultResolver.of(List.of(before, message, after), NO_RESPONSES).resolve()))
            .expectNext(before, after)
            .verifyComplete();
    }

    @DisplayName("a single value that is not a Telegram method resolves to nothing")
    @Test
    void aSingleValueThatIsNotAMethodResolvesToNothing() {
        StepVerifier.create(InvocationResultResolver.of(message, NO_RESPONSES).resolve()).verifyComplete();
    }

    @Test
    void aScreenIsShownOnTheCard() {
        var screen = Screen.of(Text.of("Card"));
        var seen = new ArrayList<Response>();

        StepVerifier.create(InvocationResultResolver.of(screen, response -> {
            seen.add(response);
            return Flux.empty();
        }).resolve()).verifyComplete();

        assertThat(seen).containsExactly(Response.onCard(screen));
    }

    @Test
    void mixedResultsKeepTheirOrder() {
        var toast = AnswerCallbackQuery.builder().callbackQueryId("cb-1").text("Saved").build();
        var response = Response.empty().toast("Saved");

        var resolved = InvocationResultResolver.of(Flux.just(before, Screen.of(Text.of("Card")), response, after),
            given -> given.equals(response) ? Flux.just(toast) : Flux.empty()).resolve();

        StepVerifier.create(Flux.<PartialBotApiMethod<?>>from(resolved)).expectNext(before, toast, after).verifyComplete();
    }
}
