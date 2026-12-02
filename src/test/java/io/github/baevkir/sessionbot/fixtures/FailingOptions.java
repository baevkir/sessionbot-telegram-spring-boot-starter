package io.github.baevkir.sessionbot.fixtures;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.render.OptionsProvider;
import io.github.baevkir.sessionbot.render.ParameterOption;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

/** A provider whose store is down. */
public class FailingOptions implements OptionsProvider {

    @Override
    public Publisher<ParameterOption> options(CommandContext context) {
        return Flux.error(new IllegalStateException("store down"));
    }
}
