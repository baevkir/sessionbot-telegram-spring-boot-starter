package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.i18n.BotLabels;
import io.github.baevkir.sessionbot.screen.Body;
import io.github.baevkir.sessionbot.screen.Button;
import io.github.baevkir.sessionbot.screen.Screen;
import io.github.baevkir.sessionbot.text.Text;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.util.function.Predicate;

/**
 * Renders a screen for a viewer: its text or caption as Telegram HTML and its keyboard, labels in the viewer's
 * locale.
 */
public final class ScreenRenderer {

    private static final int MAX_TEXT_LENGTH = 4096;
    private static final int MAX_CAPTION_LENGTH = 1024;

    private final BotLabels labels;
    private final Predicate<Class<?>> handledActions;

    /** {@code handledActions} says whether an {@code @OnCallback} method takes an action record. */
    public ScreenRenderer(BotLabels labels, Predicate<Class<?>> handledActions) {
        this.labels = labels;
        this.handledActions = handledActions;
    }

    /**
     * Fails when the text is empty or over 4096 visible characters, a caption is over 1024, or no
     * {@code @OnCallback} method takes an action.
     */
    public Rendered render(Screen screen, User viewer) {
        var html = switch (screen.body()) {
            case Body.TextBody text -> text(text.text(), viewer);
            case Body.MediaBody media -> caption(media.caption(), viewer);
            case Body.CaptionBody caption -> caption(caption.caption(), viewer);
            case Body.UnchangedBody ignored -> null;
        };
        var rows = screen.keyboard().rows().stream()
            .map(row -> new InlineKeyboardRow(row.stream().map(button -> button(button, viewer)).toList()))
            .toList();
        return new Rendered(screen.body(), html,
            rows.isEmpty() ? null : InlineKeyboardMarkup.builder().keyboard(rows).build(), screen.isSilent());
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
     * when it has no buttons), and whether it is sent without a sound.
     */
    public record Rendered(Body body, String html, InlineKeyboardMarkup keyboard, boolean silent) {

        /** Whether the screen is a message of its own, which a caption or keyboard change is not. */
        public boolean sendable() {
            return !(body instanceof Body.CaptionBody || body instanceof Body.UnchangedBody);
        }
    }
}
