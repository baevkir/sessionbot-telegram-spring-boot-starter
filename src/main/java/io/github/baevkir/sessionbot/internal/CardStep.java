package io.github.baevkir.sessionbot.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.baevkir.sessionbot.CommandBuilder;
import io.github.baevkir.sessionbot.MessageRef;
import io.github.baevkir.sessionbot.TelegramHtml;
import io.github.baevkir.sessionbot.UpdateWrapper;
import io.github.baevkir.sessionbot.annotation.Form;
import io.github.baevkir.sessionbot.error.BotCommandException;
import io.github.baevkir.sessionbot.form.FormContext;
import io.github.baevkir.sessionbot.form.FormSummary;
import io.github.baevkir.sessionbot.form.FormValue;
import io.github.baevkir.sessionbot.form.FormValues;
import io.github.baevkir.sessionbot.i18n.BotLabels;
import io.github.baevkir.sessionbot.render.ParameterOption;
import org.springframework.context.ApplicationContext;
import org.telegram.telegrambots.meta.api.methods.ParseMode;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditEphemeralMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditEphemeralMessageText;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.lang.reflect.InvocationTargetException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The step of a method that takes a {@code @Form(layout = CARD)} record: the card, one message drawn from the answers,
 * its fields' starting values written as answers when it opens.
 */
final class CardStep {

    /** As {@code OptionRows} lays out a parameter's options. */
    private static final int BUTTONS_PER_ROW = 3;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final ParameterOptions parameterOptions;
    private final ObjectMapper mapper;
    private final Supplier<BotLabels> labels;
    private final ApplicationContext applicationContext;
    private final FormStep.Prompter prompter;
    /** The {@code @OnCallback} method's action type; {@code null} for a command. */
    private final ActionType action;

    CardStep(ParameterOptions parameterOptions, ObjectMapper mapper, Supplier<BotLabels> labels,
             ApplicationContext applicationContext, FormStep.Prompter prompter, ActionType action) {
        this.parameterOptions = parameterOptions;
        this.mapper = mapper;
        this.labels = labels;
        this.applicationContext = applicationContext;
        this.prompter = prompter;
        this.action = action;
    }

    /**
     * Whether a tap is a card's: its data carries the form marker, or the tapped message's keyboard holds a button
     * whose data does, as a renderer's keyboard on the card holds Back. A tap that starts a command is no card's.
     */
    static boolean isCardTap(UpdateWrapper update) {
        if (!update.getUpdate().hasCallbackQuery() || update.isCommand()) {
            return false;
        }
        if (update.getDynamicParams().hasParam(CommandConstants.FORM_DYNAMIC_PARAM)) {
            return true;
        }
        return update.getCallbackMessage()
            .filter(Message.class::isInstance)
            .map(tapped -> ((Message) tapped).getReplyMarkup())
            .filter(keyboard -> keyboard.getKeyboard() != null)
            .filter(keyboard -> keyboard.getKeyboard().stream()
                .flatMap(List::stream)
                .map(InlineKeyboardButton::getCallbackData)
                .filter(Objects::nonNull)
                .anyMatch(data -> MessageDescriptor.parse(data).getDynamicParams()
                    .hasParam(CommandConstants.FORM_DYNAMIC_PARAM)))
            .isPresent();
    }

    /** Opens the card on its first call, writing its starting values, and sends it; a later call edits it. */
    Flux<PartialBotApiMethod<?>> show(ConversationState conversation, MethodDescriptor method, ParameterRecord card) {
        var form = card.card().orElseThrow();
        return Mono.defer(() -> conversation.cardOpened() ? Mono.<Void>empty() : open(conversation, method, form))
            .thenMany(Flux.defer(() -> draw(conversation, method, form, Optional.empty())))
            .onErrorMap(error -> commandError(conversation, error));
    }

    /** The card drawn with {@code refusal}, a refusal's HTML, as its last line; the next drawing leaves it out. */
    Flux<PartialBotApiMethod<?>> refused(ConversationState conversation, MethodDescriptor method, ParameterRecord card,
                                         String refusal) {
        return Flux.defer(() -> draw(conversation, method, card.card().orElseThrow(), Optional.of(refusal)))
            .onErrorMap(error -> commandError(conversation, error));
    }

