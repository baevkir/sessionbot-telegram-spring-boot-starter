package io.github.baevkir.sessionbot.autoconfigure;

import io.github.baevkir.sessionbot.EphemeralMessages;
import io.github.baevkir.sessionbot.FileDownloader;
import io.github.baevkir.sessionbot.MessageExecutor;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.OutboundMessageBus;
import io.github.baevkir.sessionbot.i18n.BotLabels;
import io.github.baevkir.sessionbot.internal.CommandsSessionBot;
import io.github.baevkir.sessionbot.internal.EphemeralTimers;
import io.github.baevkir.sessionbot.internal.ExecutorMessageSender;
import io.github.baevkir.sessionbot.internal.OfflineCommandMenuService;
import io.github.baevkir.sessionbot.internal.OfflineFileDownloader;
import io.github.baevkir.sessionbot.internal.OfflineMessageExecutor;
import io.github.baevkir.sessionbot.internal.OfflineMessageSender;
import io.github.baevkir.sessionbot.internal.OfflineOutboundMessageBus;
import io.github.baevkir.sessionbot.internal.SinkOutboundMessageBus;
import io.github.baevkir.sessionbot.internal.TimedEphemeralMessages;
import io.github.baevkir.sessionbot.menu.CommandMenuService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.telegram.telegrambots.longpolling.TelegramBotsLongPollingApplication;
import org.telegram.telegrambots.meta.generics.TelegramClient;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class SessionBotOfflineAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(SessionBotAutoConfiguration.class,
                    SessionBotOfflineAutoConfiguration.class));

    @DisplayName("without a token the offline beans start, and nothing that talks to Telegram")
    @Test
    void withoutATokenTheOfflineBeansStart() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(MessageExecutor.class)).isInstanceOf(OfflineMessageExecutor.class);
            assertThat(context.getBean(MessageSender.class)).isInstanceOf(OfflineMessageSender.class);
            assertThat(context.getBean(EphemeralMessages.class)).isInstanceOf(TimedEphemeralMessages.class);
            assertThat(context.getBean(OutboundMessageBus.class)).isInstanceOf(OfflineOutboundMessageBus.class);
            assertThat(context.getBean(CommandMenuService.class)).isInstanceOf(OfflineCommandMenuService.class);
            assertThat(context.getBean(FileDownloader.class)).isInstanceOf(OfflineFileDownloader.class);
            assertThat(context).hasSingleBean(BotLabels.class);
            assertThat(context).doesNotHaveBean(TelegramClient.class);
            assertThat(context).doesNotHaveBean(CommandsSessionBot.class);
            assertThat(context).doesNotHaveBean(TelegramBotsLongPollingApplication.class);
        });
    }

    @DisplayName("a token without a bot username is offline too")
    @Test
    void aTokenWithoutABotUsernameIsOffline() {
        runner.withPropertyValues("sessionbot.telegram.token=test-token").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(MessageSender.class)).isInstanceOf(OfflineMessageSender.class);
            assertThat(context).doesNotHaveBean(CommandsSessionBot.class);
        });
    }

    @DisplayName("with both properties no offline bean starts")
    @Test
    void withBothPropertiesNoOfflineBeanStarts() {
        runner.withPropertyValues(
                        "sessionbot.telegram.token=test-token",
                        "sessionbot.telegram.bot-username=test-bot")
                .withBean(TelegramClient.class, () -> Mockito.mock(TelegramClient.class))
                .withBean(TelegramBotsLongPollingApplication.class,
                        () -> Mockito.mock(TelegramBotsLongPollingApplication.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(MessageSender.class)).isInstanceOf(ExecutorMessageSender.class);
                    assertThat(context.getBean(OutboundMessageBus.class)).isInstanceOf(SinkOutboundMessageBus.class);
                    assertThat(context).hasSingleBean(CommandsSessionBot.class);
                    assertThat(context).hasSingleBean(BotLabels.class);
                });
    }

    @DisplayName("an app's own executor wins offline")
    @Test
    void anAppsOwnExecutorWinsOffline() {
        MessageExecutor custom = Mockito.mock(MessageExecutor.class);

        runner.withBean(MessageExecutor.class, () -> custom).run(context -> {
            assertThat(context).hasSingleBean(MessageExecutor.class);
            assertThat(context.getBean(MessageExecutor.class)).isSameAs(custom);
        });
    }

    @DisplayName("the offline close row carries the close caption")
    @Test
    void theOfflineCloseRowCarriesTheCaption() {
        runner.run(context -> assertThat(context.getBean(EphemeralMessages.class).closeRow())
                .singleElement()
                .satisfies(close -> {
                    assertThat(close.getText()).isEqualTo("Close");
                    assertThat(close.getCallbackData()).isEqualTo(EphemeralTimers.CLOSE_DATA);
                }));
    }

    @DisplayName("an offline context warns that nothing is sent")
    @Test
    void anOfflineContextWarns(CapturedOutput output) {
        runner.run(context -> assertThat(context).hasNotFailed());

        assertThat(output).contains("nothing is sent to Telegram");
    }

    @DisplayName("a blank token is no token: the context is offline")
    @Test
    void aBlankTokenIsOffline() {
        withoutNetwork().withPropertyValues("sessionbot.telegram.token=   ", "sessionbot.telegram.bot-username=test-bot")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(MessageSender.class)).isInstanceOf(OfflineMessageSender.class);
                    assertThat(context).doesNotHaveBean(CommandsSessionBot.class);
                });
    }

    @DisplayName("a blank bot username keeps the context offline")
    @Test
    void aBlankBotUsernameIsOffline() {
        withoutNetwork().withPropertyValues("sessionbot.telegram.token=test-token", "sessionbot.telegram.bot-username=")
                .run(context -> {
                    assertThat(context.getBean(MessageSender.class)).isInstanceOf(OfflineMessageSender.class);
                    assertThat(context).doesNotHaveBean(CommandsSessionBot.class);
                });
    }

    @DisplayName("a token of false keeps the context offline, as before")
    @Test
    void falseIsOffline() {
        withoutNetwork().withPropertyValues("sessionbot.telegram.token=false", "sessionbot.telegram.bot-username=test-bot")
                .run(context -> {
                    assertThat(context.getBean(MessageSender.class)).isInstanceOf(OfflineMessageSender.class);
                    assertThat(context).doesNotHaveBean(CommandsSessionBot.class);
                });
    }

    @DisplayName("@ConditionalOnSessionBot follows whether the bot starts")
    @Test
    void conditionalOnSessionBotFollowsTheBot() {
        var runner = withoutNetwork().withUserConfiguration(BotOnly.class);

        runner.withPropertyValues("sessionbot.telegram.token=test-token", "sessionbot.telegram.bot-username=test-bot")
                .run(context -> assertThat(context).hasBean("botOnly"));
        runner.withPropertyValues("sessionbot.telegram.token=   ", "sessionbot.telegram.bot-username=test-bot")
                .run(context -> assertThat(context).doesNotHaveBean("botOnly"));
    }

    /** The two network beans mocked, so a context that goes online by mistake never reaches Telegram. */
    private ApplicationContextRunner withoutNetwork() {
        return runner
                .withBean(TelegramClient.class, () -> Mockito.mock(TelegramClient.class))
                .withBean(TelegramBotsLongPollingApplication.class,
                        () -> Mockito.mock(TelegramBotsLongPollingApplication.class));
    }

    @Configuration(proxyBeanMethods = false)
    static class BotOnly {

        @Bean
        @ConditionalOnSessionBot
        String botOnly() {
            return "bot";
        }
    }
}
