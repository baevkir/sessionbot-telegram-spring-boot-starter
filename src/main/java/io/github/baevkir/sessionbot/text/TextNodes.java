package io.github.baevkir.sessionbot.text;

import io.github.baevkir.sessionbot.TelegramHtml;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** The nodes a {@link Text} is built from, and how they render. An element with no content renders nothing. */
final class TextNodes {

    private static final Pattern TAG = Pattern.compile("<[^>]*>");
    private static final Pattern ENTITY = Pattern.compile("&(?:lt|gt|amp|quot|#(\\d{1,7})|#[xX]([0-9a-fA-F]{1,6}));");

    private TextNodes() {
    }

    static Text text(Object part) {
        return switch (part) {
            case null -> Text.of();
            case Text text -> text;
            default -> new Plain(String.valueOf(part));
        };
    }

    static List<Text> texts(Object[] parts) {
        if (parts == null) {
            return List.of();
        }
        return Arrays.stream(parts).filter(Objects::nonNull).map(TextNodes::text).toList();
    }

    /** A value for a double-quoted attribute: {@code & < > "} escaped. */
    static String attribute(String value) {
        return TelegramHtml.escape(value).replace("\"", "&quot;");
    }

    static String html(Text text) {
        return switch (text) {
            case Plain plain -> TelegramHtml.escape(plain.value());
            case Trusted trusted -> trusted.markup();
            case Concat concat -> concat.parts().stream().map(TextNodes::html).collect(Collectors.joining());
            case Joined joined -> shown(joined).stream().map(TextNodes::html).collect(Collectors.joining(joined.separator()));
            case Element element -> isEmpty(element.body()) ? ""
                : "<" + element.tag() + element.attributes() + ">" + html(element.body()) + "</" + element.tag() + ">";
        };
    }

    static int length(Text text) {
        return switch (text) {
            case Plain plain -> plain.value().length();
            case Trusted trusted -> visibleLength(trusted.markup());
            case Concat concat -> concat.parts().stream().mapToInt(TextNodes::length).sum();
            case Joined joined -> {
                var shown = shown(joined);
                yield shown.stream().mapToInt(TextNodes::length).sum()
                    + Math.max(0, shown.size() - 1) * joined.separator().length();
            }
            case Element element -> length(element.body());
        };
    }

    static boolean isEmpty(Text text) {
        return switch (text) {
            case Plain plain -> plain.value().isEmpty();
            case Trusted trusted -> trusted.markup().isEmpty();
            case Concat concat -> concat.parts().stream().allMatch(TextNodes::isEmpty);
            case Joined joined -> joined.parts().stream().allMatch(TextNodes::isEmpty);
            case Element element -> isEmpty(element.body());
        };
    }

    private static List<Text> shown(Joined joined) {
        return joined.parts().stream().filter(part -> !isEmpty(part)).toList();
    }

    /** Telegram shows tags as nothing and an entity it decodes as its character; any other {@code &…;} stays literal. */
    private static int visibleLength(String html) {
        var visible = TAG.matcher(html).replaceAll("");
        var length = visible.length();
        var entities = ENTITY.matcher(visible);
        while (entities.find()) {
            length += decodedLength(entities) - entities.group().length();
        }
        return length;
    }

    private static int decodedLength(MatchResult entity) {
        var decimal = entity.group(1);
        var hexadecimal = entity.group(2);
        if (decimal == null && hexadecimal == null) {
            return 1;
        }
        var codePoint = decimal != null ? Integer.parseInt(decimal) : Integer.parseInt(hexadecimal, 16);
        return Character.isValidCodePoint(codePoint) ? Character.charCount(codePoint) : entity.group().length();
    }

    /** Text shown as is, escaped when rendered. */
    record Plain(String value) implements Text {
    }

    /** HTML kept unescaped. */
    record Trusted(String markup) implements Text {
    }

    /** Parts one after another. */
    record Concat(List<Text> parts) implements Text {
    }

    /** The parts that are not empty, with the separator between them. */
    record Joined(List<Text> parts, String separator) implements Text {
    }

    /** {@code <tag attributes>body</tag>}; the attributes are rendered already, with a leading space. */
    record Element(String tag, String attributes, Text body) implements Text {
    }
}
