package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.CommandContext;
import io.github.baevkir.sessionbot.UpdateWrapper;
import io.github.baevkir.sessionbot.annotation.CallbackAction;
import io.github.baevkir.sessionbot.annotation.Default;
import io.github.baevkir.sessionbot.annotation.Form;
import io.github.baevkir.sessionbot.annotation.Group;
import io.github.baevkir.sessionbot.annotation.OnCallback;
import io.github.baevkir.sessionbot.annotation.OnCommand;
import io.github.baevkir.sessionbot.annotation.Parameter;
import io.github.baevkir.sessionbot.annotation.Rendering;
import io.github.baevkir.sessionbot.annotation.RenderingOption;
import io.github.baevkir.sessionbot.annotation.ShowWhen;
import io.github.baevkir.sessionbot.error.BotAuthErrorHandler;
import io.github.baevkir.sessionbot.error.BotCommandErrorHandler;
import io.github.baevkir.sessionbot.error.ErrorHandler;
import io.github.baevkir.sessionbot.error.Refusal;
import io.github.baevkir.sessionbot.fixtures.FixtureCommandConfig;
import io.github.baevkir.sessionbot.fixtures.Fixtures;
import io.github.baevkir.sessionbot.form.FormCondition;
import io.github.baevkir.sessionbot.form.FormContext;
import io.github.baevkir.sessionbot.form.FormSummary;
import io.github.baevkir.sessionbot.form.FormValue;
import io.github.baevkir.sessionbot.form.FormValues;
import io.github.baevkir.sessionbot.handler.TextHandler;
import io.github.baevkir.sessionbot.i18n.BotLabels;
import io.github.baevkir.sessionbot.render.OptionsProvider;
import io.github.baevkir.sessionbot.render.ParameterOption;
import io.github.baevkir.sessionbot.screen.Response;
import io.github.baevkir.sessionbot.screen.Screen;
import io.github.baevkir.sessionbot.text.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.botapimethods.BotApiMethod;
import org.telegram.telegrambots.meta.api.methods.botapimethods.PartialBotApiMethod;
import org.telegram.telegrambots.meta.api.methods.send.SendChatAction;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageReplyMarkup;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboard;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;
import org.telegram.telegrambots.meta.generics.TelegramClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.Serializable;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A {@code @Form(layout = CARD)} record shown as one editable card, end to end through the update handler. */
@ExtendWith(OutputCaptureExtension.class)
class CardFormsTest {

    static final String CARD = "New task / Title: — / Who: Me / Every: — / Due: 25 Dec / Notify: Yes"
        + " | ✏️ Title=#at:0&form, ✓ Me=me#at:1&form, Dad=dad#at:1&form, Other…=#at:1&form,"
        + " ✓ —=#form&skip:2, Daily=1#at:2&form, Weekly=7#at:2&form, Other…=#at:2&form,"
        + " —=#form&skip:3, ✓ 25 Dec=#at:3&form, ✓ Notify=false#at:4&form, 💾 Save=#form:save, ✖ Cancel=#form:cancel";

    private final AtomicInteger nextMessageId = new AtomicInteger(1001);
    private final List<PartialBotApiMethod<?>> calls = Collections.synchronizedList(new ArrayList<>());
    private AnnotationConfigApplicationContext springContext;
    private TelegramClient telegramClient;
    private ErrorHandlerFactory errorHandlerFactory;
    private List<TextHandler> textHandlers = List.of();
    private boolean refuseKeyboards;

    @BeforeEach
    void setUp() throws Exception {
        start(null);
    }

    @AfterEach
    void tearDown() {
        springContext.close();
    }

    @Test
    void aCardShowsEveryFieldWithItsStartingValue() {
        assertThat(run(Fixtures.commandWrapper("/add"))).containsExactly("send: " + CARD);
    }

    @Test
    void anAnswerGivenWithTheCommandStays() {
        assertThat(run(Fixtures.commandWrapper("/add?Milk")).getFirst())
            .startsWith("send: New task / Title: Milk / Who: Me");
    }

    @Test
    void aRecordFromValuesCountsWholeItsNullsToo() {
        assertThat(run(Fixtures.commandWrapper("/edit")).getFirst())
            .startsWith("send: Edit task / Title: Milk / Who: Dad / Every: — / Due: — / Notify: Yes |");
    }

    @Test
    void aRequiredFieldTheRecordLeavesNullStaysUnanswered() {
        assertThat(run(Fixtures.commandWrapper("/blank")).getFirst())
            .startsWith("send: Edit task / Title: — / Who: — / Every: — / Due: — / Notify: Yes |")
            .contains("Me=me#at:1&form, Dad=dad#at:1&form, Other…=#at:1&form");
    }

    @Test
    void emptyValuesLeaveTheDefaults() {
        assertThat(run(Fixtures.commandWrapper("/create")).getFirst())
            .startsWith("send: Edit task / Title: — / Who: Me / Every: — / Due: 25 Dec / Notify: Yes |");
    }

    @Test
    void aGroupsValuesCoverItsFields() {
        assertThat(run(Fixtures.commandWrapper("/grouped")).getFirst())
            .startsWith("send: Grouped / Title: Milk / Date: 31 Dec / At: 08:00 |")
            .contains("✓ 31 Dec=#at:1&form", "✓ 08:00=#at:2&form");
    }

    @Test
    void aStartingValueOutsideTheOptionsShowsOnOther() {
        assertThat(run(Fixtures.commandWrapper("/grandma")).getFirst())
            .contains("Who: Grandma")
            .contains("Me=me#at:1&form, Dad=dad#at:1&form, ✓ Grandma=#at:1&form");
    }

    @Test
    void aDateOutsideThisYearShowsItsYear() {
        assertThat(run(Fixtures.commandWrapper("/nextyear")).getFirst())
            .contains("Due: 3 Jan 2027", "✓ 3 Jan 2027=#at:3&form");
    }

    @Test
    void theTitleAndTheValuesAreEscaped() {
        assertThat(run(Fixtures.commandWrapper("/add?a<b")).getFirst())
            .startsWith("send: New task / Title: a&lt;b / Who: Me");
    }

