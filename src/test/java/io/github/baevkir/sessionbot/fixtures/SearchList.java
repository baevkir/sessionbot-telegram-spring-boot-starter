package io.github.baevkir.sessionbot.fixtures;

import io.github.baevkir.sessionbot.annotation.CallbackAction;

@CallbackAction("se")
public record SearchList(long listId, String query) {
}
