package io.github.baevkir.sessionbot.fixtures;

import io.github.baevkir.sessionbot.annotation.CallbackAction;

@CallbackAction("sb")
public record OpenBoard(long listId) {
}
