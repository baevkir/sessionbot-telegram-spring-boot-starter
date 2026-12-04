package io.github.baevkir.sessionbot.internal;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;
import org.telegram.telegrambots.longpolling.TelegramBotsLongPollingApplication;
import org.telegram.telegrambots.longpolling.interfaces.LongPollingUpdateConsumer;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

/**
 * Registers the bot for long polling once the context has started, after the {@code @OnCallback}
 * handlers are registered, so the first update finds every action. It unregisters the bot when the
 * context stops, before any bean is destroyed, so no update arrives after the bot's pipeline is gone.
 */
@Slf4j
public class BotRegistration implements SmartLifecycle {

    private final TelegramBotsLongPollingApplication application;
    private final String token;
    private final LongPollingUpdateConsumer bot;
    private volatile boolean running;

    public BotRegistration(TelegramBotsLongPollingApplication application, String token, LongPollingUpdateConsumer bot) {
        this.application = application;
        this.token = token;
        this.bot = bot;
    }

    @Override
    public void start() {
        try {
            application.registerBot(token, bot);
        } catch (TelegramApiException ex) {
            throw new IllegalStateException("The bot could not be registered for long polling", ex);
        }
        running = true;
    }

    @Override
    public void stop() {
        try {
            application.unregisterBot(token);
        } catch (TelegramApiException ex) {
            log.warn("The bot could not be unregistered from long polling", ex);
        }
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
