package io.github.baevkir.sessionbot;

import io.github.baevkir.sessionbot.annotation.CallbackAction;
import io.github.baevkir.sessionbot.internal.MessageDescriptor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandBuilderTest {

    @Nested
    @DisplayName("build()")
    class Build {

        @Test
        void commandOnly() {
            assertThat(CommandBuilder.create().command("order").build()).isEqualTo("/order");
        }

        @Test
        void commandWithAnswers() {
            assertThat(CommandBuilder.create().command("order").addAnswer("buy").addAnswer("book").build())
                .isEqualTo("/order?buy&book");
        }

        @Test
        void answersOnlyWithoutCommand() {
            assertThat(CommandBuilder.create().addAnswer("buy").addAnswer("book").build())
                .isEqualTo("buy&book");
        }

        @Test
        void typedAnswerOverloads() {
            assertThat(CommandBuilder.create().command("c").addAnswer(5L).addAnswer(true).build())
                .isEqualTo("/c?5&true");
            assertThat(CommandBuilder.create().command("c").addAnswer(LocalDate.of(2026, 6, 2)).build())
                .isEqualTo("/c?2026-06-02");
        }

        @Test
        void nullLocalDateEncodesToNullAnswerSentinel() {
            assertThat(CommandBuilder.create().command("c").addAnswer((java.time.LocalDate) null).build())
                .isEqualTo("/c?null");
        }

        @Test
        void singleDynamicParamWithValue() {
            assertThat(CommandBuilder.create().command("c").addParam("k", "v").build())
                .isEqualTo("/c#k:v");
        }

        @Test
        void singleDynamicParamWithoutValueEmitsKeyOnly() {
            assertThat(CommandBuilder.create().command("c").addParam("flag").build())
                .isEqualTo("/c#flag");
        }

        @Test
        void refreshContextFlag() {
            assertThat(CommandBuilder.create().refreshContext().build()).isEqualTo("#refreshContext");
        }

        @Test
        void skipAnswerCarriesIndex() {
            assertThat(CommandBuilder.create().skipAnswer(3).build()).isEqualTo("#skip:3");
        }

        @Test
        void atAddressesThePosition() {
            assertThat(CommandBuilder.create().at(2).addAnswer("2026-12-24").build()).isEqualTo("2026-12-24#at:2");
            assertThat(CommandBuilder.create().at(2).build()).isEqualTo("#at:2");
        }

        @Test
        void aNegativePositionFails() {
            assertThatThrownBy(() -> CommandBuilder.create().at(-1)).isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void combinedCommandAnswersAndSingleParam() {
            assertThat(CommandBuilder.create().command("order").addAnswer("buy").addParam("k", "v").build())
                .isEqualTo("/order?buy#k:v");
        }
    }

    @Nested
    @DisplayName("round-trip with MessageDescriptor")
    class RoundTrip {

        @Test
        void commandAnswersAndParamsSurviveParse() {
            var wire = CommandBuilder.create()
                .command("order")
                .addAnswer("buy")
                .addAnswer("book")
                .addParam("first", "1")
                .addParam("second", "2")
                .build();

            var descriptor = MessageDescriptor.parse(wire);

            assertThat(descriptor.isCommand()).isTrue();
            assertThat(descriptor.getCommand()).isEqualTo("order");
            assertThat(descriptor.getAnswers()).containsExactly("buy", "book");
            assertThat(descriptor.getDynamicParams().getParams())
                .containsEntry("first", "1")
                .containsEntry("second", "2")
                .hasSize(2);
        }

        @Test
        void answersOnlyRoundTrip() {
            var wire = CommandBuilder.create().addAnswer("a").addAnswer("b").build();
            var descriptor = MessageDescriptor.parse(wire);
            assertThat(descriptor.isCommand()).isFalse();
            assertThat(descriptor.getAnswers()).containsExactly("a", "b");
        }

        @Test
        void flagParamRoundTripsToEmptyValue() {
            var wire = CommandBuilder.create().refreshContext().build();
            var descriptor = MessageDescriptor.parse(wire);
            assertThat(descriptor.getDynamicParams().needRefreshContext()).isTrue();
            assertThat(descriptor.getDynamicParams().getParams()).containsEntry("refreshContext", "");
        }

        @Test
        void whitespaceOnlyAnswerRoundTrips() {
            var wire = CommandBuilder.create().command("order").addAnswer("   ").build();
            var descriptor = MessageDescriptor.parse(wire);
            assertThat(descriptor.getAnswers()).containsExactly("   ");
        }
    }

    @Nested
    @DisplayName("escaping reserved characters")
    class Escaping {

        @Test
        void reservedCharactersInAnswersAndParamsAreEscaped() {
            assertThat(CommandBuilder.create().addAnswer("Tom & Jerry").addParam("note", "a:b#c").build())
                .isEqualTo("Tom %26 Jerry#note:a%3Ab%23c");
        }

        @Test
        void answersWithReservedCharactersSurviveParse() {
            var wire = CommandBuilder.create()
                .command("order")
                .addAnswer("Tom & Jerry")
                .addAnswer("50% off?")
                .addParam("note", "a:b#c&d")
                .build();

            var descriptor = MessageDescriptor.parse(wire);

            assertThat(descriptor.getCommand()).isEqualTo("order");
            assertThat(descriptor.getAnswers()).containsExactly("Tom & Jerry", "50% off?");
            assertThat(descriptor.getDynamicParams().getParams()).containsExactly(java.util.Map.entry("note", "a:b#c&d"));
        }
    }

    @Nested
    @DisplayName("64-byte boundary")
    class ByteBoundary {

        @Test
        void atOrUnderLimitProducesExactString() {
            var answer = "x".repeat(61);
            var wire = CommandBuilder.create().command("c").addAnswer(answer).build();
            assertThat(wire).isEqualTo("/c?" + answer);
            assertThat(wire.getBytes().length).isEqualTo(64);
        }

        @Test
        void overLimitStillBuildsTheFullString() {
            var answer = "x".repeat(62);
            var wire = CommandBuilder.create().command("c").addAnswer(answer).build();
            assertThat(wire.getBytes().length).isEqualTo(65);
            assertThat(wire).isEqualTo("/c?" + answer);
        }

        @Test
        void multiByteCharsCountAsUtf8Bytes() {
            // Cyrillic 'я' is 2 bytes in UTF-8. "/c?" is 3 bytes; 31 'я' = 62 bytes -> 65 total, over the 64 limit.
            var answer = "я".repeat(31);
            var wire = CommandBuilder.create().command("c").addAnswer(answer).build();
            assertThat(wire).isEqualTo("/c?" + answer);
            assertThat(wire.getBytes(java.nio.charset.StandardCharsets.UTF_8).length).isEqualTo(65);
            // Same string under the platform default could miscount; the builder must use UTF-8 for its limit check.
        }
    }

    @Nested
    @DisplayName("action()")
    class Action {

        @Test
        void actionSeedsTheBuilder() {
            assertThat(CommandBuilder.action(new OpenBoard(42)).build()).isEqualTo("/sb?42");
        }

        @Test
        void aSeededBuilderTakesMore() {
            assertThat(CommandBuilder.action(new OpenBoard(42)).addAnswer("x").build()).isEqualTo("/sb?42&x");
        }
    }

    @CallbackAction("sb")
    record OpenBoard(long listId) {
    }
}