    /** Evaluates the card's conditions, as before each drawing; Save reads what they hide. */
    Mono<Void> evaluate(ConversationState conversation, MethodDescriptor method, ParameterRecord card) {
        return Mono.defer(() -> conditions(contextOf(conversation, method), card.card().orElseThrow()))
            .onErrorMap(error -> commandError(conversation, error));
    }

    /** The members the latest evaluation hid on the card of {@code method}. */
    Set<String> hiddenPaths(ConversationState conversation, MethodDescriptor method) {
        return conversation.getCardContext()
            .filter(context -> context.method() == method)
            .map(CardContext::hiddenPaths)
            .orElse(Set.of());
    }

    /** The names of the visible required fields without a value, which Save refuses. */
    List<String> missing(ConversationState conversation, MethodDescriptor method, ParameterRecord card) {
        var fieldLabels = labels.get();
        var hidden = hiddenPaths(conversation, method);
        return card.card().orElseThrow().fields().stream()
            .filter(ParameterDescriptor::isRequired)
            .filter(field -> !CardForm.isHidden(field.getName(), hidden))
            .filter(field -> isNone(answerAt(conversation, method.getPlaceholderIndexes().get(field.getName()))))
            .map(field -> fieldLabels.resolve(field.getDisplayName(), conversation))
            .toList();
    }

    /**
     * Opens {@code field} through its renderer, asked as {@code text}: a keyboard shows on the card with a Back row, a
     * text prompt is sent under the card, in place of one sent for the field before.
     */
    Flux<PartialBotApiMethod<?>> open(ConversationState conversation, MethodDescriptor method, ParameterRecord card,
                                      ParameterDescriptor field, String text) {
        return Flux.defer(() -> {
            var position = method.getPlaceholderIndexes().get(field.getName());
            var before = promptOf(conversation, field.getName());
            conversation.cardAsks(new AskedParameter(field.getName(), position));
            return Flux.<PartialBotApiMethod<?>>from(prompter.prompt(field, position, conversation, text))
                .<PartialBotApiMethod<?>>map(asked -> onCard(conversation, asked))
                .concatWith(Flux.defer(() -> superseded(conversation, field.getName(), before)));
        });
    }

    /**
     * Writes each field's starting value where no answer is: the form's or its group's {@code values}, a record that
     * covers its fields whole, else the field's {@code @Default}.
     */
    private Mono<Void> open(ConversationState conversation, MethodDescriptor method, CardForm card) {
        var context = contextOf(conversation, method);
        return recordOf(card.type().getAnnotation(Form.class).values(), context)
            .defaultIfEmpty(Source.NONE)
            .flatMap(source -> fill(conversation, method, card.members(), source, context))
            .then(Mono.fromRunnable(conversation::openCard));
    }

    private Mono<Void> fill(ConversationState conversation, MethodDescriptor method, List<CardForm.Member> members,
                            Source source, FormContext context) {
        return Flux.fromIterable(members)
            .concatMap(member -> switch (member) {
                case CardForm.Field field -> fillField(conversation, method, field, source.of(field.component()),
                    context);
                case CardForm.Section section -> section.values()
                    .map(values -> recordOf(values, context).defaultIfEmpty(Source.NONE))
                    .orElseGet(() -> Mono.just(source.of(section.path())))
                    .flatMap(sectionSource -> fill(conversation, method, section.members(), sectionSource, context));
            })
            .then();
    }

    private Mono<Void> fillField(ConversationState conversation, MethodDescriptor method, CardForm.Field field,
                                 Source source, FormContext context) {
        var position = method.getPlaceholderIndexes().get(field.path());
        if (answerAt(conversation, position) != null) {
            // an answer the form was opened with stays
            return Mono.empty();
        }
        Mono<String> starting;
        if (source.covers()) {
            starting = source.record() != null
                ? Mono.just(answerOf(source.record()))
                : field.parameter().isRequired() ? Mono.empty() : Mono.just("");
        } else {
            starting = field.preset().map(preset -> preset.value().length > 0
                    ? Mono.just(preset.value()[0])
                    : preset.provider() == FormValue.class
                        ? Mono.<String>empty()
                        : Mono.from(applicationContext.getBean(preset.provider()).value(context)))
                .orElseGet(Mono::empty);
        }
        return starting.doOnNext(answer -> conversation.write(position, List.of(answer))).then();
    }

