package io.github.baevkir.sessionbot;

/**
 * Escaping for text interpolated into a Telegram {@code HTML} parse-mode message. Telegram accepts
 * only a handful of named entities, so this escapes exactly {@code & < >} rather than using a general
 * HTML escaper, which would emit entities such as {@code &eacute;} that Telegram rejects.
 */
public final class TelegramHtml {

    private TelegramHtml() {
    }

    /** Escapes {@code & < >}; {@code null} becomes an empty string, so the result is safe to concatenate. */
    public static String escape(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
