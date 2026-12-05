package io.github.baevkir.sessionbot.screen;

import io.github.baevkir.sessionbot.internal.ActionType;
import io.github.baevkir.sessionbot.internal.TemporaryMessageTimers;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;

import java.util.Objects;
import java.util.Optional;

/**
 * An inline-keyboard button. Its label is resolved when the screen is rendered, in the viewer's locale, so
 * {@code {code:fallback}} works as in parameter prompts.
 */
@EqualsAndHashCode
@ToString
public final class Button {

    private static final String CLOSE_LABEL = "{button.close}";

    private final String label;
    private final String callbackData;
    private final String url;
    private final Object action;
    private final InlineKeyboardButton raw;

    private Button(String label, String callbackData, String url, Object action, InlineKeyboardButton raw) {
        this.label = Objects.requireNonNull(label, "label");
        this.callbackData = callbackData;
        this.url = url;
        this.action = action;
        this.raw = raw;
    }

    /** A button carrying a {@code @CallbackAction} record; fails when it is not one or is over 64 bytes as callback data. */
    public static Button of(String label, Object action) {
        Objects.requireNonNull(action, "action");
        return new Button(label, ActionType.of(action.getClass()).callbackData(action), null, action, null);
    }

    /** A button carrying callback data, such as an existing command's, built with {@code CommandBuilder}. */
    public static Button data(String label, String callbackData) {
        return new Button(label, Objects.requireNonNull(callbackData, "callbackData"), null, null, null);
    }

    public static Button url(String label, String url) {
        return new Button(label, null, Objects.requireNonNull(url, "url"), null, null);
    }

    /** The close button of {@code TemporaryMessages}: a tap deletes the message it sits on. */
    public static Button close() {
        return new Button(CLOSE_LABEL, TemporaryMessageTimers.CLOSE_DATA, null, null, null);
    }

    /** A telegrambots button kept as is, for kinds this class has no factory for; labelled by its text. */
    public static Button raw(InlineKeyboardButton button) {
        Objects.requireNonNull(button, "button");
        return new Button(button.getText(), null, null, null, button);
    }

    public String label() {
        return label;
    }

    /** The record an action button carries. */
    public Optional<Object> action() {
        return Optional.ofNullable(action);
    }

    public Optional<String> callbackData() {
        return Optional.ofNullable(callbackData);
    }

    public Optional<String> url() {
        return Optional.ofNullable(url);
    }

    public Optional<InlineKeyboardButton> raw() {
        return Optional.ofNullable(raw);
    }
}