    @Test
    void aCardInUkrainianReadsItsValuesSo() {
        springContext.close();
        start(Locale.forLanguageTag("uk"));

        assertThat(run(Fixtures.commandWrapper("/uktask")).getFirst())
            .startsWith("send: Нове / Хто: Я / Коли: 25.12 |")
            .contains("✓ Я=me#at:0&form", "Інше…=#at:0&form", "✓ 25.12=#at:1&form", "💾 Зберегти=#form:save",
                "✖ Скасувати=#form:cancel");
    }

    @Test
    void aParameterOutsideTheCardIsAskedFirst() {
        assertThat(run(Fixtures.commandWrapper("/addto"))).containsExactly("send: Please provide the field 'list'.");
    }

    @Test
    void theCardOpensOnceTheOtherParameterIsAnswered() {
        assertThat(run(Fixtures.commandWrapper("/addto"), reply(2, 1001, "home")))
            .containsExactly("send: Please provide the field 'list'.",
                "send: " + CARD.replace("#at:4", "#at:5").replace("#at:3", "#at:4").replace("#at:2", "#at:3")
                    .replace("#at:1", "#at:2").replace("#at:0", "#at:1").replace("skip:3", "skip:4")
                    .replace("skip:2", "skip:3"));
    }

    @Test
    void aFailingValuesProviderIsTheCommandsError() {
        assertThat(run(Fixtures.commandWrapper("/broken")))
            .containsExactly("send: Something went wrong. Please try again later.");
    }

    @Test
    void aQuestionsFormIsUnchanged() {
        var described = run(Fixtures.commandWrapper("/ask"));

        assertThat(described).hasSize(2);
        assertThat(described.getFirst()).isEqualTo("send: Please provide the field 'Title'.");
        assertThat(described.getLast()).startsWith("send: Please provide the field 'Due'. (Format: DATE)");
    }

    @Test
    void aTapMovesTheTick() {
        assertThat(run(Fixtures.commandWrapper("/add"), tap(2, 1001, "dad#at:1&form")))
            .containsExactly("send: " + CARD, "edit 1001: " + CARD.replace("Who: Me", "Who: Dad")
                .replace("✓ Me=me#at:1&form, Dad=dad#at:1&form", "Me=me#at:1&form, ✓ Dad=dad#at:1&form"));
    }

    @Test
    void noneClearsAnOptionalField() {
        var weekly = CARD.replace("Every: —", "Every: Weekly")
            .replace("✓ —=#form&skip:2, Daily=1#at:2&form, Weekly=7#at:2&form",
                "—=#form&skip:2, Daily=1#at:2&form, ✓ Weekly=7#at:2&form");

        assertThat(run(Fixtures.commandWrapper("/add"), tap(2, 1001, "7#at:2&form"), tap(3, 1001, "#form&skip:2")))
            .containsExactly("send: " + CARD, "edit 1001: " + weekly, "edit 1001: " + CARD);
    }

    @Test
    void aBooleanButtonFlipsIt() {
        assertThat(run(Fixtures.commandWrapper("/add"), tap(2, 1001, "false#at:4&form")))
            .containsExactly("send: " + CARD, "edit 1001: " + CARD.replace("Notify: Yes", "Notify: No")
                .replace("✓ Notify=false#at:4&form", "Notify=true#at:4&form"));
    }

    @Test
    void aTapDoesNotRunTheMethod() {
        assertThat(run(Fixtures.commandWrapper("/add?Milk"), tap(2, 1001, "dad#at:1&form")))
            .hasSize(2)
            .noneMatch(call -> call.contains("saved"));
    }

    @Test
    void anOptionOutsideAnOnlyOptionsFieldKeepsTheValue() {
        assertThat(run(Fixtures.commandWrapper("/size"), tap(2, 1001, "xl#at:0&form"), tap(3, 1001, "#form:save")))
            .containsExactly(
                "send: Size / Size: Small | ✓ Small=s#at:0&form, Medium=m#at:0&form, 💾 Save=#form:save,"
                    + " ✖ Cancel=#form:cancel",
                "send: saved Sized[size=s]", "delete 1001");
    }

    @Test
    void aRejectedTypedValueKeepsTheValue() {
        assertThat(run(Fixtures.commandWrapper("/add?Milk"), tap(2, 1001, "7#at:2&form"), tap(3, 1001, "#at:2&form"),
            typed(4, "abc"), tap(5, 1001, "#form:save")))
            .contains("send: saved NewTask[title=Milk, assignee=me, days=7, due=2026-12-25, remind=true]");
    }

    @Test
    void otherOpensTheRenderersKeyboardOnTheCard() {
        var described = run(Fixtures.commandWrapper("/add"), tap(2, 1001, "#at:3&form"));

        assertThat(described).hasSize(2);
        assertThat(described.get(1))
            .startsWith("edit 1001: Please provide the field 'Due'. (Format: DATE) |")
            .endsWith("← Back=#form:back")
            .doesNotContain("Skip");
    }

    @Test
    void aCalendarPageTurnKeepsBack() {
        var described = run(Fixtures.commandWrapper("/add"), tap(2, 1001, "#at:3&form"),
            tap(3, 1001, "#date-renderer-date:2027-01-01&date-renderer-continue"));

        assertThat(described).hasSize(3);
        assertThat(described.get(2)).startsWith("keyboard 1001 |").endsWith("← Back=#form:back");
    }

    @Test
    void aPickedDateBringsTheCardBack() {
        var due = CARD.replace("Due: 25 Dec", "Due: 31 Dec").replace("✓ 25 Dec=#at:3&form", "✓ 31 Dec=#at:3&form");

        var described = run(Fixtures.commandWrapper("/add"), tap(2, 1001, "#at:3&form"), tap(3, 1001, "2026-12-31"));

        assertThat(described).hasSize(3);
        assertThat(described.get(2)).isEqualTo("edit 1001: " + due);
    }

    @Test
    void backBringsTheCardBackUnchanged() {
        var described = run(Fixtures.commandWrapper("/add"), tap(2, 1001, "#at:3&form"), tap(3, 1001, "#form:back"));

        assertThat(described).hasSize(3);
        assertThat(described.get(2)).isEqualTo("edit 1001: " + CARD);
    }

