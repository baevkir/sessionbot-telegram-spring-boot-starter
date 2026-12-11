package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.annotation.BotCommand;
import io.github.baevkir.sessionbot.i18n.BotLabels;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.ApplicationContext;

import java.util.List;

/**
 * The bot's startup checks of its commands, {@code @OnCommand} methods and {@code @OnCallback} actions, for a
 * context without a token: the same objects, built the same way, then dropped. Guards and options providers are not
 * looked up, since a test context may lack beans the bot has, so only a mistake in the code fails the context.
 */
public class CommandChecks implements SmartInitializingSingleton {

    private final ApplicationContext applicationContext;
    private final BotLabels botLabels;

    public CommandChecks(ApplicationContext applicationContext, BotLabels botLabels) {
        this.applicationContext = applicationContext;
        this.botLabels = botLabels;
    }

    @Override
    public void afterSingletonsInstantiated() {
        List<RegisteredCommand> commands = applicationContext.getBeansWithAnnotation(BotCommand.class).values().stream()
            .<RegisteredCommand>map(handler -> new DispatcherBotCommand(handler, applicationContext, false))
            .toList();
        var helpCommand = new HelpCommand(commands, botLabels);
        var commandsFactory = new CommandsFactory(helpCommand, helpCommand.getBotCommands());
        commandsFactory.start();
        new HandlerMethods(applicationContext, commandsFactory, false).afterSingletonsInstantiated();
    }
}
