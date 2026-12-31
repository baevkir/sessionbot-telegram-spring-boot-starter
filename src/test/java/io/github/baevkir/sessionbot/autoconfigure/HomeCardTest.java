package io.github.baevkir.sessionbot.autoconfigure;

import io.github.baevkir.sessionbot.annotation.OnCommand;
import io.github.baevkir.sessionbot.fixtures.TrainingCommands;
import io.github.baevkir.sessionbot.guard.CommandGuard;
import io.github.baevkir.sessionbot.guard.GuardContext;
import io.github.baevkir.sessionbot.guard.Guarded;
import io.github.baevkir.sessionbot.internal.TelegramUpdateHandler;
import io.github.baevkir.sessionbot.screen.Response;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.telegram.telegrambots.longpolling.TelegramBotsLongPollingApplication;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.generics.TelegramClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static io.github.baevkir.sessionbot.fixtures.Fixtures.CHAT_ID;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.buttonCommandWrapper;
import static io.github.baevkir.sessionbot.fixtures.Fixtures.commandWrapper;
import static org.assertj.core.api.Assertions.assertThat;

/** The home card: {@code Response.home()} and the answer to a {@code /start} the app does not declare. */
class HomeCardTest {

    private static final String TITLE = "What shall we do?";

    private final ApplicationContextRunner activeRunner = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(SessionBotAutoConfiguration.class))
        .withPropertyValues(
            "sessionbot.telegram.token=test-token",
            "sessionbot.telegram.bot-username=test-bot")
        .withBean(TelegramClient.class, () -> Mockito.mock(TelegramClient.class))
        .withBean(TelegramBotsLongPollingApplication.class,
            () -> Mockito.mock(TelegramBotsLongPollingApplication.class))
        .withBean(DenyGuard.class);

    @Test
    void anUndeclaredStartSendsTheHomeCard() {
        activeRunner.withBean(HomeCommands.class).run(context -> {
            assertThat(context).hasNotFailed();
            var handler = context.getBean(TelegramUpdateHandler.class);

            assertThat(texts(handler.handleUpdates(Flux.just(commandWrapper("/start"))))).isEmpty();

            var card = card(context.getBean(TelegramClient.class)).orElseThrow();
            assertThat(rows(card)).containsExactly(
                List.of("📋 Board=/board", "🛒 List=/list"),
                List.of("🏋️ Workout=/workout"));
        });
    }

    @Test
    void responseHomeSendsTheCard() {
        activeRunner.withBean(HomeCommands.class).run(context -> {
            var handler = context.getBean(TelegramUpdateHandler.class);

            handler.handleUpdates(Flux.just(commandWrapper("/menu"))).collectList().block(Duration.ofSeconds(5));

            assertThat(card(context.getBean(TelegramClient.class))).isPresent();
        });
    }

    @Test
    void aDeclaredStartIsAnsweredByItself() {
        activeRunner.withBean(HomeCommands.class).withBean(TrainingCommands.class).run(context -> {
            var handler = context.getBean(TelegramUpdateHandler.class);

            assertThat(texts(handler.handleUpdates(Flux.just(commandWrapper("/start"))))).containsExactly("start");

            assertThat(card(context.getBean(TelegramClient.class))).isEmpty();
        });
    }

    @Test
    void anUndeclaredStartWithoutButtonsShowsHelp() {
        activeRunner.withBean(Buttonless.class).run(context -> {
            var handler = context.getBean(TelegramUpdateHandler.class);

            assertThat(texts(handler.handleUpdates(Flux.just(commandWrapper("/start")))))
                .singleElement().asString().contains("/shop");
            assertThat(card(context.getBean(TelegramClient.class))).isEmpty();
        });
    }

    @Test
    void aResponseHomeWithoutButtonsSendsNothing() {
        activeRunner.withBean(Buttonless.class).run(context -> {
            var handler = context.getBean(TelegramUpdateHandler.class);

            handler.handleUpdates(Flux.just(commandWrapper("/menu"))).collectList().block(Duration.ofSeconds(5));

            assertThat(card(context.getBean(TelegramClient.class))).isEmpty();
        });
    }

    @Test
    void aTapOnACardButtonStartsItsCommand() {
        activeRunner.withBean(HomeCommands.class).run(context -> {
            var handler = context.getBean(TelegramUpdateHandler.class);

            assertThat(texts(handler.handleUpdates(Flux.just(buttonCommandWrapper("/board"))))).containsExactly("board");
        });
    }

    /** The home card the bot sent, if it sent one. */
    private static Optional<SendMessage> card(TelegramClient client) {
        return Mockito.mockingDetails(client).getInvocations().stream()
            .flatMap(invocation -> Arrays.stream(invocation.getArguments()))
            .filter(SendMessage.class::isInstance)
            .map(SendMessage.class::cast)
            .filter(message -> TITLE.equals(message.getText()))
            .findFirst();
    }

    private static List<List<String>> rows(SendMessage card) {
        return ((InlineKeyboardMarkup) card.getReplyMarkup()).getKeyboard().stream()
            .map(row -> row.stream().map(button -> button.getText() + "=" + button.getCallbackData()).toList())
            .toList();
    }

    private static List<String> texts(Flux<? extends PartialBotApiMethod<?>> results) {
        return results.filter(SendMessage.class::isInstance)
            .map(message -> ((SendMessage) message).getText())
            .collectList()
            .block(Duration.ofSeconds(5));
    }

    private static SendMessage reply(String text) {
        return SendMessage.builder().chatId(CHAT_ID).text(text).build();
    }

    public static class DenyGuard implements CommandGuard {

        @Override
        public Mono<Boolean> permits(GuardContext context) {
            return Mono.just(false);
        }
    }

    public static class HomeCommands {

        @OnCommand(value = "board", description = "Board", button = "📋 Board")
        public SendMessage board() {
            return reply("board");
        }

        @OnCommand(value = "shop", description = "Shop")
        public SendMessage shop() {
            return reply("shop");
        }

        @OnCommand(value = "vip", description = "VIP", button = "VIP")
        @Guarded(DenyGuard.class)
        public SendMessage vip() {
            return reply("vip");
        }

        @OnCommand(value = "list", description = "List", button = "🛒 List")
        public SendMessage list() {
            return reply("list");
        }

        @OnCommand(value = "workout", description = "Workout", button = "🏋️ Workout")
        public SendMessage workout() {
            return reply("workout");
        }

        @OnCommand(value = "menu", description = "Menu")
        public Response menu() {
            return Response.home();
        }
    }

    public static class Buttonless {

        @OnCommand(value = "shop", description = "Shop")
        public SendMessage shop() {
            return reply("shop");
        }

        @OnCommand(value = "menu", description = "Menu")
        public Response menu() {
            return Response.home();
        }
    }
}