    @SuppressWarnings("rawtypes")
    private Mono<Source> recordOf(Class<? extends FormValues> type, FormContext context) {
        if (type == FormValues.class) {
            return Mono.empty();
        }
        FormValues<?> values = applicationContext.getBean(type);
        return Mono.<Object>from(values.values(context)).map(Source::covering);
    }

    /** The card's context, made when its card first shows. */
    private CardContext contextOf(ConversationState conversation, MethodDescriptor method) {
        return conversation.getCardContext()
            .filter(context -> context.method() == method)
            .orElseGet(() -> {
                var context = new CardContext(conversation, method, mapper, action);
                conversation.cardContext(context);
                return context;
            });
    }

    /** Each member's condition in declaration order, with what the conditions before it hid; Save reads the result. */
    private Mono<Void> conditions(CardContext context, CardForm card) {
        return Mono.fromRunnable(context::showAll).then(conditions(context, card.members()));
    }

    private Mono<Void> conditions(CardContext context, List<CardForm.Member> members) {
        return Flux.fromIterable(members)
            .concatMap(member -> shows(member, context).flatMap(shown -> {
                if (!shown) {
                    context.hide(member.path());
                    return Mono.<Void>empty();
                }
                return member instanceof CardForm.Section section
                    ? conditions(context, section.members())
                    : Mono.<Void>empty();
            }))
            .then();
    }

    /** Whether the member shows: always without {@code @ShowWhen}, and hidden when its condition gives nothing. */
    private Mono<Boolean> shows(CardForm.Member member, CardContext context) {
        return member.showWhen()
            .map(type -> Mono.from(applicationContext.getBean(type).test(context)).defaultIfEmpty(false))
            .orElseGet(() -> Mono.just(true));
    }

    /**
     * The card: its title, a line per visible field or the summary, the refusal if any, each visible field's rows,
     * then Save and Cancel.
     */
    private Flux<PartialBotApiMethod<?>> draw(ConversationState conversation, MethodDescriptor method, CardForm card,
                                              Optional<String> refusal) {
        var context = contextOf(conversation, method);
        return conditions(context, card)
            .then(Flux.fromIterable(card.fields())
                .filter(field -> !context.isHidden(field.getName()))
                .concatMap(field -> drawField(conversation, method, field))
                .collectList())
            .zipWhen(drawn -> summary(conversation, card, context))
            .flatMapMany(drawing -> {
                var drawn = drawing.getT1();
                var text = text(conversation, card, drawn, drawing.getT2(), refusal);
                var keyboard = keyboard(conversation, drawn);
                var openPrompt = conversation.getCardAsks().flatMap(asked -> promptOf(conversation, asked.name()));
                conversation.cardAsks(null)
                    .showsCardTextFields(drawn.stream().flatMap(field -> field.textField().stream()).toList());
                var shown = conversation.getFormCard();
                var current = new Drawing(text, keyboard);
                var unchanged = conversation.getCardDrawing().filter(current::equals).isPresent();
                conversation.cardDrawing(current);
                if (shown.isPresent()) {
                    // the card is back, so the open field's text prompt has done its work; Telegram refuses an
                    // edit that changes nothing
                    var edit = unchanged
                        ? Flux.<PartialBotApiMethod<?>>empty()
                        : Flux.<PartialBotApiMethod<?>>just(shown.get().editText(text, ParseMode.HTML, keyboard));
                    return edit.concatWith(Flux.defer(() -> deleted(conversation, openPrompt)));
                }
                var send = SendMessage.builder()
                    .chatId(conversation.getChatId())
                    .text(text)
                    .parseMode(ParseMode.HTML)
                    .replyMarkup(keyboard)
                    .build();
                var before = conversation.getQuestionMessages().size();
                return Flux.<PartialBotApiMethod<?>>just(send)
                    .concatWith(Mono.fromRunnable(() -> recordCard(conversation, before)));
            });
    }

    private Mono<DrawnField> drawField(ConversationState conversation, MethodDescriptor method,
                                       ParameterDescriptor field) {
        var position = method.getPlaceholderIndexes().get(field.getName());
        var answer = answerAt(conversation, position);
        return parameterOptions.of(field, conversation).map(options -> {
            var fieldLabels = labels.get();
            var none = isNone(answer);
            var display = none
                ? fieldLabels.formNone(conversation)
                : displayValue(field, answer, options, conversation);
            var line = fieldLabels.formValue(conversation,
                CommandsDispatcher.escapedDisplayName(field, conversation, fieldLabels), TelegramHtml.escape(display));
            var shown = new ShownField(field, position, none ? null : answer, display, options);
            var textField = field.isRequired() && field.getParameterType() == String.class && options.isEmpty()
                ? Optional.of(new AskedParameter(field.getName(), position))
                : Optional.<AskedParameter>empty();
            return new DrawnField(line, rows(conversation, shown), textField);
        });
    }

