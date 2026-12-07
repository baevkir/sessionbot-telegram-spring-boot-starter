package io.github.baevkir.sessionbot.screen;

import io.github.baevkir.sessionbot.fixtures.OpenBoard;
import io.github.baevkir.sessionbot.text.Text;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScreenTest {

    private final Screen lists = Screen.of(Text.of("Lists"))
        .grid(2, List.of(1L, 2L, 3L), id -> Button.of("L" + id, new OpenBoard(id)))
        .row(Button.data("New", "/new"));

    @Test
    void gridWraps() {
        assertThat(lists.keyboard().rows()).extracting(List::size).containsExactly(2, 1, 1);
    }

    @Test
    void buttonsInOrder() {
        assertThat(lists.buttons()).extracting(Button::label).containsExactly("L1", "L2", "L3", "New");
    }

    @Test
    void findsAButtonByLabel() {
        assertThat(lists.button("L2").flatMap(Button::action)).contains(new OpenBoard(2));
        assertThat(lists.button("missing")).isEmpty();
    }

    @Test
    void theTextIsKept() {
        assertThat(lists.text()).isEqualTo(Text.of("Lists"));
    }

    @Test
    void equalityIsStructural() {
        assertThat(Screen.of(Text.of("x")).row(Button.data("a", "/a")))
            .isEqualTo(Screen.of(Text.of("x")).row(Button.data("a", "/a")))
            .isNotEqualTo(Screen.of(Text.of("x")).row(Button.data("a", "/b")));
    }

    @Test
    void aSilentScreenIsACopyMarkedSilent() {
        var base = Screen.of(Text.of("x")).row(Button.data("a", "/a"));

        var silent = base.silent();

        assertThat(silent.isSilent()).isTrue();
        assertThat(base.isSilent()).isFalse();
        assertThat(silent.text()).isEqualTo(base.text());
        assertThat(silent.keyboard()).isEqualTo(base.keyboard());
    }

    @Test
    void theRowMethodsKeepTheScreenSilent() {
        var screen = Screen.of(Text.of("x")).silent()
            .row(Button.data("a", "/a"))
            .grid(1, List.of(Button.data("b", "/b")))
            .grid(1, List.of(1), number -> Button.data("n" + number, "/n"))
            .keyboard(Keyboard.of().row(Button.data("Back", "/back")));

        assertThat(screen.isSilent()).isTrue();
    }

    @Test
    void silenceIsPartOfEquality() {
        assertThat(Screen.of(Text.of("x")).silent())
            .isEqualTo(Screen.of(Text.of("x")).silent())
            .isNotEqualTo(Screen.of(Text.of("x")));
    }

    @Test
    void nullButtonsAndEmptyRowsAreDropped() {
        var screen = Screen.of(Text.of("x")).row(null, Button.data("a", "/a")).row((Button) null).row();
        assertThat(screen.keyboard().rows()).containsExactly(List.of(Button.data("a", "/a")));
    }

    @Test
    void aGridSkipsNullButtons() {
        var keyboard = Keyboard.of().grid(2, List.of(1, 2, 3), number -> number == 2 ? null : Button.data("n" + number, "/n"));
        assertThat(keyboard.rows()).hasSize(1);
        assertThat(keyboard.buttons()).extracting(Button::label).containsExactly("n1", "n3");
    }

    @Test
    void aKeyboardFragmentAppends() {
        var back = Keyboard.of().row(Button.data("Back", "/back"));
        var screen = Screen.of(Text.of("x")).row(Button.data("a", "/a")).keyboard(back);
        assertThat(screen.buttons()).containsExactly(Button.data("a", "/a"), Button.data("Back", "/back"));
    }

    @Test
    void aScreenIsImmutable() {
        var base = Screen.of(Text.of("x"));
        base.row(Button.data("a", "/a"));
        assertThat(base.buttons()).isEmpty();
    }

    @Test
    void aGridNeedsAPositiveWidth() {
        assertThatThrownBy(() -> Keyboard.of().grid(0, List.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
