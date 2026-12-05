package io.github.baevkir.sessionbot.autoconfigure;

import io.github.baevkir.sessionbot.TemporaryMessages;
import io.github.baevkir.sessionbot.FileDownloader;
import io.github.baevkir.sessionbot.MessageExecutor;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.OutboundMessageBus;
import io.github.baevkir.sessionbot.i18n.BotLabels;
import io.github.baevkir.sessionbot.i18n.ConfiguredLocaleProvider;
import io.github.baevkir.sessionbot.i18n.LocaleProvider;
import io.github.baevkir.sessionbot.internal.TemporaryMessageTimers;
import io.github.baevkir.sessionbot.internal.MessageScreenSender;
import io.github.baevkir.sessionbot.internal.OfflineCommandMenuService;
import io.github.baevkir.sessionbot.internal.OfflineFileDownloader;
import io.github.baevkir.sessionbot.internal.OfflineMessageExecutor;
import io.github.baevkir.sessionbot.internal.OfflineMessageSender;
import io.github.baevkir.sessionbot.internal.OfflineOutboundMessageBus;
import io.github.baevkir.sessionbot.internal.ScreenRenderer;
import io.github.baevkir.sessionbot.internal.TimedTemporaryMessages;
import io.github.baevkir.sessionbot.menu.CommandMenuService;
import io.github.baevkir.sessionbot.screen.ScreenSender;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.NoneNestedConditions;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import reactor.core.scheduler.Schedulers;

import java.util.Locale;

/**
 * The beans an application injects to talk to Telegram, in a form that sends nothing, for a context without
 * {@code sessionbot.telegram.token} or {@code bot-username}: a test, a local run. It applies exactly when
 * {@link SessionBotAutoConfiguration} does not; the bot is not started and no command is dispatched.
 */
@Slf4j
@AutoConfiguration
@Conditional(SessionBotOfflineAutoConfiguration.TelegramNotConfigured.class)
@EnableConfigurationProperties(SessionBotProperties.class)
public class SessionBotOfflineAutoConfiguration {

    public SessionBotOfflineAutoConfiguration() {
        log.warn("sessionbot.telegram.token or bot-username is not set: the bot is not started and nothing is sent to Telegram");
    }

    @Bean
    @ConditionalOnMissingBean
    public MessageExecutor messageExecutor() {
        return new OfflineMessageExecutor();
    }

    @Bean
    @ConditionalOnMissingBean
    public MessageSender messageSender() {
        return new OfflineMessageSender();
    }

    @Bean
    public TemporaryMessageTimers temporaryMessageTimers(MessageSender messageSender) {
        return new TemporaryMessageTimers(messageSender, Schedulers.parallel());
    }

    @Bean
    @ConditionalOnMissingBean
    public TemporaryMessages temporaryMessages(MessageSender messageSender, TemporaryMessageTimers temporaryMessageTimers,
                                               BotLabels botLabels) {
        return new TimedTemporaryMessages(messageSender, temporaryMessageTimers, botLabels);
    }

    @Bean
    @ConditionalOnMissingBean
    public OutboundMessageBus outboundMessageBus() {
        return new OfflineOutboundMessageBus();
    }

    @Bean
    @ConditionalOnMissingBean
    public CommandMenuService commandMenuService() {
        return new OfflineCommandMenuService();
    }

    @Bean
    @ConditionalOnMissingBean
    public FileDownloader fileDownloader() {
        return new OfflineFileDownloader();
    }

    @Bean
    @ConditionalOnMissingBean(name = "sessionbotLabelsMessageSource")
    public MessageSource sessionbotLabelsMessageSource(
            @Qualifier("messageSource") ObjectProvider<MessageSource> appMessageSource) {
        return SessionBotAutoConfiguration.labelsMessageSource(appMessageSource);
    }

    @Bean
    @ConditionalOnMissingBean
    public LocaleProvider localeProvider(SessionBotProperties properties) {
        return new ConfiguredLocaleProvider(Locale.forLanguageTag(properties.getLanguage()));
    }

    @Bean
    @ConditionalOnMissingBean
    public BotLabels botLabels(
            @Qualifier("sessionbotLabelsMessageSource") MessageSource sessionbotLabelsMessageSource,
            LocaleProvider localeProvider) {
        return new BotLabels(sessionbotLabelsMessageSource, localeProvider);
    }

    /** Without a command registry there is no action to check a button against. */
    @Bean
    public ScreenRenderer sessionbotScreenRenderer(BotLabels botLabels) {
        return new ScreenRenderer(botLabels, actionType -> true);
    }

    @Bean
    @ConditionalOnMissingBean
    public ScreenSender screenSender(MessageSender messageSender, ScreenRenderer screenRenderer) {
        return new MessageScreenSender(messageSender, screenRenderer);
    }

    /** Matches when the properties that start the bot are not both set. */
    static class TelegramNotConfigured extends NoneNestedConditions {

        TelegramNotConfigured() {
            super(ConfigurationPhase.PARSE_CONFIGURATION);
        }

        @ConditionalOnSessionBot
        static class TelegramConfigured {
        }
    }
}
