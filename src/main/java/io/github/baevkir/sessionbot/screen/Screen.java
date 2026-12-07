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
    private final boolean silent;

    private Screen(Text text, Keyboard keyboard, boolean silent) {
        this.text = Objects.requireNonNull(text, "text");
        this.keyboard = keyboard;
        this.silent = silent;
    }

    public static Screen of(Text text) {
        return new Screen(text, Keyboard.of(), false);
    }

    public Screen row(Button... buttons) {
        return new Screen(text, keyboard.row(buttons), silent);
    }

    public Screen grid(int perRow, List<Button> buttons) {
        return new Screen(text, keyboard.grid(perRow, buttons), silent);
    }

    public <T> Screen grid(int perRow, Iterable<T> items, Function<? super T, Button> mapper) {
        return new Screen(text, keyboard.grid(perRow, items, mapper), silent);
    }

    public Screen keyboard(Keyboard other) {
        return new Screen(text, keyboard.keyboard(other), silent);
    }

    /** This screen sent without a sound, as Telegram's {@code disable_notification}; an edit never notifies anyway. */
    public Screen silent() {
        return new Screen(text, keyboard, true);
    }

    public Text text() {
        return text;
    }

    public Keyboard keyboard() {
        return keyboard;
    }

    public boolean isSilent() {
        return silent;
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
