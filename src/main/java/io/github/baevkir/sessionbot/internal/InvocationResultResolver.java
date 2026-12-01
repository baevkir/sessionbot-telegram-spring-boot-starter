package io.github.baevkir.sessionbot.internal;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.reactivestreams.Publisher;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Collection;

@Slf4j
@Getter
@NoArgsConstructor(access = AccessLevel.PRIVATE)
class InvocationResultResolver {
    private Object invocationResult;

    public static InvocationResultResolver of(Object invocationResult) {
        var resolver = new InvocationResultResolver();
        resolver.invocationResult = invocationResult;
        return resolver;
    }

    public Publisher<? extends PartialBotApiMethod<?>> resolve() {
        if (invocationResult == null) {
            return Mono.empty();
        }
        if (invocationResult instanceof Publisher) {
            return Flux.from((Publisher<?>) invocationResult).filter(this::isMethod).map(this::asMethod);
        }
        if (invocationResult instanceof Collection) {
            return Flux.fromIterable((Collection<?>) invocationResult).filter(this::isMethod).map(this::asMethod);
        }
        return isMethod(invocationResult) ? Mono.just(asMethod(invocationResult)) : Mono.empty();
    }

    /** A value that is not a Telegram method, such as the Message a MessageSender.send emits, is skipped. */
    private boolean isMethod(Object value) {
        if (value instanceof PartialBotApiMethod) {
            return true;
        }
        log.debug("Skipping a command result that is not a Telegram method: {}", value.getClass().getName());
        return false;
    }

    private PartialBotApiMethod<?> asMethod(Object value) {
        return (PartialBotApiMethod<?>) value;
    }
}
