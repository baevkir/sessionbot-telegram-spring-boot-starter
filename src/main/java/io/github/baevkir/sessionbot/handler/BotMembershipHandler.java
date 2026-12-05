package io.github.baevkir.sessionbot.handler;

import io.github.baevkir.sessionbot.CommandContext;
import org.reactivestreams.Publisher;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;

/**
 * Learns that the bot's own membership changed: a user blocked or unblocked it, or it was added to or removed from a
 * group or channel. Every bean gets each change, in bean order, without the {@code AuthInterceptor}: it is a fact
 * about the bot, and nothing is answered to the user.
 */
public interface BotMembershipHandler {

    Publisher<? extends PartialBotApiMethod<?>> changed(CommandContext context, BotMembership change);
}
