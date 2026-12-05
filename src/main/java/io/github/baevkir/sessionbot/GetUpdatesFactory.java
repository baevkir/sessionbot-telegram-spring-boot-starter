package io.github.baevkir.sessionbot;

import org.telegram.telegrambots.meta.api.methods.updates.GetUpdates;

/**
 * Builds each long poll's request to Telegram from the id of the last update received. The starter's bean asks for
 * {@code sessionbot.telegram.allowed-updates}, 100 updates at most, waiting up to 50 seconds; declare your own to
 * change any of it.
 */
@FunctionalInterface
public interface GetUpdatesFactory {

    GetUpdates create(int lastUpdateId);
}
