package io.github.baevkir.sessionbot.screen;

import io.github.baevkir.sessionbot.annotation.CallbackAction;
import io.github.baevkir.sessionbot.fixtures.OpenBoard;
import org.junit.jupiter.api.Test;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ButtonTest {

    @Test
    void anActionButtonCarriesItsCallbackData() {
        var button = Button.of("Open", new OpenBoard(42));
        assertThat(button.callbackData()).contains("/sb?42");
        assertThat(button.action()).contains(new OpenBoard(42));
        assertThat(button.label()).isEqualTo("Open");
    }

    @Test
    void tooLongFailsWhenBuilt() {
        assertThatThrownBy(() -> Button.of("x", new LongText("y".repeat(70))))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("LongText");
    }

    @Test
    void notAnActionFails() {
        assertThatThrownBy(() -> Button.of("x", "not an action")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aDataButtonCarriesItsData() {
        var button = Button.data("New", "/new");
        assertThat(button.callbackData()).contains("/new");
        assertThat(button.action()).isEmpty();
    }

    @Test
    void closeIsTheSelfDeletingMessagesCloseButton() {
        assertThat(Button.close().callbackData()).contains("sessionbot:close");
        assertThat(Button.close().label()).isEqualTo("{button.close}");
    }

    @Test
    void aUrlButton() {
        var button = Button.url("Site", "https://e.com");
        assertThat(button.url()).contains("https://e.com");
        assertThat(button.callbackData()).isEmpty();
    }

    @Test
    void aRawButtonIsLabelledByItsText() {
        var raw = InlineKeyboardButton.builder().text("Pay").pay(true).build();
        assertThat(Button.raw(raw).label()).isEqualTo("Pay");
        assertThat(Button.raw(raw).raw()).contains(raw);
    }

    @Test
    void nullsFail() {
        assertThatThrownBy(() -> Button.data(null, "/a")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Button.data("a", null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Button.of("a", null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void equalityIsStructural() {
        assertThat(Button.of("Open", new OpenBoard(1))).isEqualTo(Button.of("Open", new OpenBoard(1)))
            .isNotEqualTo(Button.of("Open", new OpenBoard(2)));
    }

    @CallbackAction("lt")
    record LongText(String text) {
    }
}
