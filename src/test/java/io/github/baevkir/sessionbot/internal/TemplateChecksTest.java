package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.annotation.BotCommand;
import io.github.baevkir.sessionbot.annotation.CommandMethod;
import io.github.baevkir.sessionbot.annotation.Parameter;
import io.github.baevkir.sessionbot.fixtures.OrderCommand.Delivery;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TemplateChecksTest {

    @Test
    void aPlaceholderReadAnotherWayPasses() {
        assertThatCode(() -> check("unbound", new Unbound())).doesNotThrowAnyException();
    }

    @Test
    void aParameterWithoutAPlaceholderFails() {
        assertThatThrownBy(() -> check("unplaced", new Unplaced()))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("Command 'unplaced', method buy")
            .hasMessageContaining("product");
        assertThatThrownBy(() -> check("default", new DefaultWithParameter()))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("method run")
            .hasMessageContaining("note");
    }

    @Test
    void aComponentWithoutAPlaceholderFails() {
        assertThatThrownBy(() -> check("partial", new PartialRecord()))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("Command 'partial', method buy")
            .hasMessageContaining("house");
    }

    @Test
    void theSameShapeFails() {
        assertThatThrownBy(() -> check("shape", new SameShape()))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("Command 'shape', methods")
            .hasMessageContaining("first")
            .hasMessageContaining("second")
            .hasMessageContaining("{a}&{b}")
            .hasMessageContaining("{c}&{d}");
    }

    @Test
    void crossedLiteralsTie() {
        assertThatThrownBy(() -> check("crossed", new Crossed()))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("x&y");
    }

    @Test
    void aDefaultMethodDoesNotTie() {
        assertThatCode(() -> check("default", new DefaultAndOne())).doesNotThrowAnyException();
        assertThatThrownBy(() -> check("default", new DefaultAndTwo())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aHigherScoringMethodSettlesTheTie() {
        assertThatCode(() -> check("settings", new Settled())).doesNotThrowAnyException();
    }

    @Test
    void aShorterHigherScoringMethodSettlesOnlyItsOwnLength() {
        assertThatThrownBy(() -> check("partly", new PartlySettled()))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("…&…");
    }

    @Test
    void differentScoresDoNotTie() {
        assertThatCode(() -> check("scores", new DifferentScores())).doesNotThrowAnyException();
    }

    @Test
    void distinctLiteralsPass() {
        assertThatCode(() -> check("literals", new DistinctLiterals())).doesNotThrowAnyException();
    }

    private static void check(String commandId, Object command) {
        TemplateChecks.check(commandId, MethodMatcher.create(command).getMethods());
    }

    /** A slot read through {@code CommandContext.getAnswers()}, not a {@code @Parameter}. */
    @BotCommand("unbound")
    static class Unbound {

        @CommandMethod(arguments = "{listId}&delete")
        public void delete(CommandContext context) {
        }
    }

    @BotCommand("partial")
    static class PartialRecord {

        @CommandMethod(arguments = "buy&{street}")
        public void buy(Delivery delivery) {
        }
    }

    @BotCommand("unplaced")
    static class Unplaced {

        @CommandMethod(arguments = "buy")
        public void buy(@Parameter("product") String product) {
        }
    }

    @BotCommand("default")
    static class DefaultWithParameter {

        @CommandMethod
        public void run(@Parameter("note") String note) {
        }
    }

    @BotCommand("shape")
    static class SameShape {

        @CommandMethod(arguments = "{a}&{b}")
        public void first(@Parameter("a") String one, @Parameter("b") String two) {
        }

        @CommandMethod(arguments = "{c}&{d}")
        public void second(@Parameter("c") String one, @Parameter("d") String two) {
        }
    }

    @BotCommand("crossed")
    static class Crossed {

        @CommandMethod(arguments = "x&{a}")
        public void first(@Parameter("a") String value) {
        }

        @CommandMethod(arguments = "{b}&y")
        public void second(@Parameter("b") String value) {
        }
    }

    @BotCommand("default")
    static class DefaultAndOne {

        @CommandMethod
        public void run() {
        }

        @CommandMethod(arguments = "{a}")
        public void one(@Parameter("a") String value) {
        }
    }

    @BotCommand("default")
    static class DefaultAndTwo {

        @CommandMethod
        public void run() {
        }

        @CommandMethod(arguments = "{a}")
        public void one(@Parameter("a") String value) {
        }

        @CommandMethod(arguments = "{b}")
        public void other(@Parameter("b") String value) {
        }
    }

    @BotCommand("settings")
    static class Settled {

        @CommandMethod(arguments = "lang&{code}")
        public void setLanguage(@Parameter("code") String code) {
        }

        @CommandMethod(arguments = "{section}&reset")
        public void reset(@Parameter("section") String section) {
        }

        @CommandMethod(arguments = "lang&reset")
        public void resetLanguage() {
        }
    }

    @BotCommand("partly")
    static class PartlySettled {

        @CommandMethod(arguments = "{a}&{b}")
        public void first(@Parameter("a") String one, @Parameter("b") String two) {
        }

        @CommandMethod(arguments = "{c}&{d}")
        public void second(@Parameter("c") String one, @Parameter("d") String two) {
        }

        @CommandMethod(arguments = "{e}")
        public void single(@Parameter("e") String value) {
        }
    }

    @BotCommand("scores")
    static class DifferentScores {

        @CommandMethod(arguments = "buy&{p}")
        public void buy(@Parameter("p") String value) {
        }

        @CommandMethod(arguments = "{q}&{r}")
        public void pair(@Parameter("q") String one, @Parameter("r") String two) {
        }

        @CommandMethod(arguments = "{s}")
        public void single(@Parameter("s") String value) {
        }
    }

    @BotCommand("literals")
    static class DistinctLiterals {

        @CommandMethod(arguments = "buy&{p}")
        public void buy(@Parameter("p") String value) {
        }

        @CommandMethod(arguments = "sell&{p}")
        public void sell(@Parameter("p") String value) {
        }
    }
}
