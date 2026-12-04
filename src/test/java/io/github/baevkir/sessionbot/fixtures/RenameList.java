package io.github.baevkir.sessionbot.fixtures;

import io.github.baevkir.sessionbot.annotation.CallbackAction;

@CallbackAction("rn")
public record RenameList(long listId) {
}
