package io.github.baevkir.sessionbot.form;

import org.reactivestreams.Publisher;

/** Whether a {@code @ShowWhen} field or group shows, read from the card's current answers. */
@FunctionalInterface
public interface FormCondition {
    Publisher<Boolean> test(FormContext form);
}
