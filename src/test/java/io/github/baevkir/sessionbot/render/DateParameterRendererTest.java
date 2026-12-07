package io.github.baevkir.sessionbot.render;

import io.github.baevkir.sessionbot.fixtures.Fixtures;
import io.github.baevkir.sessionbot.internal.ConversationState;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.methods.ParseMode;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditEphemeralMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.LocalDate;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class DateParameterRendererTest {

    @Test
    void theMonthHeaderUsesTheBotLanguage() {
        var renderer = new DateParameterRenderer(Fixtures.labels(Locale.forLanguageTag("uk")));
        var context = Fixtures.contextFor("/order").addUpdate(Fixtures.answerWrapper(2, 555, "#date-renderer-date:2026-09-01"));
        var request = ParameterRequest.builder()
            .context(context).index(0).text("Дата").parameterType(LocalDate.class).required(true).build();

        StepVerifier.create(Mono.from(renderer.render(request)))
            .assertNext(method -> {
                var rows = ((InlineKeyboardMarkup) ((SendMessage) method).getReplyMarkup()).getKeyboard();
                assertThat(rows.getFirst().getFirst().getText()).isEqualTo("Вересень 2026");
            })
            .verifyComplete();
    }

    @Test
    void turningThePageOfAnEphemeralCalendarEditsItAsEphemeral() {
        var renderer = new DateParameterRenderer(Fixtures.labels(Locale.ENGLISH));
        var context = ConversationState.forCommand(Fixtures.wrap(
                Fixtures.groupEphemeralCommandUpdate(1, 7001, Fixtures.alice(), "/order?schedule")))
            .addUpdate(Fixtures.wrap(Fixtures.groupEphemeralTapUpdate(2, 900, Fixtures.alice(),
                "#date-renderer-date:2026-09-01&date-renderer-continue")));
        var request = ParameterRequest.builder()
            .context(context).index(0).text("Date").parameterType(LocalDate.class).required(true).build();

        StepVerifier.create(Mono.from(renderer.render(request)))
            .assertNext(method -> assertThat(method)
                .isInstanceOfSatisfying(EditEphemeralMessageReplyMarkup.class, edit -> {
                    assertThat(edit.getEphemeralMessageId()).isEqualTo(900);
                    assertThat(edit.getReceiverUserId()).isEqualTo(7L);
                }))
            .verifyComplete();
    }

    @Test
    void thePromptIsSentAsHtml() {
        var renderer = new DateParameterRenderer(Fixtures.labels(Locale.ENGLISH));
        var request = ParameterRequest.builder()
            .context(Fixtures.contextFor("/order")).index(0).text("Q&amp;A").parameterType(LocalDate.class).required(true).build();

        StepVerifier.create(Mono.from(renderer.render(request)))
            .assertNext(method -> {
                var prompt = (SendMessage) method;
                assertThat(prompt.getParseMode()).isEqualTo(ParseMode.HTML);
                assertThat(prompt.getText()).contains("Q&amp;A");
            })
            .verifyComplete();
    }
}
