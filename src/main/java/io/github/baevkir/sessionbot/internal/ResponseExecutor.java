package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.MessageSender;
import io.github.baevkir.sessionbot.MessageUnavailableException;
import io.github.baevkir.sessionbot.TelegramCallException;
import io.github.baevkir.sessionbot.i18n.BotLabels;
import io.github.baevkir.sessionbot.screen.Response;
import io.github.baevkir.sessionbot.screen.Screen;
import lombok.extern.slf4j.Slf4j;
import org.telegram.telegrambots.meta.api.methods.ActionType;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.reactivestreams.Publisher;
import org.telegram.telegrambots.meta.api.methods.send.SendChatAction;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Carries out a command's {@link Response}. Its screens are rendered before the first call, so a bad one sends
 * nothing. The answer to the tap is emitted first, among the command's results, so the tap's claim applies to it;
 * the steps then run in order and emit nothing. A step that fails is logged and the next one runs; a progress step's
 * failing result fails the response.
 */
@Slf4j
public class ResponseExecutor {

    private static final Duration TYPING_EVERY = Duration.ofSeconds(4);

    private final ScreenRenderer renderer;
    private final MessageScreenSender screens;
    private final MessageSender messageSender;
    private final BotLabels labels;
    private final Duration progressDelay;
    private final HomeCard homeCard;

    public ResponseExecutor(ScreenRenderer renderer, MessageScreenSender screens, MessageSender messageSender,
                            BotLabels labels) {
        this(renderer, screens, messageSender, labels, Duration.ofSeconds(1));
    }

    public ResponseExecutor(ScreenRenderer renderer, MessageScreenSender screens, MessageSender messageSender,
                            BotLabels labels, Duration progressDelay) {
        this(renderer, screens, messageSender, labels, progressDelay, new HomeCard(List::of, labels));
    }

    /** Waits {@code progressDelay} for a progress step's result before it sends the placeholder. */
    public ResponseExecutor(ScreenRenderer renderer, MessageScreenSender screens, MessageSender messageSender,
                            BotLabels labels, Duration progressDelay, HomeCard homeCard) {
        this.renderer = renderer;
        this.screens = screens;
        this.messageSender = messageSender;
        this.labels = labels;
        this.progressDelay = Objects.requireNonNull(progressDelay, "progressDelay");
        this.homeCard = homeCard;
    }

    public Flux<PartialBotApiMethod<?>> execute(Response response, CommandContext context) {
        return execute(response, context, start -> dropped(start, context));
    }

    /** As {@link #execute(Response, CommandContext)}, handing each {@link Response.Start} step to {@code starts}. */
    public Flux<PartialBotApiMethod<?>> execute(Response response, CommandContext context,
                                                Consumer<Response.Start> starts) {
        return carryOut(response.steps(), response.answer(), context, screens, starts, (step, shown) -> {
        }, false);
    }

    /**
     * Carries out a response as a prompt of {@code conversation}: its text sends are shaped as the conversation's
     * prompts, and each message a step shows is recorded as a prompt before the next step runs. A message it sends is
     * deleted at the end, but the one that becomes the conversation's card; a message it edits is kept, unless the
     * conversation sent it.
     */
    public Flux<PartialBotApiMethod<?>> prompt(Response response, ConversationState conversation) {
        return carryOut(response.steps(), response.answer(), conversation, screens.forPrompt(conversation),
            start -> dropped(start, conversation), (step, shown) -> record(step, shown, conversation), true);
    }

    private Flux<PartialBotApiMethod<?>> carryOut(List<Response.Step> steps, Optional<Response.Answer> given,
                                                  CommandContext context, MessageScreenSender sender,
                                                  Consumer<Response.Start> starts,
                                                  BiConsumer<Response.Step, MessageScreenSender.Shown> outcome,
                                                  boolean prompting) {
        return Flux.defer(() -> {
            var viewer = context.getUser();
            var calls = steps.stream()
                .<Supplier<Flux<PartialBotApiMethod<?>>>>map(step -> {
                    if (step instanceof Response.Progress progress) {
                        return prompting
                            ? () -> Mono.fromRunnable(() -> droppedProgress(context)).thenMany(Flux.empty())
                            : progress(progress, context, sender, starts, outcome);
                    }
                    if (step instanceof Response.Home) {
                        return () -> homeCard.screen(context).flatMapMany(card -> card
                            .map(screen -> carryOut(List.of(new Response.Send(screen)), Optional.empty(), context,
                                sender, starts, outcome, prompting))
                            .orElseGet(() -> {
                                log.debug("No home card for chat {}: no command it may use has a button",
                                    context.getChatId());
                                return Flux.empty();
                            }));
                    }
                    var call = call(step, context, viewer, sender, starts);
                    return () -> run(() -> Flux.from(call.get()).doOnNext(shown -> outcome.accept(step, shown)),
                        context.getChatId()).thenMany(Flux.empty());
                })
                .toList();
            var answer = given.flatMap(tapAnswer -> answer(tapAnswer, context, viewer));
            return Flux.concat(Mono.justOrEmpty(answer), Flux.fromIterable(calls).concatMap(Supplier::get));
        });
    }

