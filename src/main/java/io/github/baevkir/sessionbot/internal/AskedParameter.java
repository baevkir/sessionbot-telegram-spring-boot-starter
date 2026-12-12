package io.github.baevkir.sessionbot.internal;

/** The parameter a prompt asks: its name, and its position in the template of the method that asked it. */
public record AskedParameter(String name, int position) {
}
