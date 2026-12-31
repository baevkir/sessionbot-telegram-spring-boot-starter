package io.github.baevkir.sessionbot.form;

import org.reactivestreams.Publisher;

/**
 * A card's or group's starting values as a record that exists, such as a stored one being edited: each component, a
 * {@code null} one too, is its field's starting value. Empty leaves the fields to their {@code @Default}.
 */
@FunctionalInterface
public interface FormValues<T extends Record> {
    Publisher<T> values(FormContext form);
}
