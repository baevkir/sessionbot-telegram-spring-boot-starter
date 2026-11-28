package io.github.baevkir.sessionbot.handler;

import io.github.baevkir.sessionbot.CommandContext;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Picks the command a plain text means once no {@link ReplyHandler} claims it and no {@link TextHandler}
 * supports it; that command then runs as if the sender had typed {@code /command argument}. {@code options}
 * are the visible commands the sender's guards permit. Only the first bean in order is asked, and an
 * empty result, an error or a command the bot does not have shows {@code /help}. The chat waits for the
 * route, so an implementation bounds its own latency.
 */
public interface TextRouter {

    Mono<TextRoute> route(CommandContext context, String text, List<CommandOption> options);
}
