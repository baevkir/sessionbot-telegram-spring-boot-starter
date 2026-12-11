package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageExecutor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;
import org.telegram.telegrambots.meta.api.methods.commands.SetMyCommands;

/**
 * Sets the menu every chat sees once the context has started: after the {@code @OnCommand} methods are
 * registered, which happens once the singletons exist. A refused menu is logged and the bot goes on.
 */
@Slf4j
public class DefaultMenu implements SmartLifecycle {
    private final CommandsFactory commandsFactory;
    private final MessageExecutor messageExecutor;
    private volatile boolean running;

    public DefaultMenu(CommandsFactory commandsFactory, MessageExecutor messageExecutor) {
        this.commandsFactory = commandsFactory;
        this.messageExecutor = messageExecutor;
    }

    @Override
    public void start() {
        try {
            messageExecutor.execute(SetMyCommands.builder()
                .commands(CommandMenus.defaultCommands(commandsFactory.getCommands()))
                .build());
        } catch (RuntimeException ex) {
            log.error("The default command menu could not be set", ex);
        }
        running = true;
    }

    @Override
    public void stop() {
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** A paused context keeps its menu, so restarting it, as Spring's test context cache does, sends none. */
    @Override
    public boolean isPauseable() {
        return false;
    }
}
