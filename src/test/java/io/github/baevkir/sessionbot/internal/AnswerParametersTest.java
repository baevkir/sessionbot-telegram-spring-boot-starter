package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.annotation.Parameter;
import io.github.baevkir.sessionbot.fixtures.OpenBoard;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.objects.User;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AnswerParametersTest {

    @Test
    void recordsAreExpandedInDeclarationOrder() throws Exception {
        var method = Fixture.class.getDeclaredMethod("mixed", String.class, Pair.class, User.class, String.class);

        assertThat(AnswerParameters.of(method)).extracting(ParameterDescriptor::getName)
            .containsExactly("first", "left", "right", "last");
        assertThat(AnswerParameters.count(method)).isEqualTo(4);
    }

    @Test
    void anAnnotatedRecordStaysOneAnswer() throws Exception {
        var method = Fixture.class.getDeclaredMethod("annotated", Point.class);

        var parameters = AnswerParameters.of(method);

        assertThat(parameters).extracting(ParameterDescriptor::getName).containsExactly("point");
        assertThat(parameters.getFirst().getParameterRecord()).isNull();
    }

    @Test
    void anActionRecordIsNotExpanded() throws Exception {
        var method = Fixture.class.getDeclaredMethod("action", OpenBoard.class);

        assertThat(AnswerParameters.of(method)).isEmpty();
    }

    @Test
    void aPrivateRecordIsBuilt() {
        var built = ParameterRecord.of(Hidden.class).construct(List.of("x"));

        assertThat(built).isEqualTo(new Hidden("x"));
    }

    @Test
    void aConstructorExceptionIsRethrownUnwrapped() {
        var parameterRecord = ParameterRecord.of(Blank.class);

        assertThatThrownBy(() -> parameterRecord.construct(List.of(" ")))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("blank");
    }

    @Test
    void aCheckedExceptionThrownSneakilyKeepsItsCause() {
        var parameterRecord = ParameterRecord.of(Sneaky.class);

        assertThatThrownBy(() -> parameterRecord.construct(List.of("")))
            .hasRootCauseInstanceOf(IOException.class)
            .hasRootCauseMessage("disk");
    }

    @SuppressWarnings("unused")
    static class Fixture {

        void mixed(@Parameter("first") String first, Pair pair, User from, @Parameter("last") String last) {
        }

        void annotated(@Parameter("point") Point point) {
        }

        void action(OpenBoard action) {
        }
    }

    record Pair(String left, String right) {
    }

    record Point(int column, int row) {
    }

    private record Hidden(String value) {
    }

    record Sneaky(String value) {
        Sneaky {
            if (value.isEmpty()) {
                Sneaky.<RuntimeException>sneakyThrow(new IOException("disk"));
            }
        }

        @SuppressWarnings("unchecked")
        private static <T extends Throwable> void sneakyThrow(Throwable throwable) throws T {
            throw (T) throwable;
        }
    }

    record Blank(String value) {
        Blank {
            if (value.isBlank()) {
                throw new IllegalArgumentException("blank");
            }
        }
    }
}
