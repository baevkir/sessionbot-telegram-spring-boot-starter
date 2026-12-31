package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.CommandBuilder;
import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.guard.GuardContext;
import io.github.baevkir.sessionbot.i18n.BotLabels;
import io.github.baevkir.sessionbot.screen.Button;
import io.github.baevkir.sessionbot.screen.Keyboard;
import io.github.baevkir.sessionbot.screen.Screen;
import io.github.baevkir.sessionbot.text.Text;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The home card: the label {@code home.title} over a button for each command the menu lists for the viewer that names
 * one, in menu order. A tap on a button starts its command as if it were typed.
 */
public final class HomeCard {

    private static final int PER_ROW = 2;

    private final Supplier<List<RegisteredCommand>> commands;
    private final BotLabels labels;

    /** Takes the commands on each use, since the {@code @OnCommand} ones are registered after the singletons. */
    public HomeCard(Supplier<List<RegisteredCommand>> commands, BotLabels labels) {
        this.commands = commands;
        this.labels = labels;
    }

    /** The card for the context's member; empty when no command they may use has a button. */
    public Mono<Optional<Screen>> screen(CommandContext context) {
        return Flux.fromIterable(commands.get())
            .filter(command -> !command.hidden() && StringUtils.hasText(command.button()))
            .concatMap(command -> CommandGuards.permits(command, GuardContext.of(context, command.getCommandIdentifier()))
                .filter(Boolean::booleanValue)
                .map(permitted -> Button.data(command.button(),
                    CommandBuilder.create().command(command.getCommandIdentifier()).build())))
            .collectList()
            .map(buttons -> buttons.isEmpty()
                ? Optional.empty()
                : Optional.of(Screen.of(Text.of(labels.homeTitle(context))).keyboard(Keyboard.of().grid(PER_ROW, buttons))));
    }
}