    /**
     * Carries out a progress step: "typing" until the result comes, and the placeholder unless the result comes within
     * the delay, its first screen then shown on the placeholder. The result's own steps run as any response's.
     */
    private Supplier<Flux<PartialBotApiMethod<?>>> progress(Response.Progress progress, CommandContext context,
                                                           MessageScreenSender sender, Consumer<Response.Start> starts,
                                                           BiConsumer<Response.Step, MessageScreenSender.Shown> outcome) {
        var single = renderer.render(progress.placeholder(), context.getUser()).requireSingle();
        var placeholder = progress.onCard() ? single : sendable(single);
        return () -> Flux.deferContextual(view -> {
            // one subscription to the result, which the race with the delay never cancels
            Sinks.One<Response> arrived = Sinks.one();
            var result = arrived.asMono();
            var typing = typing(context, result).thenMany(Flux.<PartialBotApiMethod<?>>empty());
            var shown = early(result).flatMapMany(early -> early
                .map(response -> carryOut(response.steps(), response.answer(), context, sender, starts, outcome, false))
                .orElseGet(() -> placed(progress, placeholder, context, sender)
                    .flatMapMany(placed -> result
                        .flatMapMany(response -> placed
                            .map(spot -> onPlaceholder(response.steps(), spot.ref(), context)
                                .map(steps -> carryOut(steps, response.answer(), context, sender, starts, outcome,
                                    false))
                                .orElseGet(() -> clear(spot).thenMany(carryOut(response.steps(), response.answer(),
                                    context, sender, starts, outcome, false))))
                            .orElseGet(() -> carryOut(response.steps(), response.answer(), context, sender, starts,
                                outcome, false)))
                        .onErrorResume(error -> placed.map(this::clear).orElse(Mono.empty())
                            .then(Mono.error(error))))));
            // off the caller's thread, so a blocking result still gets its placeholder
            var work = progress.result().defaultIfEmpty(Response.empty()).contextWrite(view)
                .subscribeOn(Schedulers.boundedElastic())
                .subscribe(arrived::tryEmitValue, arrived::tryEmitError);
            return Flux.merge(typing, shown).doFinally(signal -> work.dispose());
        });
    }

    /** The result, when it comes within the delay; empty, so the placeholder is shown, when it does not. */
    private Mono<Optional<Response>> early(Mono<Response> result) {
        if (progressDelay.isZero()) {
            return Mono.just(Optional.empty());
        }
        return result.map(Optional::of).or(Mono.delay(progressDelay).thenReturn(Optional.empty()));
    }

    /**
     * Where the placeholder was shown, with the card it was shown on when that card can be put back; empty when
     * Telegram refused it.
     */
    private Mono<Optional<Placed>> placed(Response.Progress progress, ScreenRenderer.Rendered placeholder,
                                          CommandContext context, MessageScreenSender sender) {
        var card = ConversationState.cardMessageOf(context)
            .filter(Message.class::isInstance)
            .map(Message.class::cast)
            .filter(Message::hasText);
        Mono<MessageScreenSender.Shown> shown = progress.onCard()
            ? sender.shownOnCard(context, placeholder)
            : (context.isEphemeral()
                ? sender.sentEphemeral(context, placeholder)
                : sender.sentScreen(context.getChatId(), placeholder)).next();
        return shown.map(placed -> Optional.ofNullable(placed.ref()).map(ref -> new Placed(ref,
                progress.onCard() && placed.sent() == null && ref instanceof MessageRef.Chat ? card.orElse(null) : null)))
            .onErrorResume(error -> failed(error, "A placeholder in chat {} failed", context.getChatId())
                .then(Mono.empty()))
            .defaultIfEmpty(Optional.empty());
    }