    /** The summary bean's HTML, empty when it gives none; no summary when the form names no bean. */
    private Mono<Optional<String>> summary(ConversationState conversation, CardForm card, CardContext context) {
        var type = card.type().getAnnotation(Form.class).summary();
        if (type == FormSummary.class) {
            return Mono.just(Optional.empty());
        }
        return Mono.from(applicationContext.getBean(type).summary(context))
            .map(summary -> labels.get().html(summary, conversation.getUser()))
            .defaultIfEmpty("")
            .map(Optional::of);
    }

    private String text(ConversationState conversation, CardForm card, List<DrawnField> drawn,
                        Optional<String> summary, Optional<String> refusal) {
        var lines = new ArrayList<String>();
        var title = card.type().getAnnotation(Form.class).title();
        if (!title.isEmpty()) {
            lines.add(TelegramHtml.escape(labels.get().resolve(title, conversation)));
        }
        summary.ifPresentOrElse(text -> {
            if (!text.isEmpty()) {
                lines.add(text);
            }
        }, () -> drawn.forEach(field -> lines.add(field.line())));
        refusal.ifPresent(lines::add);
        return String.join("\n", lines);
    }

    private InlineKeyboardMarkup keyboard(ConversationState conversation, List<DrawnField> drawn) {
        var rows = new ArrayList<InlineKeyboardRow>();
        drawn.forEach(field -> rows.addAll(field.rows()));
        rows.add(new InlineKeyboardRow(
            button(labels.get().formSave(conversation), event(CommandConstants.FORM_SAVE)),
            button(labels.get().formCancel(conversation), event(CommandConstants.FORM_CANCEL))));
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    /**
     * A field's buttons: a {@code Boolean} without options is one toggle, with two options one button showing the
     * current one; otherwise "none" for an optional field, its options with the current one ticked, and "Other…"
     * unless the options restrict it. A field without options opens its renderer.
     */
    private List<InlineKeyboardRow> rows(ConversationState conversation, ShownField field) {
        var fieldLabels = labels.get();
        var parameter = field.parameter();
        var name = fieldLabels.resolve(parameter.getDisplayName(), conversation);
        var type = parameter.getParameterType();
        var options = field.options();
        if (type == Boolean.class || type == boolean.class) {
            if (options.isEmpty()) {
                var on = Boolean.parseBoolean(field.answer());
                return List.of(new InlineKeyboardRow(button(on ? fieldLabels.formSelected(conversation, name) : name,
                    answer(String.valueOf(!on), field.position()))));
            }
            if (options.size() == 2) {
                var current = options.stream().filter(option -> option.value().equals(field.answer())).findFirst()
                    .orElse(options.getFirst());
                var other = options.getFirst() == current ? options.getLast() : options.getFirst();
                return List.of(new InlineKeyboardRow(button(fieldLabels.resolve(current.label(), conversation),
                    answer(other.value(), field.position()))));
            }
        }
        var buttons = new ArrayList<InlineKeyboardButton>();
        var noneOption = options.stream().filter(option -> option.value().isEmpty()).findFirst();
        if (!parameter.isRequired() && noneOption.isEmpty()) {
            buttons.add(noneButton(fieldLabels.formNone(conversation), field, conversation));
        }
        if (options.isEmpty()) {
            var text = field.answer() == null || type == String.class
                ? fieldLabels.formEdit(conversation, name)
                : fieldLabels.formSelected(conversation, field.display());
            buttons.add(button(text, open(field.position())));
            return chunked(buttons);
        }
        for (var option : options) {
            var label = fieldLabels.resolve(option.label(), conversation);
            if (option.value().isEmpty()) {
                if (!parameter.isRequired()) {
                    buttons.add(noneButton(label, field, conversation));
                }
                continue;
            }
            var ticked = option.value().equals(field.answer());
            buttons.add(button(ticked ? fieldLabels.formSelected(conversation, label) : label,
                answer(option.value(), field.position())));
        }
        if (!parameter.isOnlyOptions() && !type.isEnum()) {
            var other = field.answer() != null
                && options.stream().noneMatch(option -> option.value().equals(field.answer()));
            buttons.add(button(other ? fieldLabels.formSelected(conversation, field.display())
                : fieldLabels.formOther(conversation), open(field.position())));
        }
        return chunked(buttons);
    }

    private InlineKeyboardButton noneButton(String label, ShownField field, ConversationState conversation) {
        var text = field.answer() == null ? labels.get().formSelected(conversation, label) : label;
        return button(text, CommandBuilder.create().skipAnswer(field.position())
            .addParam(CommandConstants.FORM_DYNAMIC_PARAM).build());
    }

    /**
     * The answer as the card reads it: the label of the option it is, yes or no for a {@code Boolean}, a date or a
     * time in the viewer's language, else the answer as given.
     */
    private String displayValue(ParameterDescriptor field, String answer, List<ParameterOption> options,
                                ConversationState conversation) {
        var fieldLabels = labels.get();
        var option = options.stream().filter(candidate -> candidate.value().equals(answer)).findFirst();
        if (option.isPresent()) {
            return fieldLabels.resolve(option.get().label(), conversation);
        }
        var type = field.getParameterType();
        try {
            if (type == Boolean.class || type == boolean.class) {
                return Boolean.parseBoolean(answer) ? fieldLabels.yes(conversation) : fieldLabels.no(conversation);
            }
            if (type == LocalDate.class) {
                var date = LocalDate.parse(answer);
                var sameYear = date.getYear() == LocalDate.now(clock()).getYear();
                var pattern = sameYear
                    ? fieldLabels.formDate(conversation)
                    : fieldLabels.formDateWithYear(conversation);
                return date.format(DateTimeFormatter.ofPattern(pattern, fieldLabels.locale(conversation)));
            }
            if (type == LocalTime.class) {
                return LocalTime.parse(answer).format(TIME);
            }
        } catch (DateTimeParseException ex) {
            // an answer typed in another format reads as given
            return answer;
        }
        return answer;
    }

    private Clock clock() {
        return applicationContext.getBeanProvider(Clock.class).getIfUnique(Clock::systemDefaultZone);
    }

    /**
     * The renderer's method as the card shows it: a keyboard it sends, or any edit, becomes an edit of the card with a
     * Back row; anything else, a text prompt above all, goes as it is.
     */
    private PartialBotApiMethod<?> onCard(ConversationState conversation, PartialBotApiMethod<?> asked) {
        var card = conversation.getFormCard();
        if (card.isEmpty()) {
            return asked;
        }
        var ref = card.get();
        PartialBotApiMethod<?> shown = switch (asked) {
            case SendMessage send when send.getReplyMarkup() instanceof InlineKeyboardMarkup keyboard ->
                ref.editText(send.getText(), send.getParseMode(), withBack(keyboard, conversation));
            case EditMessageReplyMarkup edit -> ref.editKeyboard(withBack(edit.getReplyMarkup(), conversation));
            case EditEphemeralMessageReplyMarkup edit ->
                ref.editKeyboard(withBack(edit.getReplyMarkup(), conversation));
            case EditMessageText edit ->
                ref.editText(edit.getText(), edit.getParseMode(), withBack(edit.getReplyMarkup(), conversation));
            case EditEphemeralMessageText edit ->
                ref.editText(edit.getText(), edit.getParseMode(), withBack(edit.getReplyMarkup(), conversation));
            default -> asked;
        };
        if (shown != asked) {
            // the renderer's keyboard shows on the card in place of the last drawing
            conversation.cardDrawing(null);
        }
        return shown;
    }

    private InlineKeyboardMarkup withBack(InlineKeyboardMarkup keyboard, ConversationState conversation) {
        var rows = new ArrayList<InlineKeyboardRow>();
        if (keyboard != null) {
            rows.addAll(keyboard.getKeyboard());
        }
        rows.add(new InlineKeyboardRow(button(labels.get().formBack(conversation), event(CommandConstants.FORM_BACK))));
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    /** The message that asked the card field {@code name} in a prompt of its own: never the card. */
    private static Optional<MessageRef> promptOf(ConversationState conversation, String name) {
        return conversation.shownMessage(name)
            .map(ConversationState::refOf)
            .filter(ref -> conversation.getFormCard().filter(ref::equals).isEmpty());
    }

    /** The delete of the prompt that asked the field before another one did. */
    private static Flux<PartialBotApiMethod<?>> superseded(ConversationState conversation, String name,
                                                           Optional<MessageRef> before) {
        var now = promptOf(conversation, name);
        return now.isPresent() && !now.equals(before) ? deleted(conversation, before) : Flux.empty();
    }

    private static Flux<PartialBotApiMethod<?>> deleted(ConversationState conversation, Optional<MessageRef> prompt) {
        if (prompt.isEmpty() || conversation.isDeleted(prompt.get())) {
            return Flux.empty();
        }
        conversation.markDeleted(prompt.get());
        return Flux.fromStream(prompt.get().delete().stream());
    }

    /** Whether a field's answer gives it no value: none yet, skipped, or the null marker. */
    private static boolean isNone(String answer) {
        return answer == null || answer.isEmpty() || CommandConstants.NULL_ANSWER.equals(answer);
    }

    private static Throwable commandError(ConversationState conversation, Throwable error) {
        return error instanceof BotCommandException ? error : new BotCommandException(conversation, error);
    }

    /** Records the card's message: the question message the send added, none when Telegram refused it. */
    private static void recordCard(ConversationState conversation, int questionsBefore) {
        var questions = conversation.getQuestionMessages();
        if (questions.size() > questionsBefore) {
            conversation.showsCard(ConversationState.refOf(questions.getLast()));
        }
    }

    private static List<InlineKeyboardRow> chunked(List<InlineKeyboardButton> buttons) {
        var rows = new ArrayList<InlineKeyboardRow>();
        for (int i = 0; i < buttons.size(); i += BUTTONS_PER_ROW) {
            rows.add(new InlineKeyboardRow(buttons.subList(i, Math.min(i + BUTTONS_PER_ROW, buttons.size()))));
        }
        return rows;
    }

    private static InlineKeyboardButton button(String text, String data) {
        return InlineKeyboardButton.builder().text(text).callbackData(data).build();
    }

    private static String answer(String value, int position) {
        return CommandBuilder.create().addAnswer(value).at(position).addParam(CommandConstants.FORM_DYNAMIC_PARAM)
            .build();
    }

    private static String open(int position) {
        return CommandBuilder.create().at(position).addParam(CommandConstants.FORM_DYNAMIC_PARAM).build();
    }

    private static String event(String event) {
        return CommandBuilder.create().addParam(CommandConstants.FORM_DYNAMIC_PARAM, event).build();
    }

    /** A starting value as an answer: an enum by its name, anything else by its text, as answers convert back. */
    private static String answerOf(Object value) {
        return value instanceof Enum<?> constant ? constant.name() : value.toString();
    }

    private static String answerAt(ConversationState conversation, int position) {
        var answers = conversation.getCommittedAnswers();
        return position < answers.size() ? answers.get(position) : null;
    }

    /** The values a record gives its members: none when no record covers them, else each component, null ones too. */
    /** The card's text and keyboard as drawn. */
    record Drawing(String text, InlineKeyboardMarkup keyboard) {
    }

    private record Source(Object record, boolean covers) {

        static final Source NONE = new Source(null, false);

        static Source covering(Object record) {
            return new Source(record, true);
        }

        /** The value of the member at {@code path}: its component of this record, {@code null} in a null record. */
        Source of(String path) {
            if (!covers || record == null) {
                return this;
            }
            var name = path.substring(path.lastIndexOf('.') + 1);
            var component = Arrays.stream(record.getClass().getRecordComponents())
                .filter(candidate -> candidate.getName().equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                    record.getClass().getName() + " has no component " + name));
            try {
                var accessor = component.getAccessor();
                accessor.setAccessible(true);
                return covering(accessor.invoke(record));
            } catch (InvocationTargetException ex) {
                throw new IllegalStateException("The accessor of " + name + " failed", ex.getCause());
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException("Cannot read " + name + " of " + record.getClass().getName(), ex);
            }
        }
    }

    private record ShownField(ParameterDescriptor parameter, int position, String answer, String display,
                              List<ParameterOption> options) {
    }

    private record DrawnField(String line, List<InlineKeyboardRow> rows, Optional<AskedParameter> textField) {
    }
}
