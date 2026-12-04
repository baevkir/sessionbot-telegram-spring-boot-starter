package io.github.baevkir.sessionbot.fixtures;

import io.github.baevkir.sessionbot.annotation.CallbackAction;

import java.util.Objects;

@CallbackAction("nl")
public record NamedList(String name) {

    public NamedList {
        Objects.requireNonNull(name, "name");
    }
}
