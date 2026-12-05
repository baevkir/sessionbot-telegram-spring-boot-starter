package io.github.baevkir.sessionbot.screen;

import io.github.baevkir.sessionbot.text.Text;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * A message as a value: text and a keyboard, immutable, so a screen built from the same data is equal and can be
 * sent or edited in place alike. The row methods are {@link Keyboard}'s.
 */
@EqualsAndHashCode
@ToString
public final class Screen {

    private final Text text;
    private final Keyboard keyboard;

    private Screen(Text text, Keyboard keyboard) {
        this.text = Objects.requireNonNull(text, "text");
        this.keyboard = keyboard;
    }

    public static Screen of(Text text) {
        return new Screen(text, Keyboard.of());
    }

    public Screen row(Button... buttons) {
        return new Screen(text, keyboard.row(buttons));
    }

    public Screen grid(int perRow, List<Button> buttons) {
        return new Screen(text, keyboard.grid(perRow, buttons));
    }

    public <T> Screen grid(int perRow, Iterable<T> items, Function<? super T, Button> mapper) {
        return new Screen(text, keyboard.grid(perRow, items, mapper));
    }

    public Screen keyboard(Keyboard other) {
        return new Screen(text, keyboard.keyboard(other));
    }

    public Text text() {
        return text;
    }

    public Keyboard keyboard() {
        return keyboard;
    }

    /** Every button, row by row. */
    public List<Button> buttons() {
        return keyboard.buttons();
    }

    /** The first button with this label, as written before it is resolved. */
    public Optional<Button> button(String label) {
        return buttons().stream().filter(button -> button.label().equals(label)).findFirst();
    }
}
