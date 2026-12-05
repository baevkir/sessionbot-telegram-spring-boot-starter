package io.github.baevkir.sessionbot.internal;

import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.longpolling.TelegramBotsLongPollingApplication;
import org.telegram.telegrambots.longpolling.interfaces.LongPollingUpdateConsumer;
import org.telegram.telegrambots.meta.api.methods.updates.GetUpdates;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BotRegistrationTest {

    private final TelegramBotsLongPollingApplication application = mock(TelegramBotsLongPollingApplication.class);
    private final LongPollingUpdateConsumer bot = mock(LongPollingUpdateConsumer.class);
    private final Function<Integer, GetUpdates> getUpdates = offset -> GetUpdates.builder().offset(offset).build();

    @Test
    void startRegistersTheBot() throws TelegramApiException {
        var registration = new BotRegistration(application, "token", bot, getUpdates);
        assertThat(registration.isRunning()).isFalse();

        registration.start();

        verify(application).registerBot(eq("token"), any(), same(getUpdates), same(bot));
        assertThat(registration.isRunning()).isTrue();
        registration.stop();
        assertThat(registration.isRunning()).isFalse();
    }

    @Test
    void stopUnregistersTheBotBeforeTheBeansAreDestroyed() throws TelegramApiException {
        var registration = new BotRegistration(application, "token", bot, getUpdates);
        registration.start();

        registration.stop();

        verify(application).unregisterBot("token");
        assertThat(registration.isRunning()).isFalse();
    }

    @Test
    void aRefusedUnregistrationStillStops() throws TelegramApiException {
        doThrow(new TelegramApiException("gone")).when(application).unregisterBot("token");
        var registration = new BotRegistration(application, "token", bot, getUpdates);
        registration.start();

        registration.stop();

        assertThat(registration.isRunning()).isFalse();
    }

    @Test
    void aRefusedRegistrationFailsStartup() throws TelegramApiException {
        when(application.registerBot(eq("token"), any(), same(getUpdates), same(bot)))
            .thenThrow(new TelegramApiException("refused"));
        var registration = new BotRegistration(application, "token", bot, getUpdates);

        assertThatThrownBy(registration::start)
            .isInstanceOf(IllegalStateException.class)
            .hasCauseInstanceOf(TelegramApiException.class);
        assertThat(registration.isRunning()).isFalse();
    }
}
