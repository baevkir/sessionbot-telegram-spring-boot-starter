package io.github.baevkir.sessionbot.fixtures;

import io.github.baevkir.sessionbot.annotation.OnCallback;
import io.github.baevkir.sessionbot.annotation.Parameter;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.User;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicInteger;

/** {@code @OnCallback} handlers for the fixture actions; each reply names what it received. */
public class BoardActions {

    private final AtomicInteger calls = new AtomicInteger();

    @OnCallback
    public Mono<SendMessage> open(OpenBoard action, User from, String chatId) {
        return Mono.fromSupplier(() -> reply(chatId, "open:" + action.listId() + ":" + from.getUserName()));
    }

    @OnCallback
    public SendMessage rename(RenameList action, @Parameter("name") String name) {
        return reply(Fixtures.CHAT_ID + "", "rename:" + action.listId() + ":" + name);
    }

    @OnCallback
    public SendMessage search(SearchList action, @Parameter("note") String note) {
        return reply(Fixtures.CHAT_ID + "", "search:" + action.listId() + ":" + action.query() + ":" + note);
    }

    @OnCallback
    public SendMessage count(CountList action, @Parameter("count") Long count) {
        return reply(Fixtures.CHAT_ID + "", "count:" + action.listId() + ":" + count);
    }

    @OnCallback
    public SendMessage named(NamedList action) {
        return reply(Fixtures.CHAT_ID + "", "named:" + action.name());
    }

    @OnCallback
    public SendMessage move(MoveList action, Target target) {
        return reply(Fixtures.CHAT_ID + "", "move:" + action.listId() + ":" + target.board());
    }

    public int calls() {
        return calls.get();
    }

    private SendMessage reply(String chatId, String text) {
        calls.incrementAndGet();
        return SendMessage.builder().chatId(chatId).text(text).build();
    }

    public record Target(String board) {
    }
}
