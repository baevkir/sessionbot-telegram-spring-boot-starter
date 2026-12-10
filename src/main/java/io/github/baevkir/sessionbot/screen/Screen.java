package io.github.baevkir.sessionbot.screen;

import io.github.baevkir.sessionbot.text.Text;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * A message as a value: its {@link Body} (text, a file, ...) and a keyboard, immutable, so a screen built from the
 * same data is equal and can be sent or edited in place alike. The row methods are {@link Keyboard}'s.
 */
@EqualsAndHashCode
@ToString
public final class Screen {

    private final Body body;
    private final Keyboard keyboard;
    private final boolean silent;

    private Screen(Body body, Keyboard keyboard, boolean silent) {
        this.body = Objects.requireNonNull(body, "body");
        this.keyboard = keyboard;
        this.silent = silent;
    }

    public static Screen of(Text text) {
        return withBody(new Body.TextBody(text));
    }

    public static Screen photo(Media media) {
        return media(MediaKind.PHOTO, media, Text.of());
    }

    public static Screen photo(Media media, Text caption) {
        return media(MediaKind.PHOTO, media, caption);
    }

    public static Screen document(Media media) {
        return media(MediaKind.DOCUMENT, media, Text.of());
    }

    public static Screen document(Media media, Text caption) {
        return media(MediaKind.DOCUMENT, media, caption);
    }

    public static Screen video(Media media) {
        return media(MediaKind.VIDEO, media, Text.of());
    }

    public static Screen video(Media media, Text caption) {
        return media(MediaKind.VIDEO, media, caption);
    }

    public static Screen animation(Media media) {
        return media(MediaKind.ANIMATION, media, Text.of());
    }

    public static Screen animation(Media media, Text caption) {
        return media(MediaKind.ANIMATION, media, caption);
    }

    public static Screen audio(Media media) {
        return media(MediaKind.AUDIO, media, Text.of());
    }

    public static Screen audio(Media media, Text caption) {
        return media(MediaKind.AUDIO, media, caption);
    }

    public static Screen voice(Media media) {
        return media(MediaKind.VOICE, media, Text.of());
    }

    public static Screen voice(Media media, Text caption) {
        return media(MediaKind.VOICE, media, caption);
    }

    public static Screen videoNote(Media media) {
        return media(MediaKind.VIDEO_NOTE, media, Text.of());
    }

    public static Screen sticker(Media media) {
        return media(MediaKind.STICKER, media, Text.of());
    }

    public static Screen location(double latitude, double longitude) {
        return withBody(new Body.LocationBody(latitude, longitude, null));
    }

    /**
     * A location an edit moves for {@code period}, 60 seconds to 24 hours, or {@code Integer.MAX_VALUE} seconds
     * for no end; an edit keeps the card's period.
     */
    public static Screen liveLocation(double latitude, double longitude, Duration period) {
        return withBody(new Body.LocationBody(latitude, longitude, Objects.requireNonNull(period, "period")));
    }

    public static Screen venue(double latitude, double longitude, String title, String address) {
        return withBody(new Body.VenueBody(latitude, longitude, title, address));
    }

    public static Screen contact(String phoneNumber, String firstName) {
        return withBody(new Body.ContactBody(phoneNumber, firstName));
    }

    /** Telegram's default dice, 🎲. */
    public static Screen dice() {
        return withBody(new Body.DiceBody(null));
    }

    /** A dice of the emoji's kind, as Telegram's {@code sendDice} takes it: 🎲, 🎯, 🏀, ⚽, 🎳 or 🎰. */
    public static Screen dice(String emoji) {
        return withBody(new Body.DiceBody(Objects.requireNonNull(emoji, "emoji")));
    }

    /** A poll of 2 to 12 options, anonymous or not as Telegram's default is unless {@link #anonymous} says. */
    public static Screen poll(String question, List<String> options) {
        return withBody(new Body.PollBody(question, options, null));
    }

    /**
     * Photos and videos, documents, or audio files sent together, 2 to 10, each item a screen of its own with its
     * caption and no keyboard. It is only sent, without a sound when it or any item is {@link #silent()}.
     */
    public static Screen album(Screen... items) {
        return album(List.of(items));
    }

    public static Screen album(List<Screen> items) {
        return withBody(new Body.AlbumBody(items));
    }

    /** A new caption, and keyboard, for the media a card shows, so the file is not sent again; it only edits. */
    public static Screen caption(Text caption) {
        return withBody(new Body.CaptionBody(caption));
    }

    /** The card's content kept, for a new keyboard only; it only edits. */
    public static Screen unchanged() {
        return withBody(new Body.UnchangedBody());
    }

    public Screen row(Button... buttons) {
        return new Screen(body, keyboard.row(buttons), silent);
    }

    public Screen grid(int perRow, List<Button> buttons) {
        return new Screen(body, keyboard.grid(perRow, buttons), silent);
    }

    public <T> Screen grid(int perRow, Iterable<T> items, Function<? super T, Button> mapper) {
        return new Screen(body, keyboard.grid(perRow, items, mapper), silent);
    }

    public Screen keyboard(Keyboard other) {
        return new Screen(body, keyboard.keyboard(other), silent);
    }

    /** This poll, anonymous or not; fails for any other screen. */
    public Screen anonymous(boolean anonymous) {
        if (!(body instanceof Body.PollBody poll)) {
            throw new IllegalStateException("Only a poll screen is anonymous or not");
        }
        return new Screen(new Body.PollBody(poll.question(), poll.options(), anonymous), keyboard, silent);
    }

    /** This screen sent without a sound, as Telegram's {@code disable_notification}; an edit never notifies anyway. */
    public Screen silent() {
        return new Screen(body, keyboard, true);
    }

    public Body body() {
        return body;
    }

    /** The text of a text screen; empty for any other. */
    public Text text() {
        return body instanceof Body.TextBody textBody ? textBody.text() : Text.of();
    }

    /** The items of an album; empty for any other screen. */
    public List<Screen> items() {
        return body instanceof Body.AlbumBody album ? album.items() : List.of();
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

    private static Screen withBody(Body body) {
        return new Screen(body, Keyboard.of(), false);
    }

    private static Screen media(MediaKind kind, Media media, Text caption) {
        return withBody(new Body.MediaBody(kind, media, caption));
    }
}
