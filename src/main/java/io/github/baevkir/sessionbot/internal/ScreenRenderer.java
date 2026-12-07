package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.i18n.BotLabels;
import io.github.baevkir.sessionbot.screen.Button;
import io.github.baevkir.sessionbot.screen.Screen;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;

import java.util.function.Predicate;

/** Renders a screen for a viewer: its text as Telegram HTML and its keyboard, labels in the viewer's locale. */
public final class ScreenRenderer {

    private static final int MAX_TEXT_LENGTH = 4096;

    private final BotLabels labels;
    private final Predicate<Class<?>> handledActions;

    /** {@code handledActions} says whether an {@code @OnCallback} method takes an action record. */
    public ScreenRenderer(BotLabels labels, Predicate<Class<?>> handledActions) {
        this.labels = labels;
        this.handledActions = handledActions;
    }

    /** Fails when the text is empty or over 4096 visible characters, or no {@code @OnCallback} method takes an action. */
    public Rendered render(Screen screen, User viewer) {
        var text = labels.resolveLabels(screen.text(), viewer);
        var length = text.length();
        if (length == 0) {
            throw new IllegalArgumentException("The screen's text is empty: Telegram sends no empty message");
        }
        if (length > MAX_TEXT_LENGTH) {
            throw new IllegalArgumentException("The screen's text is " + length + " characters, over Telegram's "
                + MAX_TEXT_LENGTH);
        }
        var rows = screen.keyboard().rows().stream()
            .map(row -> new InlineKeyboardRow(row.stream().map(button -> button(button, viewer)).toList()))
            .toList();
        return new Rendered(text.html(), rows.isEmpty() ? null : InlineKeyboardMarkup.builder().keyboard(rows).build(),
            screen.isSilent());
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

    /** A screen's HTML, its keyboard ({@code null} when it has no buttons), and whether it is sent without a sound. */
    public record Rendered(String html, InlineKeyboardMarkup keyboard, boolean silent) {
    }
}