    /**
     * The steps with the first that shows a screen where none is named shown on the placeholder instead; empty when
     * there is none, or it cannot go there (an album, or a screen for one member of a public conversation).
     */
    private static Optional<List<Response.Step>> onPlaceholder(List<Response.Step> steps, MessageRef placeholder,
                                                               CommandContext context) {
        var shown = new ArrayList<>(steps);
        for (int i = 0; i < shown.size(); i++) {
            var step = shown.get(i);
            var screen = unplacedScreenOf(step);
            if (screen.isEmpty()) {
                continue;
            }
            var forOneMember = step instanceof Response.SendEphemeral || step instanceof Response.OnCardEphemeral;
            var forOneMemberHere = context.isEphemeral() || MessageScreenSender.inPrivateChat(context);
            if (!screen.get().items().isEmpty() || forOneMember && !forOneMemberHere) {
                return Optional.empty();
            }
            shown.set(i, new Response.Show(placeholder, screen.get()));
            return Optional.of(shown);
        }
        return Optional.empty();
    }

    /** The screen of a step that names no message to show it on. */
    private static Optional<Screen> unplacedScreenOf(Response.Step step) {
        return switch (step) {
            case Response.OnCard onCard -> Optional.of(onCard.screen());
            case Response.Send send -> Optional.of(send.screen());
            case Response.SendEphemeral send -> Optional.of(send.screen());
            case Response.OnCardEphemeral onCard -> Optional.of(onCard.screen());
            default -> Optional.empty();
        };
    }

    /** Takes the placeholder away: the card it was shown on gets its own text and keyboard back, else it is deleted. */
    private Mono<Void> clear(Placed placed) {
        if (placed.card() == null || !(placed.ref() instanceof MessageRef.Chat chat)) {
            return remove(placed.ref());
        }
        var card = placed.card();
        var restore = EditMessageText.builder()
            .chatId(chat.chatId())
            .messageId(chat.messageId())
            .businessConnectionId(chat.businessConnectionId())
            .text(card.getText())
            .replyMarkup(card.getReplyMarkup());
        if (card.getEntities() != null) {
            restore.entities(card.getEntities());
        }
        return messageSender.edit(restore.build())
            .onErrorResume(error -> failed(error, "Restoring card {} failed", chat));
    }

