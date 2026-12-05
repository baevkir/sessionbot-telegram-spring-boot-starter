package io.github.baevkir.sessionbot.internal;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;
import org.telegram.telegrambots.longpolling.TelegramBotsLongPollingApplication;
import org.telegram.telegrambots.longpolling.interfaces.LongPollingUpdateConsumer;
import org.telegram.telegrambots.meta.TelegramUrl;
import org.telegram.telegrambots.meta.api.methods.updates.GetUpdates;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import java.util.function.Function;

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
    private final Function<Integer, GetUpdates> getUpdates;
    private volatile boolean running;

    /** {@code getUpdates} builds each poll's request from the last update's id, as telegrambots' generators do. */
    public BotRegistration(TelegramBotsLongPollingApplication application, String token, LongPollingUpdateConsumer bot,
                           Function<Integer, GetUpdates> getUpdates) {
        this.application = application;
        this.token = token;
        this.bot = bot;
        this.getUpdates = getUpdates;
    }

    @Override
    public void start() {
        try {
            application.registerBot(token, () -> TelegramUrl.DEFAULT_URL, getUpdates, bot);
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
