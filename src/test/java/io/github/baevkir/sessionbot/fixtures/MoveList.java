package io.github.baevkir.sessionbot.fixtures;

import io.github.baevkir.sessionbot.annotation.CallbackAction;

@CallbackAction("mv")
public record MoveList(long listId) {
}
