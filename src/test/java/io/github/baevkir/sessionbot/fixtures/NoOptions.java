package io.github.baevkir.sessionbot.fixtures;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.render.OptionsProvider;
import io.github.baevkir.sessionbot.render.ParameterOption;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

/** A provider with nothing to offer, as for a caller who has no records yet. */
public class NoOptions implements OptionsProvider {

    @Override
    public Publisher<ParameterOption> options(CommandContext context) {
        return Flux.empty();
    }
}
