package io.github.baevkir.sessionbot.render;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class TextParameterRendererTest {

    private final TextParameterRenderer renderer = new TextParameterRenderer(Fixtures.labels(Locale.ENGLISH));
    private final List<ParameterOption> options = Stream.of("a", "b", "c", "d", "e")
        .map(value -> new ParameterOption(value, value))
        .toList();

    @DisplayName("options wrap three to a row, before the skip row")
    @Test
    void optionsWrapThreeToARow() {
        StepVerifier.create(renderer.render(request(true)))
            .assertNext(prompt -> assertThat(rowSizes(prompt)).containsExactly(3, 2))
            .verifyComplete();
        StepVerifier.create(renderer.render(request(false)))
            .assertNext(prompt -> assertThat(rowSizes(prompt)).containsExactly(3, 2, 1))
            .verifyComplete();
    }

    private ParameterRequest request(boolean required) {
        return ParameterRequest.builder()
            .context(CommandContext.of(Fixtures.messageUpdate(1, Fixtures.CHAT_ID, 100, "/order")))
            .index(1)
            .text("Pick one")
            .parameterType(String.class)
            .required(required)
            .options(options)
            .build();
    }

    private static List<Integer> rowSizes(PartialBotApiMethod<?> prompt) {
        var keyboard = (InlineKeyboardMarkup) ((SendMessage) prompt).getReplyMarkup();
        return keyboard.getKeyboard().stream().map(List::size).toList();
    }
}