    @Test
    void editAsksForTextUnderTheCard() {
        assertThat(run(Fixtures.commandWrapper("/add"), tap(2, 1001, "#at:0&form"), typed(3, "Milk")))
            .containsExactly("send: " + CARD, "send: Please provide the field 'Title'.",
                "edit 1001: " + CARD.replace("Title: —", "Title: Milk"), "delete 1002");
    }

    @Test
    void aReplyToTheCardAnswersTheOpenField() {
        assertThat(run(Fixtures.commandWrapper("/add"), tap(2, 1001, "#at:0&form"), reply(3, 1001, "Milk")))
            .containsExactly("send: " + CARD, "send: Please provide the field 'Title'.",
                "edit 1001: " + CARD.replace("Title: —", "Title: Milk"), "delete 1002");
    }

    @Test
    void otherOnAnOptionFieldAsksForText() {
        assertThat(run(Fixtures.commandWrapper("/add"), tap(2, 1001, "#at:1&form"), typed(3, "Grandma")))
            .containsExactly("send: " + CARD, "send: Please provide the field 'Who'.",
                "edit 1001: " + CARD.replace("Who: Me", "Who: Grandma")
                    .replace("✓ Me=me#at:1&form, Dad=dad#at:1&form, Other…=#at:1&form",
                        "Me=me#at:1&form, Dad=dad#at:1&form, ✓ Grandma=#at:1&form"),
                "delete 1002");
    }

    @Test
    void aTapOnTheCardWhileATextFieldIsOpenDeletesItsPrompt() {
        assertThat(run(Fixtures.commandWrapper("/add"), tap(2, 1001, "#at:0&form"), tap(3, 1001, "dad#at:1&form")))
            .containsExactly("send: " + CARD, "send: Please provide the field 'Title'.",
                "edit 1001: " + CARD.replace("Who: Me", "Who: Dad")
                    .replace("✓ Me=me#at:1&form, Dad=dad#at:1&form", "Me=me#at:1&form, ✓ Dad=dad#at:1&form"),
                "delete 1002");
    }

    @Test
    void aTypedMessageFillsTheFirstEmptyRequiredTextField() {
        assertThat(run(Fixtures.commandWrapper("/add"), typed(2, "Milk")))
            .containsExactly("send: " + CARD, "edit 1001: " + CARD.replace("Title: —", "Title: Milk"));
    }

    @Test
    void aTypedMessageTheCardDoesNotTakeGoesToTheHandlers() {
        textHandlers = List.of((context, text) -> Mono.just(sent(context.getChatId(), "echo " + text)));
        var card = CARD.replace("Title: —", "Title: Milk");

        assertThat(run(Fixtures.commandWrapper("/add?Milk"), typed(2, "hello"), tap(3, 1001, "dad#at:1&form")))
            .containsExactly("send: " + card, "send: echo hello", "edit 1001: " + card.replace("Who: Me", "Who: Dad")
                .replace("✓ Me=me#at:1&form, Dad=dad#at:1&form", "Me=me#at:1&form, ✓ Dad=dad#at:1&form"));
    }

    @Test
    void aRejectedTypedValueIsAskedAgain() {
        assertThat(run(Fixtures.commandWrapper("/add"), tap(2, 1001, "#at:2&form"), typed(3, "abc")))
            .containsExactly("send: " + CARD, "send: Please provide the field 'Every'.",
                "send: Please enter a valid value for the field 'Every'.", "delete 1002");
    }

    @Test
    void saveRunsTheMethodWithTheRecordThenDeletesTheCard() {
        assertThat(run(Fixtures.commandWrapper("/add?Milk"), tap(2, 1001, "#form:save"))).containsExactly(
            "send: " + CARD.replace("Title: —", "Title: Milk"),
            "send: saved NewTask[title=Milk, assignee=me, days=null, due=2026-12-25, remind=true]",
            "delete 1001");
    }

    @Test
    void saveWithAnEmptyRequiredFieldIsAToast() {
        assertThat(run(Fixtures.commandWrapper("/add"), tap(2, 1001, "#form:save"))).containsExactly("send: " + CARD);
        assertThat(tapAnswers()).containsExactly("Fill in: Title");
    }

    @Test
    void aRefusalFromTheConstructorIsALineOnTheCard() {
        var described = run(Fixtures.commandWrapper("/repeat"), tap(2, 1001, "7#at:0&form"),
            tap(3, 1001, "#form&skip:1"), tap(4, 1001, "#form:save"), tap(5, 1001, "1#at:0&form"));

        assertThat(described).hasSize(5);
        assertThat(described.get(3))
            .startsWith("edit 1001: Repeat / Every: Weekly / Due: — / A repeating task needs a due date |");
        assertThat(described.get(4)).startsWith("edit 1001: Repeat / Every: Daily / Due: — |");
        assertThat(tapAnswers()).hasSize(4).containsOnlyNulls();
    }

    @Test
    void aRefusalFromTheMethodIsALineOnTheCard() {
        var card = CARD.replace("Title: —", "Title: Taken");

        assertThat(run(Fixtures.commandWrapper("/add?Taken"), tap(2, 1001, "#form:save"))).containsExactly(
            "send: " + card, "edit 1001: " + card.replace("Notify: Yes |", "Notify: Yes / The title is taken |"));
        assertThat(tapAnswers()).containsOnlyNulls();
    }

    @Test
    void anyOtherFailureIsTheCommandsError() {
        var card = CARD.replace("Title: —", "Title: Boom");

        assertThat(run(Fixtures.commandWrapper("/add?Boom"), tap(2, 1001, "#form:save"), tap(3, 1001, "dad#at:1&form")))
            .containsExactly("send: " + card, "send: Something went wrong. Please try again later.");
    }

    @Test
    void cancelDeletesTheCardWithoutRunningTheMethod() {
        assertThat(run(Fixtures.commandWrapper("/add"), tap(2, 1001, "#form:cancel")))
            .containsExactly("send: " + CARD, "delete 1001");
    }

