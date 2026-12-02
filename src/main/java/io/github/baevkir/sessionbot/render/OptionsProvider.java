package io.github.baevkir.sessionbot.render;

import io.github.baevkir.sessionbot.CommandContext;
import org.reactivestreams.Publisher;

/**
 * Computes a parameter's options from the conversation, e.g. the caller's own records; a bean named by
 * {@code @Rendering(optionsProvider = ...)}. With {@code onlyOptions} it is called on every step of the conversation
 * once the parameter has an answer, so keep it cheap; an empty list leaves such a parameter unanswerable.
 */
@FunctionalInterface
public interface OptionsProvider {

    Publisher<ParameterOption> options(CommandContext context);
}
