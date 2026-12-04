package io.github.baevkir.sessionbot.internal;

import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.longpolling.TelegramBotsLongPollingApplication;
import org.telegram.telegrambots.longpolling.interfaces.LongPollingUpdateConsumer;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BotRegistrationTest {

    private final TelegramBotsLongPollingApplication application = mock(TelegramBotsLongPollingApplication.class);
    private final LongPollingUpdateConsumer bot = mock(LongPollingUpdateConsumer.class);

    @Test
    void startRegistersTheBot() throws TelegramApiException {
        var registration = new BotRegistration(application, "token", bot);
        assertThat(registration.isRunning()).isFalse();

        registration.start();

        verify(application).registerBot("token", bot);
        assertThat(registration.isRunning()).isTrue();
        registration.stop();
        assertThat(registration.isRunning()).isFalse();
    }

    @Test
    void stopUnregistersTheBotBeforeTheBeansAreDestroyed() throws TelegramApiException {
        var registration = new BotRegistration(application, "token", bot);
        registration.start();

        registration.stop();

        verify(application).unregisterBot("token");
        assertThat(registration.isRunning()).isFalse();
    }

    @Test
    void aRefusedUnregistrationStillStops() throws TelegramApiException {
        doThrow(new TelegramApiException("gone")).when(application).unregisterBot("token");
        var registration = new BotRegistration(application, "token", bot);
        registration.start();

        registration.stop();

        assertThat(registration.isRunning()).isFalse();
    }

    @Test
    void aRefusedRegistrationFailsStartup() throws TelegramApiException {
        when(application.registerBot("token", bot)).thenThrow(new TelegramApiException("refused"));
        var registration = new BotRegistration(application, "token", bot);

        assertThatThrownBy(registration::start)
            .isInstanceOf(IllegalStateException.class)
            .hasCauseInstanceOf(TelegramApiException.class);
        assertThat(registration.isRunning()).isFalse();
    }
}
