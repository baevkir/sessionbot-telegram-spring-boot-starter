package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.CommandBuilder;
import io.github.baevkir.sessionbot.annotation.CallbackAction;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ActionTypeTest {

    @Test
    void anActionIsAHiddenCommand() {
        var action = ActionType.of(OpenBoard.class);
        assertThat(action.callbackData(new OpenBoard(42))).isEqualTo("/sb?42");
        assertThat(action.key()).isEqualTo("sb");
        assertThat(action.type()).isEqualTo(OpenBoard.class);
        assertThat(action.componentCount()).isEqualTo(1);
    }

    @Test
    void everyTypeRoundTrips() {
        var everything = new Everything("a&b?c#d%e", true, -3, 1L << 40, new BigDecimal("12.50"), UUID.randomUUID(),
            LocalDate.of(2026, 12, 5), Mode.SELL, null, null, null);
        assertThat(ActionType.of(Everything.class).decode(wire(everything))).contains(everything);
        var boxed = new Everything("x", false, 0, 0, BigDecimal.ONE, UUID.randomUUID(), LocalDate.of(2026, 1, 1),
            Mode.BUY, 5, -7L, true);
        assertThat(ActionType.of(Everything.class).decode(wire(boxed))).contains(boxed);
    }

    @Test
    void decimalsArePlain() {
        var everything = new Everything("a", true, 1, 1, new BigDecimal("1E+3"), UUID.randomUUID(),
            LocalDate.of(2026, 12, 5), Mode.BUY, null, null, null);
        assertThat(ActionType.of(Everything.class).encode(everything).get(4)).isEqualTo("1000");
        var decoded = (Everything) ActionType.of(Everything.class).decode(wire(everything)).orElseThrow();
        assertThat(decoded.amount()).isEqualByComparingTo("1000");
    }

    @Test
    void stringComponentsRoundTrip() {
        for (var text : Arrays.asList("", "null", "~", "~x", "~null", null, "a&b", "%26")) {
            assertThat(ActionType.of(Note.class).decode(wire(new Note(text, 1)))).as(text).contains(new Note(text, 1));
            assertThat(ActionType.of(Tail.class).decode(wire(new Tail(1, text)))).as(text).contains(new Tail(1, text));
        }
    }

    @Test
    void anAppendedComponentIsNull() {
        assertThat(ActionType.of(SearchList.class).decode(List.of("7"))).contains(new SearchList(7, null));
    }

    @Test
    void aMissingPrimitiveIsStale() {
        assertThat(ActionType.of(OpenBoard.class).decode(List.of())).isEmpty();
        assertThat(ActionType.of(OpenBoard.class).decode(List.of("null"))).isEmpty();
    }

    @Test
    void anUndecodableComponentIsStale() {
        assertThat(ActionType.of(OpenBoard.class).decode(List.of("abc"))).isEmpty();
        var answers = wire(new Everything("a", true, 1, 1, BigDecimal.ONE, UUID.randomUUID(),
            LocalDate.of(2026, 12, 5), Mode.BUY, null, null, null));
        var renamedConstant = new java.util.ArrayList<>(answers);
        renamedConstant.set(7, "HOLD");
        assertThat(ActionType.of(Everything.class).decode(renamedConstant)).isEmpty();
        var notABoolean = new java.util.ArrayList<>(answers);
        notABoolean.set(1, "yes");
        assertThat(ActionType.of(Everything.class).decode(notABoolean)).isEmpty();
    }

    @Test
    void decodeReadsOnlyTheComponents() {
        assertThat(ActionType.of(OpenBoard.class).decode(List.of("42", "extra"))).contains(new OpenBoard(42));
    }

    @Test
    void aConstructorThatRejectsTheValuesIsStale() {
        assertThat(ActionType.of(Validated.class).decode(List.of())).isEmpty();
        assertThat(ActionType.of(Validated.class).decode(List.of("ann"))).contains(new Validated("ann"));
    }

    @Test
    void invalidKeysFail() {
        for (var key : List.of("", " sb", "s b", "s\tb", "s/b", "s@b", "s?b", "s&b", "s#b", "s:b", "s%b")) {
            assertThatThrownBy(() -> ActionType.checkKey(key, OpenBoard.class)).as(key)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("OpenBoard");
        }
        assertThatCode(() -> ActionType.checkKey("sb", OpenBoard.class)).doesNotThrowAnyException();
    }

    @Test
    void ofNamesWhatIsWrong() {
        assertThatThrownBy(() -> ActionType.of(Unsupported.class)).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Unsupported").hasMessageContaining("at").hasMessageContaining("Instant");
        assertThatThrownBy(() -> ActionType.of(NotARecord.class)).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("NotARecord").hasMessageContaining("record");
        assertThatThrownBy(() -> ActionType.of(NoAnnotation.class)).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("NoAnnotation").hasMessageContaining("@CallbackAction");
        assertThatThrownBy(() -> ActionType.of(BadKey.class)).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("BadKey");
    }

    @Test
    void tooLongFailsWhenBuilt() {
        var longText = new LongText("x".repeat(70));
        assertThatThrownBy(() -> ActionType.of(LongText.class).callbackData(longText))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("LongText").hasMessageContaining("64");
        assertThat(CommandBuilder.action(longText).build()).isEqualTo("/lt?" + "x".repeat(70));
    }

    @Test
    void encodeChecksTheType() {
        assertThatThrownBy(() -> ActionType.of(OpenBoard.class).encode(new Note("a", 1)))
            .isInstanceOf(IllegalArgumentException.class);
    }

    /** Through the builder, which only warns over 64 bytes, since {@code Everything} with a UUID is longer. */
    private static List<String> wire(Object action) {
        return MessageDescriptor.parse(CommandBuilder.action(action).build()).getAnswers();
    }

    enum Mode { BUY, SELL }

    @CallbackAction("sb")
    record OpenBoard(long listId) {
    }

    @CallbackAction("all")
    record Everything(String text, boolean flag, int count, long id, BigDecimal amount, UUID uuid, LocalDate day,
                      Mode mode, Integer boxedCount, Long boxedId, Boolean boxedFlag) {
    }

    @CallbackAction("n")
    record Note(String text, long id) {
    }

    @CallbackAction("t")
    record Tail(long id, String text) {
    }

    @CallbackAction("se")
    record SearchList(long listId, String query) {
    }

    @CallbackAction("v")
    record Validated(String name) {
        Validated {
            Objects.requireNonNull(name);
        }
    }

    @CallbackAction("x")
    record Unsupported(Instant at) {
    }

    @CallbackAction("x")
    static class NotARecord {
    }

    record NoAnnotation(long id) {
    }

    @CallbackAction("b d")
    record BadKey(long id) {
    }

    @CallbackAction("lt")
    record LongText(String text) {
    }
}