    @Test
    void aTapKeepsTheOtherStartingValues() {
        var described = run(Fixtures.commandWrapper("/add?Milk"), tap(2, 1001, "dad#at:1&form"),
            tap(3, 1001, "#form:save"));

        assertThat(described).hasSize(4);
        assertThat(described.subList(2, 4)).containsExactly(
            "send: saved NewTask[title=Milk, assignee=dad, days=null, due=2026-12-25, remind=true]", "delete 1001");
    }

    @Test
    void anActionsFormReadsItsValuesAndSaveEditsTheOpeningCard() {
        var described = run(tap(1, 500, "/task?42"), tap(2, 1001, "#form:save"));

        assertThat(described).hasSize(3);
        assertThat(described.getFirst()).startsWith("send: Task / Title: Task 42 |");
        assertThat(described.get(1)).startsWith("edit 500: Saved Task 42");
        assertThat(described.get(2)).isEqualTo("delete 1001");
    }

    @Test
    void aHiddenFieldIsNotOnTheCard() {
        var described = run(Fixtures.commandWrapper("/plan?Milk"));

        assertThat(described).hasSize(1);
        assertThat(described.getFirst()).startsWith("send: Plan / Title: Milk / Who: Me / Every: Once |")
            .doesNotContain("Anchor").doesNotContain("Amount");
    }

    @Test
    void aTapThatMeetsAConditionShowsTheField() {
        var described = run(Fixtures.commandWrapper("/plan?Milk"), tap(2, 1001, "7#at:2&form"));

        assertThat(described).hasSize(2);
        assertThat(described.get(1))
            .startsWith("edit 1001: Plan / Title: Milk / Who: Me / Every: Weekly / Anchor: completion |")
            .contains("Anchor=#at:3&form");
    }

    @Test
    void aHiddenFieldIsNullAndKeepsItsAnswer() {
        var described = run(Fixtures.commandWrapper("/plan?Milk"), tap(2, 1001, "7#at:2&form"),
            tap(3, 1001, "0#at:2&form"), tap(4, 1001, "7#at:2&form"), tap(5, 1001, "0#at:2&form"),
            tap(6, 1001, "#form:save"));

        assertThat(described).hasSize(7);
        assertThat(described.get(2)).doesNotContain("Anchor");
        assertThat(described.get(3)).contains("Anchor: completion");
        assertThat(described.subList(5, 7)).containsExactly(
            "send: saved Planned[title=Milk, assignee=me, days=0, anchor=null, reward=null]", "delete 1001");
    }

    @Test
    void aHiddenRequiredFieldDoesNotBlockSave() {
        assertThat(run(Fixtures.commandWrapper("/plan?Milk"), tap(2, 1001, "#form:save")).subList(1, 3))
            .containsExactly("send: saved Planned[title=Milk, assignee=me, days=0, anchor=null, reward=null]",
                "delete 1001");
    }

    @Test
    void aGroupIsASectionOfTheCard() {
        var described = run(Fixtures.commandWrapper("/plan?Milk"), tap(2, 1001, "dad#at:1&form"));

        assertThat(described).hasSize(2);
        var card = described.get(1);
        assertThat(card).startsWith("edit 1001: Plan / Title: Milk / Who: Dad / Every: Once / Amount: — |");
        assertThat(card.indexOf("Weekly=7#at:2&form")).isLessThan(card.indexOf("Amount=#at:4&form"));
        assertThat(card.indexOf("Amount=#at:4&form")).isLessThan(card.indexOf("💾 Save"));
    }

    @Test
    void aHiddenGroupIsNull() {
        assertThat(run(Fixtures.commandWrapper("/plan?Milk&me&0&completion&5"), tap(2, 1001, "#form:save")))
            .contains("send: saved Planned[title=Milk, assignee=me, days=0, anchor=null, reward=null]");
    }

    @Test
    void aShownGroupIsBuilt() {
        assertThat(run(Fixtures.commandWrapper("/plan?Milk&dad&7&completion&5"), tap(2, 1001, "#form:save"))).contains(
            "send: saved Planned[title=Milk, assignee=dad, days=7, anchor=completion, reward=Reward[amount=5]]");
    }

    @Test
    void optionsMayDependOnAnotherField() {
        var described = run(Fixtures.commandWrapper("/dated"), tap(2, 1001, "7#at:0&form"));

        assertThat(described).hasSize(2);
        assertThat(described.getFirst()).contains("Today=today#at:1&form, No date=none#at:1&form");
        assertThat(described.get(1)).contains("Today=today#at:1&form").doesNotContain("No date");
    }

    @Test
    void aConditionsErrorIsTheCommandsError() {
        assertThat(run(Fixtures.commandWrapper("/faulty?Milk")))
            .containsExactly("send: Something went wrong. Please try again later.");
    }

    @Test
    void aSummaryReplacesTheLines() {
        var described = run(Fixtures.commandWrapper("/summed?Milk"));

        assertThat(described).hasSize(1);
        assertThat(described.getFirst()).startsWith("send: Sum / Milk for me |").doesNotContain("Title:");
    }

    @Test
    void aRenamedFieldTakesItsStartingValue() {
        var described = run(Fixtures.commandWrapper("/renamed"), tap(2, 1001, "#form:save"));

        assertThat(described.getFirst()).contains("Title: Milk");
        assertThat(described).contains("send: saved Renamed[title=Milk]");
    }

    @Test
    void aTapOnTheTickedOptionEditsNothing() {
        assertThat(run(Fixtures.commandWrapper("/add"), tap(2, 1001, "me#at:1&form"))).containsExactly("send: " + CARD);
    }

    @Test
    void aKeyboardDropTelegramRefusesIsQuiet(CapturedOutput output) {
        refuseKeyboards = true;

        assertThat(run(tap(1, 1001, "dad#at:1&form"))).containsExactly("keyboard 1001");
        assertThat(tapAnswers()).containsExactly("This form has expired, start again");
        assertThat(output).doesNotContain("Cannot execute");
    }

    @Test
    void aReplyToAnotherMessageIsNotTheCards() {
        textHandlers = List.of((context, text) -> Mono.just(sent(context.getChatId(), "echo " + text)));

        assertThat(run(Fixtures.commandWrapper("/add"), reply(2, 999, "Milk")))
            .containsExactly("send: " + CARD, "send: echo Milk");
    }

