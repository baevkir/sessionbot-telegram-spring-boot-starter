package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import io.github.baevkir.sessionbot.TelegramCallException;
import io.github.baevkir.sessionbot.i18n.BotLabels;
import io.github.baevkir.sessionbot.screen.Response;
import lombok.extern.slf4j.Slf4j;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.objects.User;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * Carries out a command's {@link Response}. Its screens are rendered before the first call, so a bad one sends
 * nothing. The answer to the tap is emitted first, among the command's results, so the tap's claim applies to it;
 * the steps then run in order and emit nothing. A step that fails is logged and the next one runs.
 */
@Slf4j
public class ResponseExecutor {

    private final ScreenRenderer renderer;
    private final MessageScreenSender screens;
    private final MessageSender messageSender;
    private final BotLabels labels;

    public ResponseExecutor(ScreenRenderer renderer, MessageScreenSender screens, MessageSender messageSender,
                            BotLabels labels) {
        this.renderer = renderer;
        this.screens = screens;
        this.messageSender = messageSender;
        this.labels = labels;
    }

    public Flux<PartialBotApiMethod<?>> execute(Response response, CommandContext context) {
        return Flux.defer(() -> {
            var viewer = context.getUser();
            var calls = response.steps().stream().map(step -> call(step, context, viewer)).toList();
            var answer = response.answer().flatMap(given -> answer(given, context, viewer));
            return Flux.concat(
                Mono.justOrEmpty(answer),
                Flux.fromIterable(calls).concatMap(call -> run(call, context.getChatId())).thenMany(Flux.empty()));
        });
    }

    /** The answer to the update that completed the handler, when it is a tap. */
    private Optional<PartialBotApiMethod<?>> answer(Response.Answer answer, CommandContext context, User viewer) {
        var update = context.getCurrentUpdate().orElse(context.getCommandUpdate());
        var query = update == null ? null : update.getUpdate().getCallbackQuery();
        if (query == null) {
            log.debug("No tap to answer with '{}' in chat {}", answer.text(), context.getChatId());
            return Optional.empty();
        }
        return Optional.of(AnswerCallbackQuery.builder()
            .callbackQueryId(query.getId())
            .text(labels.resolve(answer.text(), viewer))
            .showAlert(answer.alert())
            .build());
    }

    /** The step's call, its screen rendered now. */
    private Supplier<Mono<?>> call(Response.Step step, CommandContext context, User viewer) {
        var chatId = context.getChatId();
        return switch (step) {
            case Response.OnCard onCard -> {
                var rendered = renderer.render(onCard.screen(), viewer);
                yield () -> screens.showOnCard(context, rendered);
            }
            case Response.Send send -> {
                var rendered = renderer.render(send.screen(), viewer);
                yield () -> screens.send(chatId, rendered);
            }
            case Response.Edit edit -> {
                var rendered = renderer.render(edit.screen(), viewer);
                yield () -> screens.show(MessageRef.chat(chatId, edit.messageId()), rendered);
            }
            case Response.Show show -> {
                var rendered = renderer.render(show.screen(), viewer);
                yield () -> screens.show(show.card(), rendered);
            }
            case Response.DeleteCard ignored -> () -> deleteCard(context);
            case Response.Delete delete -> () -> Flux.fromIterable(delete.messageIds())
                .concatMap(messageId -> remove(MessageRef.chat(chatId, messageId), chatId))
                .then();
            case Response.Remove remove -> () -> Flux.fromIterable(remove.messages())
                .concatMap(message -> remove(message, chatId))
                .then();
        };
    }

    private static Mono<Void> run(Supplier<Mono<?>> call, String chatId) {
        return Mono.defer(call).then().onErrorResume(error -> failed(chatId, error));
    }

    private Mono<Void> deleteCard(CommandContext context) {
        return context.getOpeningCallbackMessageRef()
            .map(card -> remove(card, context.getChatId()))
            .orElseGet(() -> {
                log.debug("No card to delete in chat {}", context.getChatId());
                return Mono.empty();
            });
    }

    /**
     * Deletes the message; one Telegram refuses to delete (over 48 hours old) loses its keyboard instead, and so
     * does an inline-mode one, which cannot be deleted.
     */
    private Mono<Void> remove(MessageRef message, String chatId) {
        var removed = message.delete().isEmpty()
            ? messageSender.edit(message.editKeyboard(null))
            : messageSender.delete(message).onErrorResume(MessageUnavailableException.class,
                refused -> messageSender.edit(message.editKeyboard(null)));
        return removed.onErrorResume(error -> failed(chatId, error));
    }

    /** Telegram's refusal is logged by the default {@link MessageSender} already; anything else is a warning here. */
    private static Mono<Void> failed(String chatId, Throwable error) {
        if (error instanceof TelegramCallException) {
            log.debug("A response step in chat {} failed", chatId, error);
        } else {
            log.warn("A response step in chat {} failed", chatId, error);
        }
        return Mono.empty();
    }
}
