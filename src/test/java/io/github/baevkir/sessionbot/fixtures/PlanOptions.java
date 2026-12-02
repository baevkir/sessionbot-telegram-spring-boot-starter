package io.github.baevkir.sessionbot.fixtures;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.render.OptionsProvider;
import io.github.baevkir.sessionbot.render.ParameterOption;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

/** Two plans, as an app's provider would compute them for the caller. */
public class PlanOptions implements OptionsProvider {

    @Override
    public Publisher<ParameterOption> options(CommandContext context) {
        return Flux.just(new ParameterOption("p1", "Plan 1"), new ParameterOption("p2", "Plan 2"));
    }
}
