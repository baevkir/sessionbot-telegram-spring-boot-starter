package io.github.baevkir.sessionbot;

/**
 * Escaping for text interpolated into a Telegram {@code HTML} parse-mode message. Telegram decodes
 * only a handful of named entities, so this escapes exactly {@code & < >}: a general HTML escaper emits
 * entities such as {@code &eacute;}, which Telegram shows as literal text.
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
