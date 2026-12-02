package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.MessageExecutor;
import io.github.baevkir.sessionbot.UpdateWrapper;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import reactor.core.Disposable;
import reactor.core.Disposables;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Answers each callback query once, so its button stops spinning: when its dispatch ends, or at a deadline from
 * its arrival if that comes first; not at all when the command answered it itself.
 */
public final class CallbackAnswers {

    private final MessageExecutor messageExecutor;
    private final Duration timeout;
    private final Scheduler scheduler;

    public CallbackAnswers(MessageExecutor messageExecutor, Duration timeout, Scheduler scheduler) {
        this.messageExecutor = messageExecutor;
        this.timeout = timeout;
        this.scheduler = scheduler;
    }

    /** The answer an update owes: a callback query starts its deadline, anything else owes nothing. */
    public Pending arrived(UpdateWrapper update) {
        var query = update.getUpdate().getCallbackQuery();
        var pending = new Pending(update, query == null ? null : query.getId());
        if (pending.queryId != null) {
            pending.deadline.update(Mono.delay(timeout, scheduler).subscribe(tick -> pending.answer()));
        }
        return pending;
    }

    /** One update's answer, settled once its dispatch has ended. */
    public final class Pending {

        private final UpdateWrapper update;
        private final String queryId;
        private final AtomicBoolean answered = new AtomicBoolean();
        private final Disposable.Swap deadline = Disposables.swap();

        private Pending(UpdateWrapper update, String queryId) {
            this.update = update;
            this.queryId = queryId;
        }

        public UpdateWrapper update() {
            return update;
        }

        /** Notes what the dispatch sent: its own answer to this query means nothing more is owed. */
        public void sent(List<? extends PartialBotApiMethod<?>> results) {
            boolean answeredByCommand = queryId != null && results.stream()
                .anyMatch(result -> result instanceof AnswerCallbackQuery answer && queryId.equals(answer.getCallbackQueryId()));
            if (answeredByCommand) {
                answered.set(true);
            }
        }

        /** Stops the deadline and answers, unless the query is answered already. */
        public void settle() {
            deadline.dispose();
            answer();
        }

        private void answer() {
            if (queryId != null && answered.compareAndSet(false, true)) {
                messageExecutor.execute(AnswerCallbackQuery.builder().callbackQueryId(queryId).build());
            }
        }
    }
}
