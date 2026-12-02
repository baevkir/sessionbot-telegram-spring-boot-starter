package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageExecutor;
import lombok.extern.slf4j.Slf4j;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;

import java.io.Serializable;

/** Without a token: sends nothing and returns {@code null}. */
@Slf4j
public class OfflineMessageExecutor implements MessageExecutor {

    @Override
    public <T extends Serializable> T execute(PartialBotApiMethod<T> message) {
        log.debug("Offline, not sent: {}", message.getMethod());
        return null;
    }
}
