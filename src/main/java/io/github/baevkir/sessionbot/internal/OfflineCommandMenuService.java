package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.menu.CommandMenuService;
import org.telegram.telegrambots.meta.api.objects.User;
import reactor.core.publisher.Mono;

/** Without a token: there is no menu to change, so {@link #refresh} and {@link #reset} complete at once. */
public class OfflineCommandMenuService extends CommandMenuService {

    public OfflineCommandMenuService() {
        super(null, null);
    }

    @Override
    public Mono<Void> refresh(String chatId, User user) {
        return Mono.empty();
    }

    @Override
    public Mono<Void> reset(String chatId) {
        return Mono.empty();
    }
}
