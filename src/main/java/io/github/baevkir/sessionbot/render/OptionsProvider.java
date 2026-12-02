package io.github.baevkir.sessionbot.render;

import io.github.baevkir.sessionbot.CommandContext;
import org.reactivestreams.Publisher;

/**
 * Computes a parameter's options from the conversation, e.g. the caller's own records; a bean named by
 * {@code @Rendering(optionsProvider = ...)}. It is called when the parameter is asked for and again when it is
 * answered, so keep it cheap.
 */
@FunctionalInterface
public interface OptionsProvider {

    Publisher<ParameterOption> options(CommandContext context);
}
