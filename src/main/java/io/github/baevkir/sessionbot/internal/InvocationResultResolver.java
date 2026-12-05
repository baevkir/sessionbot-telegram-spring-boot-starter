package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.screen.Response;
import io.github.baevkir.sessionbot.screen.Screen;
import lombok.extern.slf4j.Slf4j;
import org.reactivestreams.Publisher;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Collection;
import java.util.function.Function;

/**
 * A command's result as the Telegram methods to send: a method as is, a {@link Screen} as
 * {@code Response.onCard(screen)}, a {@link Response} through {@code responses}; a publisher or a collection element
 * by element, in order. Anything else, such as the Message a MessageSender.send emits, is skipped.
 */
@Slf4j
class InvocationResultResolver {

    private final Object invocationResult;
    private final Function<Response, Publisher<? extends PartialBotApiMethod<?>>> responses;

    private InvocationResultResolver(Object invocationResult,
                                     Function<Response, Publisher<? extends PartialBotApiMethod<?>>> responses) {
        this.invocationResult = invocationResult;
        this.responses = responses;
    }

    public static InvocationResultResolver of(Object invocationResult,
                                              Function<Response, Publisher<? extends PartialBotApiMethod<?>>> responses) {
        return new InvocationResultResolver(invocationResult, responses);
    }

    public Publisher<? extends PartialBotApiMethod<?>> resolve() {
        return switch (invocationResult) {
            case null -> Mono.empty();
            case Publisher<?> publisher -> Flux.from(publisher).concatMap(this::resolved);
            case Collection<?> collection -> Flux.fromIterable(collection).concatMap(this::resolved);
            default -> resolved(invocationResult);
        };
    }

    private Flux<PartialBotApiMethod<?>> resolved(Object value) {
        return switch (value) {
            case PartialBotApiMethod<?> method -> Flux.just(method);
            case Screen screen -> Flux.from(responses.apply(Response.onCard(screen)));
            case Response response -> Flux.from(responses.apply(response));
            default -> {
                log.debug("Skipping a command result that is not a Telegram method: {}", value.getClass().getName());
                yield Flux.empty();
            }
        };
    }
}
