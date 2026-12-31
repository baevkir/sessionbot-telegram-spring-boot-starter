package io.github.baevkir.sessionbot.form;

import io.github.baevkir.sessionbot.text.Text;
import org.reactivestreams.Publisher;

/** A card's text under its title, in place of a line per field. */
@FunctionalInterface
public interface FormSummary {
    Publisher<Text> summary(FormContext form);
}
