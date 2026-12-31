package io.github.baevkir.sessionbot.form;

import org.reactivestreams.Publisher;

/** One card field's starting answer, a {@code @Default(provider = …)} bean; empty for none. */
@FunctionalInterface
public interface FormValue {
    Publisher<String> value(FormContext form);
}
