package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.guard.GuardDeniedHandler;
import io.github.baevkir.sessionbot.CommandContext;
import org.reactivestreams.Publisher;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import reactor.core.publisher.Flux;

/**
 * The default {@link GuardDeniedHandler}: the same {@code /help} an unknown command gets. A group's typed command that
 * names no bot gets nothing, as an unknown one does there, since it may be meant for another bot.
 */
public class HelpGuardDeniedHandler implements GuardDeniedHandler {

    private final HelpCommand helpCommand;

    public HelpGuardDeniedHandler(HelpCommand helpCommand) {
        this.helpCommand = helpCommand;
    }

    @Override
    public Publisher<? extends PartialBotApiMethod<?>> onDenied(CommandContext context) {
        var command = context.getCommandUpdate();
        if (command != null && command.getUpdate().hasMessage() && GroupChats.isGroup(command.getChatType())
            && command.getAddressee().isEmpty()) {
            return Flux.empty();
        }
        return helpCommand.render(context);
    }
}
