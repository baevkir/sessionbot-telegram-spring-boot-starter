package io.github.baevkir.sessionbot.screen;

import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Rows of buttons, immutable: each method returns a new keyboard. A method returning one is a reusable
 * fragment, such as a pager or a back row. A {@code null} button is skipped and a row left empty is dropped.
 */
@EqualsAndHashCode
@ToString
public final class Keyboard {

    private static final Keyboard EMPTY = new Keyboard(List.of());

    private final List<List<Button>> rows;

    private Keyboard(List<List<Button>> rows) {
        this.rows = rows;
    }

    public static Keyboard of() {
        return EMPTY;
    }

    /** One more row of these buttons. */
    public Keyboard row(Button... buttons) {
        var row = buttons == null ? List.<Button>of() : present(Arrays.stream(buttons));
        return with(row.isEmpty() ? List.of() : List.of(row));
    }

    /** The buttons, {@code perRow} to a row. */
    public Keyboard grid(int perRow, List<Button> buttons) {
        if (perRow < 1) {
            throw new IllegalArgumentException("A grid needs at least one button per row, not " + perRow);
        }
        var present = present(buttons.stream());
        var grid = new ArrayList<List<Button>>();
        for (int i = 0; i < present.size(); i += perRow) {
            grid.add(present.subList(i, Math.min(i + perRow, present.size())));
        }
        return with(grid);
    }

    /** A button for every item, {@code perRow} to a row. */
    public <T> Keyboard grid(int perRow, Iterable<T> items, Function<? super T, Button> mapper) {
        var buttons = StreamSupport.stream(items.spliterator(), false).map(mapper).toList();
        return grid(perRow, buttons);
    }

    /** The other keyboard's rows after these. */
    public Keyboard keyboard(Keyboard other) {
        return with(other.rows);
    }

    public List<List<Button>> rows() {
        return rows;
    }

    /** Every button, row by row. */
    public List<Button> buttons() {
        return rows.stream().flatMap(List::stream).toList();
    }

    private Keyboard with(List<List<Button>> more) {
        if (more.isEmpty()) {
            return this;
        }
        var all = new ArrayList<>(rows);
        all.addAll(more);
        return new Keyboard(List.copyOf(all));
    }

    private static List<Button> present(Stream<Button> buttons) {
        return buttons.filter(Objects::nonNull).toList();
    }
}
