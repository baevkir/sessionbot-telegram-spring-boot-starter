package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.i18n.BotLabels;
import io.github.baevkir.sessionbot.screen.Body;
import io.github.baevkir.sessionbot.screen.Button;
import io.github.baevkir.sessionbot.screen.Media;
import io.github.baevkir.sessionbot.screen.Screen;
import io.github.baevkir.sessionbot.text.Text;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Renders a screen for a viewer: its text or caption as Telegram HTML and its keyboard, labels in the viewer's
 * locale.
 */
public final class ScreenRenderer {

    private static final int MAX_TEXT_LENGTH = 4096;
    private static final int MAX_CAPTION_LENGTH = 1024;
    private static final int MIN_ALBUM_ITEMS = 2;
    private static final int MAX_ALBUM_ITEMS = 10;
    private static final long MIN_LIVE_SECONDS = 60;
    private static final long MAX_LIVE_SECONDS = 86_400;
    private static final int MIN_POLL_OPTIONS = 2;
    private static final int MAX_POLL_OPTIONS = 12;

    private final BotLabels labels;
    private final Predicate<Class<?>> handledActions;

    /** {@code handledActions} says whether an {@code @OnCallback} method takes an action record. */
    public ScreenRenderer(BotLabels labels, Predicate<Class<?>> handledActions) {
        this.labels = labels;
        this.handledActions = handledActions;
    }

    /**
     * Fails when the text is empty or over 4096 visible characters, a caption is over 1024, an album is not one
     * Telegram sends, a live period is outside 60 seconds to 24 hours, a poll has an empty question or option or not
     * 2 to 12 options, or no {@code @OnCallback} method takes an action.
     */
    public Rendered render(Screen screen, User viewer) {
        var html = switch (screen.body()) {
            case Body.TextBody text -> text(text.text(), viewer);
            case Body.MediaBody media -> caption(media.caption(), viewer);
            case Body.CaptionBody caption -> caption(caption.caption(), viewer);
            case Body.LocationBody location -> {
                checkLivePeriod(location);
                yield null;
            }
            case Body.PollBody poll -> {
                checkOptions(poll);
                yield null;
            }
            case Body.UnchangedBody ignored -> null;
            case Body.AlbumBody ignored -> null;
            case Body.VenueBody ignored -> null;
            case Body.ContactBody ignored -> null;
            case Body.DiceBody ignored -> null;
        };
        var items = screen.body() instanceof Body.AlbumBody album ? items(album, screen, viewer) : List.<Rendered>of();
        var rows = screen.keyboard().rows().stream()
            .map(row -> new InlineKeyboardRow(row.stream().map(button -> button(button, viewer)).toList()))
            .toList();
        return new Rendered(screen.body(), html,
            rows.isEmpty() ? null : InlineKeyboardMarkup.builder().keyboard(rows).build(),
            screen.isSilent() || items.stream().anyMatch(Rendered::silent), items);
    }

    /** A body's kind as a person names it: "photo", "video note", "text", ... */
    static String kindOf(Body body) {
        return switch (body) {
            case Body.TextBody ignored -> "text";
            case Body.MediaBody media -> media.kind().name().toLowerCase(Locale.ROOT).replace('_', ' ');
            case Body.CaptionBody ignored -> "caption-only";
            case Body.UnchangedBody ignored -> "keyboard-only";
            case Body.AlbumBody ignored -> "album";
            case Body.LocationBody location -> location.livePeriod() == null ? "location" : "live location";
            case Body.VenueBody ignored -> "venue";
            case Body.ContactBody ignored -> "contact";
            case Body.DiceBody ignored -> "dice";
            case Body.PollBody ignored -> "poll";
        };
    }

    /** {@link #kindOf} with its article: "a photo", "an audio", ... */
    static String aKindOf(Body body) {
        var kind = kindOf(body);
        return ("aeiou".indexOf(kind.charAt(0)) >= 0 ? "an " : "a ") + kind;
    }

    private String text(Text text, User viewer) {
        var resolved = labels.resolveLabels(text, viewer);
        var length = resolved.length();
        if (length == 0) {
            throw new IllegalArgumentException("The screen's text is empty: Telegram sends no empty message");
        }
        if (length > MAX_TEXT_LENGTH) {
            throw new IllegalArgumentException("The screen's text is " + length + " characters, over Telegram's "
                + MAX_TEXT_LENGTH);
        }
        return resolved.html();
    }

    /** The caption's HTML; {@code null} when it is empty, as a file may have no caption. */
    private String caption(Text caption, User viewer) {
        var resolved = labels.resolveLabels(caption, viewer);
        var length = resolved.length();
        if (length > MAX_CAPTION_LENGTH) {
            throw new IllegalArgumentException("The screen's caption is " + length + " characters, over Telegram's "
                + MAX_CAPTION_LENGTH);
        }
        return length == 0 ? null : resolved.html();
    }

