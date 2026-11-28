package io.github.baevkir.sessionbot.handler;

/** A command a {@link TextRouter} may choose, with its description as the sender's menu shows it. */
public record CommandOption(String command, String description) {
}