    @Test
    void aStartingValueOutsideTheOptionsIsSaved() {
        assertThat(run(Fixtures.commandWrapper("/grandma"), tap(2, 1001, "#form:save")))
            .contains("send: saved EditTask[title=Milk, assignee=Grandma, days=null, due=null, remind=true]");
    }

    @Test
    void aCardsTapAfterARestartIsExpired() {
        run(Fixtures.commandWrapper("/add"));
        calls.clear();

        assertThat(run(tap(2, 1001, "dad#at:1&form"))).containsExactly("keyboard 1001");
        assertThat(tapAnswers()).containsExactly("This form has expired, start again");
    }

    @Test
    void aRenderersTapOnAnExpiredCardIsExpired() {
        assertThat(run(tapOn(2, 1001, "2026-12-31", "2026-12-31", "#form:back"))).containsExactly("keyboard 1001");
        assertThat(tapAnswers()).containsExactly("This form has expired, start again");
    }

    @Test
    void aTapOnACardAnotherCommandReplacedIsExpired() {
        var described = run(Fixtures.commandWrapper("/add"), Fixtures.commandWrapper("/addto"),
            tap(3, 1001, "dad#at:1&form"));

        assertThat(described).hasSize(3);
        assertThat(described.get(1)).startsWith("send: Please provide the field 'list'.");
        assertThat(described.get(2)).isEqualTo("keyboard 1001");
        assertThat(tapAnswers()).containsExactly("This form has expired, start again");
    }

    @Test
    void aSecondSaveIsExpired() {
        assertThat(run(Fixtures.commandWrapper("/add?Milk"), tap(2, 1001, "#form:save")))
            .filteredOn(call -> call.startsWith("send: saved")).hasSize(1);
        calls.clear();

        // the first Save ended the chat's stream, so the next tap comes to a new one
        assertThat(run(tap(3, 1001, "#form:save"))).containsExactly("keyboard 1001");
        assertThat(tapAnswers()).containsExactly("This form has expired, start again");
    }

    @Test
    void aPlainStaleTapIsUnchanged() {
        assertThat(run(tap(2, 1001, "#at:1"))).doesNotContain("keyboard 1001");
        assertThat(tapAnswers()).doesNotContain("This form has expired, start again");
    }