    private static void checkLivePeriod(Body.LocationBody location) {
        if (location.livePeriod() == null) {
            return;
        }
        var seconds = location.livePeriod().toSeconds();
        if ((seconds < MIN_LIVE_SECONDS || seconds > MAX_LIVE_SECONDS) && seconds != Integer.MAX_VALUE) {
            throw new IllegalArgumentException("A live location is moved for 60 seconds to 24 hours, or for "
                + "Integer.MAX_VALUE seconds with no end, not " + seconds + " seconds");
        }
    }

    private static void checkOptions(Body.PollBody poll) {
        if (poll.question().isBlank()) {
            throw new IllegalArgumentException("A poll's question is empty: Telegram sends no poll without one");
        }
        var count = poll.options().size();
        if (count < MIN_POLL_OPTIONS || count > MAX_POLL_OPTIONS) {
            throw new IllegalArgumentException("A poll holds 2 to 12 options, not " + count);
        }
        if (poll.options().stream().anyMatch(String::isBlank)) {
            throw new IllegalArgumentException("A poll's option is empty: Telegram sends no poll with one");
        }
    }

    /** The album's items rendered, once the album is one Telegram sends. */
    private List<Rendered> items(Body.AlbumBody album, Screen screen, User viewer) {
        var items = album.items();
        if (items.size() < MIN_ALBUM_ITEMS || items.size() > MAX_ALBUM_ITEMS) {
            throw new IllegalArgumentException("An album holds 2 to 10 items, not " + items.size());
        }
        var keyboards = Stream.concat(Stream.of(screen), items.stream()).map(Screen::keyboard);
        if (keyboards.anyMatch(keyboard -> !keyboard.rows().isEmpty())) {
            throw new IllegalArgumentException(
                "An album and its items take no keyboard: Telegram shows none under one");
        }
        var group = albumGroup(items.getFirst());
        var uploads = new HashSet<String>();
        for (var item : items) {
            if (!albumGroup(item).equals(group)) {
                throw new IllegalArgumentException("An album of " + group + " cannot hold "
                    + aKindOf(item.body()) + " screen: Telegram mixes only photos with videos");
            }
            if (((Body.MediaBody) item.body()).media() instanceof Media.Bytes bytes && !uploads.add(bytes.name())) {
                throw new IllegalArgumentException("Two album items upload a file named " + bytes.name()
                    + ": Telegram attaches each upload by its name, so give each its own");
            }
        }
        return items.stream().map(item -> render(item, viewer)).toList();
    }

    /** What an album item may be sent with: photos and videos together, else documents only or audio only. */
    private static String albumGroup(Screen item) {
        var kind = item.body() instanceof Body.MediaBody media ? media.kind() : null;
        return switch (kind) {
            case PHOTO, VIDEO -> "photos and videos";
            case DOCUMENT -> "documents";
            case AUDIO -> "audio";
            case null, default -> throw new IllegalArgumentException(
                "An album holds photos, videos, documents or audio, not " + aKindOf(item.body()) + " screen");
        };
    }

    private InlineKeyboardButton button(Button button, User viewer) {
        if (button.raw().isPresent()) {
            return button.raw().get();
        }
        button.action().ifPresent(action -> {
            if (!handledActions.test(action.getClass())) {
                throw new IllegalArgumentException("No @OnCallback method handles " + action.getClass().getSimpleName());
            }
        });
        var builder = InlineKeyboardButton.builder().text(labels.resolve(button.label(), viewer));
        button.callbackData().ifPresent(builder::callbackData);
        button.url().ifPresent(builder::url);
        return builder.build();
    }

    /**
     * A screen's body, the HTML of its text or caption ({@code null} when it has none), its keyboard ({@code null}
     * when it has no buttons), whether it is sent without a sound, and an album's items, empty for any other.
     */
    public record Rendered(Body body, String html, InlineKeyboardMarkup keyboard, boolean silent,
                           List<Rendered> items) {

        public Rendered {
            items = List.copyOf(items);
        }

        /** Whether the screen is a message of its own, which a caption or keyboard change is not. */
        public boolean sendable() {
            return !(body instanceof Body.CaptionBody || body instanceof Body.UnchangedBody);
        }

        public boolean isAlbum() {
            return body instanceof Body.AlbumBody;
        }

        /** This screen, failing for an album: it is several messages, so it never goes on one card. */
        public Rendered requireSingle() {
            if (isAlbum()) {
                throw new IllegalArgumentException("An album is several messages: send it with Response.send, "
                    + "ScreenSender.send or sendAlbum, and show or edit each of its messages as a screen of its own");
            }
            return this;
        }
    }
}
