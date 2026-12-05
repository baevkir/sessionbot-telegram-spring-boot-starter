package io.github.baevkir.sessionbot.fixtures;

import io.github.baevkir.sessionbot.annotation.CallbackAction;

@CallbackAction("ct")
public record CountList(long listId) {
}