    private void start(Locale locale) {
        springContext = new AnnotationConfigApplicationContext();
        if (locale != null) {
            springContext.registerBean("botLabels", BotLabels.class, () -> Fixtures.labels(locale));
        }
        springContext.register(FixtureCommandConfig.class);
        springContext.registerBean(Clock.class,
            () -> Clock.fixed(Instant.parse("2026-12-25T10:00:00Z"), ZoneOffset.UTC));
        springContext.registerBean(Today.class, Today::new);
        springContext.registerBean(Stored.class, Stored::new);
        springContext.registerBean(GroupedStored.class, GroupedStored::new);
        springContext.registerBean(WhenValues.class, WhenValues::new);
        springContext.registerBean(Broken.class, Broken::new);
        springContext.registerBean(FromAction.class, FromAction::new);
        springContext.registerBean(Recurring.class, Recurring::new);
        springContext.registerBean(ForDad.class, ForDad::new);
        springContext.registerBean(Failing.class, Failing::new);
        springContext.registerBean(StartOptions.class, StartOptions::new);
        springContext.registerBean(Line.class, Line::new);
        springContext.registerBean(RenamedValues.class, RenamedValues::new);
        telegramClient = mock(TelegramClient.class);
        try {
            when(telegramClient.execute(any(BotApiMethod.class)))
                .thenAnswer(invocation -> answer(invocation.getArgument(0)));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
        springContext.registerBean(ResponseExecutor.class, () -> {
            var labels = springContext.getBean(BotLabels.class);
            var renderer = new ScreenRenderer(labels, type -> true);
            var sender = new ExecutorMessageSender(new TelegramClientMessageExecutor(telegramClient, errorHandlers()));
            return new ResponseExecutor(renderer, new MessageScreenSender(sender, renderer), sender, labels);
        });
        springContext.refresh();
    }

    /** The texts the taps were answered with, {@code null} for an answer without one. */
    private List<String> tapAnswers() {
        synchronized (calls) {
            return calls.stream()
                .filter(AnswerCallbackQuery.class::isInstance)
                .map(call -> ((AnswerCallbackQuery) call).getText())
                .toList();
        }
    }

    /**
     * Runs the updates as one chat's stream, a failure answered as the bot answers it, and describes the calls Telegram
     * got, but tap answers and typing.
     */
    private List<String> run(UpdateWrapper... updates) {
        var handler = handler();
        handler.handleUpdates(Flux.just(updates), errorHandlerFactory::handle)
            .collectList()
            .block(Duration.ofSeconds(5));
        synchronized (calls) {
            return calls.stream()
                .filter(call -> !(call instanceof AnswerCallbackQuery) && !(call instanceof SendChatAction))
                .map(CardFormsTest::describe)
                .toList();
        }
    }

    private TelegramUpdateHandler handler() {
        var labels = springContext.getBean(BotLabels.class);
        List<RegisteredCommand> commands = new ArrayList<>(List.of(
            command(new TaskCommands(), "add"), command(new TaskCommands(), "addto"),
            command(new EditCommands(), "edit"), command(new EditCommands(), "blank"),
            command(new EditCommands(), "create"), command(new EditCommands(), "grandma"),
            command(new EditCommands(), "nextyear"), command(new OtherCommands(), "grouped"),
            command(new OtherCommands(), "uktask"), command(new OtherCommands(), "broken"),
            command(new OtherCommands(), "ask"), command(new OtherCommands(), "size"),
            command(new OtherCommands(), "repeat"), command(new PlanCommands(), "plan"),
            command(new PlanCommands(), "dated"), command(new PlanCommands(), "faulty"),
            command(new PlanCommands(), "summed"), command(new OtherCommands(), "renamed")));
        var commandsFactory = new CommandsFactory(new HelpCommand(commands, labels), commands);
        commandsFactory.start();
        try {
            var edit = TaskActions.class.getMethod("edit", TaskAction.class, ActionTask.class);
            commandsFactory.registerActions(List.of(
                new ActionCommand(new TaskActions(), edit, ActionType.of(TaskAction.class), springContext)));
        } catch (NoSuchMethodException ex) {
            throw new IllegalStateException(ex);
        }
        errorHandlerFactory = errorHandlers();
        var executor = new TelegramClientMessageExecutor(telegramClient, errorHandlerFactory);
        return new TelegramUpdateHandler(commandsFactory, context -> Mono.just(true), executor,
            List.of(), List.of(), textHandlers, List.of(), List.of(),
            new HelpGuardDeniedHandler(commandsFactory.getHelpCommand()), null, List.of(), List.of(),
            new DeletionTimers(new ExecutorMessageSender(executor), Schedulers.parallel()),
            new CallbackAnswers(executor, Duration.ofSeconds(30), Schedulers.parallel()));
    }

    private static ErrorHandlerFactory errorHandlers() {
        var factory = new ErrorHandlerFactory(List.<ErrorHandler<?>>of(
            new BotCommandErrorHandler(Fixtures.labels(Locale.ENGLISH)),
            new BotAuthErrorHandler(Fixtures.labels(Locale.ENGLISH))));
        factory.init();
        return factory;
    }

    /** The {@code @OnCommand} methods of {@code bean} named {@code name}, as one command. */
    private MethodCommand command(Object bean, String name) {
        var methods = Arrays.stream(bean.getClass().getMethods())
            .filter(method -> method.isAnnotationPresent(OnCommand.class)
                && method.getAnnotation(OnCommand.class).value().equals(name))
            .toList();
        return new MethodCommand(bean, name, methods, springContext, true);
    }

    /** Telegram's answer: a sent or edited message carrying its inline keyboard, {@code true} for anything else. */
    private Serializable answer(BotApiMethod<?> method) throws TelegramApiException {
        calls.add(method);
        if (refuseKeyboards && method instanceof EditMessageReplyMarkup) {
            throw new TelegramApiRequestException("Bad Request: message to edit not found");
        }
        if (method instanceof SendMessage send) {
            var message = Fixtures.message(Fixtures.CHAT_ID, nextMessageId.getAndIncrement(), send.getText());
            if (send.getReplyMarkup() instanceof InlineKeyboardMarkup keyboard) {
                message.setReplyMarkup(keyboard);
            }
            return message;
        }
        if (method instanceof EditMessageText edit) {
            var message = Fixtures.message(Fixtures.CHAT_ID, edit.getMessageId(), edit.getText());
            message.setReplyMarkup(edit.getReplyMarkup());
            return message;
        }
        if (method instanceof EditMessageReplyMarkup edit) {
            var message = Fixtures.message(Fixtures.CHAT_ID, edit.getMessageId(), "picking");
            message.setReplyMarkup(edit.getReplyMarkup());
            return message;
        }
        return Boolean.TRUE;
    }

    static String describe(PartialBotApiMethod<?> call) {
        return switch (call) {
            case SendMessage send -> "send: " + lines(send.getText()) + buttons(send.getReplyMarkup());
            case EditMessageText edit -> "edit " + edit.getMessageId() + ": " + lines(edit.getText())
                + buttons(edit.getReplyMarkup());
            case EditMessageReplyMarkup edit -> "keyboard " + edit.getMessageId() + buttons(edit.getReplyMarkup());
            case DeleteMessage delete -> "delete " + delete.getMessageId();
            default -> call.getClass().getSimpleName();
        };
    }

    private static String lines(String text) {
        return text.replaceAll("Format: \\d{4}-\\d{2}-\\d{2}", "Format: DATE").replace("\n", " / ");
    }

    private static String buttons(ReplyKeyboard markup) {
        if (!(markup instanceof InlineKeyboardMarkup keyboard)) {
            return "";
        }
        return " | " + keyboard.getKeyboard().stream()
            .flatMap(List::stream)
            .map(button -> button.getText() + "=" + button.getCallbackData())
            .collect(Collectors.joining(", "));
    }

    static UpdateWrapper tap(int updateId, int messageId, String data) {
        return Fixtures.answerWrapper(updateId, messageId, data);
    }

    /** A tap on message {@code messageId}, whose keyboard holds a button carrying each of {@code buttons}. */
    static UpdateWrapper tapOn(int updateId, int messageId, String data, String... buttons) {
        var update = Fixtures.callbackUpdate(updateId, Fixtures.CHAT_ID, messageId, data);
        var rows = Arrays.stream(buttons)
            .map(button -> InlineKeyboardButton.builder().text(button).callbackData(button).build())
            .map(InlineKeyboardRow::new)
            .toList();
        ((Message) update.getCallbackQuery().getMessage())
            .setReplyMarkup(InlineKeyboardMarkup.builder().keyboard(rows).build());
        return Fixtures.wrap(update);
    }

    static UpdateWrapper reply(int updateId, int repliedToMessageId, String text) {
        return Fixtures.wrap(Fixtures.replyUpdate(updateId, Fixtures.CHAT_ID, 100 + updateId, text, repliedToMessageId));
    }

    static UpdateWrapper typed(int updateId, String text) {
        return Fixtures.wrap(Fixtures.messageUpdate(updateId, Fixtures.CHAT_ID, 100 + updateId, text));
    }

    private static SendMessage sent(String chatId, String text) {
        return SendMessage.builder().chatId(chatId).text(text).build();
    }

    @Form(layout = Form.Layout.CARD, title = "New task")
    public record NewTask(
        @Parameter(displayName = "Title") String title,
        @Parameter(displayName = "Who", rendering = @Rendering(options = {
            @RenderingOption(value = "me", displayValue = "Me"), @RenderingOption(value = "dad", displayValue = "Dad")}))
        @Default("me") String assignee,
        @Parameter(displayName = "Every", required = false, rendering = @Rendering(options = {
            @RenderingOption(value = "1", displayValue = "Daily"), @RenderingOption(value = "7", displayValue = "Weekly")}))
        Integer days,
        @Parameter(displayName = "Due", required = false) @Default(provider = Today.class) LocalDate due,
        @Parameter(displayName = "Notify") @Default("true") Boolean remind) {
    }

    @Form(layout = Form.Layout.CARD, title = "Edit task", values = Stored.class)
    public record EditTask(
        @Parameter(displayName = "Title") String title,
        @Parameter(displayName = "Who", rendering = @Rendering(options = {
            @RenderingOption(value = "me", displayValue = "Me"), @RenderingOption(value = "dad", displayValue = "Dad")}))
        @Default("me") String assignee,
        @Parameter(displayName = "Every", required = false, rendering = @Rendering(options = {
            @RenderingOption(value = "1", displayValue = "Daily"), @RenderingOption(value = "7", displayValue = "Weekly")}))
        Integer days,
        @Parameter(displayName = "Due", required = false) @Default(provider = Today.class) LocalDate due,
        @Parameter(displayName = "Notify") @Default("true") Boolean remind) {
    }

    @Form(layout = Form.Layout.CARD, title = "Grouped", values = GroupedStored.class)
    public record GroupedTask(@Parameter(displayName = "Title") String title,
                              @Group(values = WhenValues.class) When when) {
    }

    public record When(@Parameter(displayName = "Date") @Default(provider = Today.class) LocalDate date,
                       @Parameter(displayName = "At", required = false) LocalTime time) {
    }

    @Form(layout = Form.Layout.CARD, title = "Нове")
    public record UkTask(
        @Parameter(displayName = "Хто", rendering = @Rendering(options = {
            @RenderingOption(value = "me", displayValue = "Я"), @RenderingOption(value = "dad", displayValue = "Тато")}))
        @Default("me") String who,
        @Parameter(displayName = "Коли", required = false) @Default(provider = Today.class) LocalDate due) {
    }

    @Form(layout = Form.Layout.CARD, values = Broken.class)
    public record BrokenTask(@Parameter(displayName = "Title") String title) {
    }

    @Form(layout = Form.Layout.CARD, title = "Size")
    public record Sized(@Parameter(displayName = "Size", rendering = @Rendering(onlyOptions = true, options = {
        @RenderingOption(value = "s", displayValue = "Small"), @RenderingOption(value = "m", displayValue = "Medium")}))
                        @Default("s") String size) {
    }

    @Form(layout = Form.Layout.CARD, title = "Renamed", values = RenamedValues.class)
    public record Renamed(@Parameter(value = "name", displayName = "Title") String title) {
    }

    public static class RenamedValues implements FormValues<Renamed> {

        @Override
        public Mono<Renamed> values(FormContext form) {
            return Mono.just(new Renamed("Milk"));
        }
    }

    @Form(layout = Form.Layout.CARD, title = "Repeat")
    public record Repeat(
        @Parameter(displayName = "Every", required = false, rendering = @Rendering(options = {
            @RenderingOption(value = "1", displayValue = "Daily"), @RenderingOption(value = "7", displayValue = "Weekly")}))
        Integer days,
        @Parameter(displayName = "Due", required = false) @Default(provider = Today.class) LocalDate due) {

        public Repeat {
            if (days != null && days > 0 && due == null) {
                throw new Refusal("A repeating task needs a due date");
            }
        }
    }

    @CallbackAction("task")
    public record TaskAction(int id) {
    }

    @Form(layout = Form.Layout.CARD, title = "Plan")
    public record Planned(
        @Parameter(displayName = "Title") String title,
        @Parameter(displayName = "Who", rendering = @Rendering(options = {
            @RenderingOption(value = "me", displayValue = "Me"), @RenderingOption(value = "dad", displayValue = "Dad")}))
        @Default("me") String assignee,
        @Parameter(displayName = "Every", rendering = @Rendering(options = {
            @RenderingOption(value = "0", displayValue = "Once"), @RenderingOption(value = "7", displayValue = "Weekly")}))
        @Default("0") Integer days,
        @Parameter(displayName = "Anchor") @Default("completion") @ShowWhen(Recurring.class) String anchor,
        @ShowWhen(ForDad.class) Reward reward) {
    }

    public record Reward(@Parameter(displayName = "Amount") Integer amount) {
    }

    @Form(layout = Form.Layout.CARD, title = "Start")
    public record Dated(
        @Parameter(displayName = "Every", rendering = @Rendering(options = {
            @RenderingOption(value = "0", displayValue = "Once"), @RenderingOption(value = "7", displayValue = "Weekly")}))
        @Default("0") Integer days,
        @Parameter(displayName = "Start", required = false,
            rendering = @Rendering(optionsProvider = StartOptions.class)) String start) {
    }

    @Form(layout = Form.Layout.CARD, title = "Faulty")
    public record Faulty(@Parameter(displayName = "Title") String title,
                         @Parameter(displayName = "Note", required = false) @ShowWhen(Failing.class) String note) {
    }

    @Form(layout = Form.Layout.CARD, title = "Sum", summary = Line.class)
    public record Summed(
        @Parameter(displayName = "Title") String title,
        @Parameter(displayName = "Who", rendering = @Rendering(options = {
            @RenderingOption(value = "me", displayValue = "Me"), @RenderingOption(value = "dad", displayValue = "Dad")}))
        @Default("me") String assignee) {
    }

    @Form(layout = Form.Layout.CARD, title = "Task", values = FromAction.class)
    public record ActionTask(@Parameter(displayName = "Title") String title) {
    }

    @Form
    public record Questions(@Parameter(displayName = "Title") String title,
                            @Parameter(displayName = "Due") LocalDate due) {
    }

    public static class Today implements FormValue {

        @Override
        public Mono<String> value(FormContext form) {
            return Mono.just("2026-12-25");
        }
    }

    /** The stored task each editing command reads: by the command's name, none for {@code create}. */
    public static class Stored implements FormValues<EditTask> {

        @Override
        public Mono<EditTask> values(FormContext form) {
            return switch (form.context().getCommand()) {
                case "edit" -> Mono.just(new EditTask("Milk", "dad", null, null, true));
                case "blank" -> Mono.just(new EditTask(null, null, null, null, true));
                case "grandma" -> Mono.just(new EditTask("Milk", "Grandma", null, null, true));
                case "nextyear" -> Mono.just(new EditTask("Milk", "me", null, LocalDate.of(2027, 1, 3), true));
                default -> Mono.empty();
            };
        }
    }

    /** A task that repeats. */
    public static class Recurring implements FormCondition {

        @Override
        public Mono<Boolean> test(FormContext form) {
            return Mono.just(form.value("days", Integer.class).filter(days -> days != 0).isPresent());
        }
    }

    public static class ForDad implements FormCondition {

        @Override
        public Mono<Boolean> test(FormContext form) {
            return Mono.just(form.answer("assignee").filter("dad"::equals).isPresent());
        }
    }

    public static class Failing implements FormCondition {

        @Override
        public Mono<Boolean> test(FormContext form) {
            return Mono.error(new IllegalStateException("The store is down"));
        }
    }

    /** "No date" only for a task done once. */
    public static class StartOptions implements OptionsProvider {

        @Override
        public Flux<ParameterOption> options(CommandContext context) {
            var once = FormContext.of(context).flatMap(form -> form.answer("days")).filter("0"::equals).isPresent();
            var today = new ParameterOption("today", "Today");
            return once ? Flux.just(today, new ParameterOption("none", "No date")) : Flux.just(today);
        }
    }

    public static class Line implements FormSummary {

        @Override
        public Mono<Text> summary(FormContext form) {
            var title = form.answer("title").orElse("—");
            return Mono.just(Text.of(title + " for " + form.answer("assignee").orElse("—")));
        }
    }

    /** The task the tapped action names. */
    public static class FromAction implements FormValues<ActionTask> {

        @Override
        public Mono<ActionTask> values(FormContext form) {
            return Mono.justOrEmpty(form.action(TaskAction.class)).map(action -> new ActionTask("Task " + action.id()));
        }
    }

    public static class GroupedStored implements FormValues<GroupedTask> {

        @Override
        public Mono<GroupedTask> values(FormContext form) {
            return Mono.just(new GroupedTask("Milk", new When(LocalDate.of(2027, 2, 2), LocalTime.of(20, 0))));
        }
    }

    public static class WhenValues implements FormValues<When> {

        @Override
        public Mono<When> values(FormContext form) {
            return Mono.just(new When(LocalDate.of(2026, 12, 31), LocalTime.of(8, 0)));
        }
    }

    public static class Broken implements FormValues<BrokenTask> {

        @Override
        public Mono<BrokenTask> values(FormContext form) {
            return Mono.error(new IllegalStateException("The store is down"));
        }
    }

    public static class TaskCommands {

        @OnCommand(value = "add", description = "Add a task")
        public SendMessage add(NewTask task, String chatId) {
            if ("Taken".equals(task.title())) {
                throw new Refusal("The title is taken");
            }
            if ("Boom".equals(task.title())) {
                throw new IllegalStateException("The store is down");
            }
            return sent(chatId, "saved " + task);
        }

        @OnCommand(value = "addto", description = "Add a task to a list")
        public SendMessage addTo(@Parameter("list") String list, NewTask task, String chatId) {
            return sent(chatId, "saved to " + list + ": " + task);
        }
    }

    public static class EditCommands {

        @OnCommand(value = "edit", description = "Edit a task")
        public SendMessage edit(EditTask task, String chatId) {
            return sent(chatId, "saved " + task);
        }

        @OnCommand(value = "blank", description = "Edit a blank task")
        public SendMessage blank(EditTask task, String chatId) {
            return sent(chatId, "saved " + task);
        }

        @OnCommand(value = "create", description = "Create a task")
        public SendMessage create(EditTask task, String chatId) {
            return sent(chatId, "saved " + task);
        }

        @OnCommand(value = "grandma", description = "Edit Grandma's task")
        public SendMessage grandma(EditTask task, String chatId) {
            return sent(chatId, "saved " + task);
        }

        @OnCommand(value = "nextyear", description = "Edit next year's task")
        public SendMessage nextYear(EditTask task, String chatId) {
            return sent(chatId, "saved " + task);
        }
    }

    public static class OtherCommands {

        @OnCommand(value = "grouped", description = "A grouped task")
        public SendMessage grouped(GroupedTask task, String chatId) {
            return sent(chatId, "saved " + task);
        }

        @OnCommand(value = "uktask", description = "A Ukrainian task")
        public SendMessage ukTask(UkTask task, String chatId) {
            return sent(chatId, "saved " + task);
        }

        @OnCommand(value = "broken", description = "A broken task")
        public SendMessage broken(BrokenTask task, String chatId) {
            return sent(chatId, "saved " + task);
        }

        @OnCommand(value = "size", description = "Pick a size")
        public SendMessage size(Sized sized, String chatId) {
            return sent(chatId, "saved " + sized);
        }

        @OnCommand(value = "renamed", description = "A card with a renamed field")
        public SendMessage renamed(Renamed renamed, String chatId) {
            return sent(chatId, "saved " + renamed);
        }

        @OnCommand(value = "ask", description = "Ask each field")
        public SendMessage ask(Questions questions, String chatId) {
            return sent(chatId, "saved " + questions);
        }

        @OnCommand(value = "repeat", description = "Repeat a task")
        public SendMessage repeat(Repeat repeat, String chatId) {
            return sent(chatId, "saved " + repeat);
        }
    }

    public static class PlanCommands {

        @OnCommand(value = "plan", description = "Plan a task")
        public SendMessage plan(Planned planned, String chatId) {
            return sent(chatId, "saved " + planned);
        }

        @OnCommand(value = "dated", description = "Start a task")
        public SendMessage dated(Dated dated, String chatId) {
            return sent(chatId, "saved " + dated);
        }

        @OnCommand(value = "faulty", description = "A faulty task")
        public SendMessage faulty(Faulty faulty, String chatId) {
            return sent(chatId, "saved " + faulty);
        }

        @OnCommand(value = "summed", description = "A summed-up task")
        public SendMessage summed(Summed summed, String chatId) {
            return sent(chatId, "saved " + summed);
        }
    }

    public static class TaskActions {

        @OnCallback
        public Response edit(TaskAction action, ActionTask task) {
            return Response.onCard(Screen.of(Text.of("Saved " + task.title())));
        }
    }
}
