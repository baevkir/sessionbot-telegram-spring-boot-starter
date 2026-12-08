package io.github.baevkir.sessionbot;

import io.github.baevkir.sessionbot.internal.ActionType;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;

/** Free text in a {@code @CallbackAction} record, fitted into Telegram's 64-byte callback data. */
public final class CallbackActions {

    private CallbackActions() {
    }

    /**
     * The action built with the longest start of the text that keeps it within 64 bytes, measured as
     * {@code Button.of} encodes it and cut between characters, so a flag or a joined emoji stays whole. Fails
     * when the action is over 64 bytes even without the text.
     */
    public static <T> T fit(Function<String, T> action, String text) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(text, "text");
        var whole = action.apply(text);
        if (fits(whole)) {
            return whole;
        }
        var ends = characterEnds(text);
        T longest = null;
        int low = 0;
        int high = ends.size() - 2;
        while (low <= high) {
            int middle = (low + high) >>> 1;
            var candidate = action.apply(text.substring(0, ends.get(middle)));
            if (fits(candidate)) {
                longest = candidate;
                low = middle + 1;
            } else {
                high = middle - 1;
            }
        }
        if (longest == null) {
            throw new IllegalArgumentException("The action " + whole.getClass().getSimpleName()
                + " is over Telegram's 64-byte callback-data limit even without the text");
        }
        return longest;
    }

    private static boolean fits(Object action) {
        Objects.requireNonNull(action, "the action built from the text");
        return ActionType.of(action.getClass()).fits(action);
    }

    /** The offsets where a character, as the reader sees it, may end, from 0 to the text's length. */
    private static List<Integer> characterEnds(String text) {
        var iterator = BreakIterator.getCharacterInstance(Locale.ROOT);
        iterator.setText(text);
        var ends = new ArrayList<Integer>();
        for (int end = iterator.first(); end != BreakIterator.DONE; end = iterator.next()) {
            ends.add(end);
        }
        return ends;
    }
}