    /** Telegram's "typing", at once and every few seconds until the result comes; none in a private conversation. */
    private Flux<?> typing(CommandContext context, Mono<Response> result) {
        if (context.isEphemeral() || context.getChatId() == null) {
            return Flux.empty();
        }
        var typing = SendChatAction.builder().chatId(context.getChatId()).action(ActionType.TYPING.toString()).build();
        return Flux.interval(Duration.ZERO, TYPING_EVERY)
            .onBackpressureDrop()
            .concatMap(tick -> ExecutorMessageSender.quietOf(messageSender).execute(typing)
                .onErrorResume(error -> Mono.empty()))
            .takeUntilOther(result.materialize());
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

    /** The step's call, its screen rendered now; it emits where each screen it shows ended up. */
    private Supplier<Publisher<MessageScreenSender.Shown>> call(Response.Step step, CommandContext context, User viewer,
                                                                MessageScreenSender sender,
                                                                Consumer<Response.Start> starts) {
        var chatId = context.getChatId();
        return switch (step) {
            case Response.OnCard onCard -> {
                var rendered = renderer.render(onCard.screen(), viewer).requireSingle();
                yield () -> sender.shownOnCard(context, rendered);
            }
            case Response.Send send -> {
                var rendered = sendable(renderer.render(send.screen(), viewer));
                yield context.isEphemeral()
                    ? () -> sender.sentEphemeral(context, rendered)
                    : () -> sender.sentScreen(chatId, rendered);
            }
            case Response.SendEphemeral send -> {
                var rendered = sendable(renderer.render(send.screen(), viewer));
                yield () -> sender.sentEphemeral(context, rendered);
            }
            case Response.OnCardEphemeral onCard -> {
                var rendered = renderer.render(onCard.screen(), viewer).requireSingle();
                yield () -> sender.shownOnCardEphemeral(context, rendered);
            }
            case Response.Edit edit -> {
                var rendered = renderer.render(edit.screen(), viewer).requireSingle();
                yield () -> sender.shownOn(context, MessageRef.chat(chatId, edit.messageId()), rendered);
            }
            case Response.Show show -> {
                var rendered = renderer.render(show.screen(), viewer).requireSingle();
                yield () -> sender.shownOn(context, show.card(), rendered);
            }
            case Response.DeleteCard ignored -> () -> deleteCard(context).then(Mono.empty());
            case Response.Delete delete -> () -> Flux.fromIterable(delete.messageIds())
                .concatMap(messageId -> remove(MessageRef.chat(chatId, messageId)))
                .then(Mono.empty());
            case Response.Remove remove -> () -> Flux.fromIterable(remove.messages())
                .concatMap(this::remove)
                .then(Mono.empty());
            case Response.Start start -> () -> Mono.<MessageScreenSender.Shown>fromRunnable(() -> starts.accept(start));
            case Response.Progress ignored -> throw new IllegalStateException("A progress step is carried out apart");
            case Response.Home ignored -> throw new IllegalStateException("A home step is carried out apart");
        };
    }

    private static void dropped(Response.Start start, CommandContext context) {
        log.warn("Response.start('{}') in chat {} dropped: only a bare handler's response opens a command",
            start.command(), context.getChatId());
    }

    private static void droppedProgress(CommandContext context) {
        log.warn("Response.progress in chat {} dropped: a prompt shows no placeholder", context.getChatId());
    }

    /** Records what a prompt's step showed: an edit is kept, a card step's new message may move the card. */
    private static void record(Response.Step step, MessageScreenSender.Shown shown, ConversationState conversation) {
        if (shown.sent() == null) {
            conversation.addKeptPrompt(shown.ref());
        } else if (movesCard(step, shown, conversation)) {
            conversation.moveCard(shown.sent(), shown.cardRemoved());
        } else {
            conversation.addQuestionMessage(shown.sent());
        }
    }

    /**
     * Whether a card step's new message becomes the card: not one sent with a {@code ForceReply}, which no edit can
     * change, nor one member's copy of a public conversation's card.
     */
    private static boolean movesCard(Response.Step step, MessageScreenSender.Shown shown,
                                     ConversationState conversation) {
        if (shown.forcedReply()) {
            return false;
        }
        return switch (step) {
            case Response.OnCard ignored -> true;
            case Response.OnCardEphemeral ignored -> conversation.isEphemeral() || conversation.getCardRef().isEmpty()
                || !(shown.ref() instanceof MessageRef.Ephemeral);
            default -> false;
        };
    }

    /** A screen a send step can send: a caption or keyboard change is no message, so the response fails now. */
    private static ScreenRenderer.Rendered sendable(ScreenRenderer.Rendered rendered) {
        if (!rendered.sendable()) {
            throw new IllegalArgumentException(
                "Screen.caption and Screen.unchanged() only edit a message: show them on a card instead of sending");
        }
        return rendered;
    }

    private static Mono<Void> run(Supplier<Flux<MessageScreenSender.Shown>> call, String chatId) {
        return Flux.defer(call).then()
            .onErrorResume(error -> failed(error, "A response step in chat {} failed", chatId));
    }

    private Mono<Void> deleteCard(CommandContext context) {
        return ConversationState.cardRefOf(context)
            .map(this::remove)
            .orElseGet(() -> {
                log.debug("No card to delete in chat {}", context.getChatId());
                return Mono.empty();
            });
    }

    /**
     * Deletes the message; one Telegram refuses to delete (over 48 hours old) loses its keyboard instead, and so
     * does an inline-mode one, which cannot be deleted.
     */
    private Mono<Void> remove(MessageRef message) {
        var removed = message.delete().isEmpty()
            ? messageSender.edit(message.editKeyboard(null))
            : MessageDeletes.deleteOrKeep(messageSender, message).onErrorResume(MessageUnavailableException.class,
                refused -> messageSender.edit(message.editKeyboard(null)));
        return removed.onErrorResume(error -> failed(error, "Removing message {} failed", message));
    }

    /** Telegram's refusal is logged by the default {@link MessageSender} already; anything else is a warning here. */
    private static Mono<Void> failed(Throwable error, String format, Object subject) {
        if (error instanceof TelegramCallException) {
            log.debug(format, subject, error);
        } else {
            log.warn(format, subject, error);
        }
        return Mono.empty();
    }

    /** Where a placeholder was shown, and the card it replaced there, or {@code null} when it replaced none. */
    private record Placed(MessageRef ref, Message card) {
    }
}
