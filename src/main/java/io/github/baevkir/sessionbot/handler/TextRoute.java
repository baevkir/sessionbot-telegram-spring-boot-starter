package io.github.baevkir.sessionbot.handler;

/**
 * What a {@link TextRouter} chose: a command id and the one answer it gets, verbatim. A null or
 * blank {@code argument} runs the command without one, so it asks for what it needs.
 */
public record TextRoute(String command, String argument) {
}
