package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageExecutor;
import io.github.baevkir.sessionbot.annotation.OnCommand;
import io.github.baevkir.sessionbot.fixtures.FixtureCommandConfig;
import io.github.baevkir.sessionbot.fixtures.TrainingCommands;
import io.github.baevkir.sessionbot.i18n.BotLabels;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.telegram.telegrambots.meta.api.methods.commands.SetMyCommands;
import org.telegram.telegrambots.meta.api.objects.commands.BotCommand;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

class DefaultMenuTest {

    private AnnotationConfigApplicationContext context;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigApplicationContext();
        context.register(FixtureCommandConfig.class);
        context.refresh();
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void startSendsTheMenuOnce() {
        var help = new HelpCommand(new ArrayList<>(), context.getBean(BotLabels.class));
        var commands = new CommandsFactory(help, help.getBotCommands());
        commands.start();
        commands.registerCommands(List.of(today()));
        var executor = Mockito.mock(MessageExecutor.class);
        var menu = new DefaultMenu(commands, executor);

        menu.start();

        var sent = ArgumentCaptor.forClass(SetMyCommands.class);
        verify(executor).execute(sent.capture());
        assertThat(sent.getValue().getCommands()).extracting(BotCommand::getCommand).containsExactly("help", "today");
        assertThat(menu.isRunning()).isTrue();
    }

    private MethodCommand today() {
        var methods = Arrays.stream(TrainingCommands.class.getMethods())
            .filter(method -> method.isAnnotationPresent(OnCommand.class)
                && method.getAnnotation(OnCommand.class).value().equals("today"))
            .toList();
        return new MethodCommand(new TrainingCommands(), "today", methods, context, true);
    }
}
