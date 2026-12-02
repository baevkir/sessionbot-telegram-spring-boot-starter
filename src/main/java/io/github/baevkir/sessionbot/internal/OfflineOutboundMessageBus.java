package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.OutboundMessageBus;
import lombok.extern.slf4j.Slf4j;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import reactor.core.publisher.Flux;

/** Without a token: drops what it is sent, so nothing piles up waiting for a bot that never starts. */
@Slf4j
public class OfflineOutboundMessageBus implements OutboundMessageBus {

    @Override
    public void send(PartialBotApiMethod<?> message) {
        log.debug("Offline, dropped: {}", message.getMethod());
    }

    @Override
    public Flux<PartialBotApiMethod<?>> messages() {
        return Flux.empty();
    }
}
