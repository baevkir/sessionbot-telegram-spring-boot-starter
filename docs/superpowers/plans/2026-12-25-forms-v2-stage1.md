# Forms v2, stage 1: a form as an editable card — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `@Form(layout = CARD)` turns a record a command or action takes into one editable card. Its fields start
with values, a tap moves a tick, and the method runs only on Save. Conditions, groups, a refusal shown on the card,
expiry and `Response.start` complete it (#168, stage 1).

**Architecture:** Built on #142's answers by template position. A card's fields, nested groups flattened depth-first and
named by path, are positions of the method's template. A tap writes an answer there with `#at` and the new `form`
marker. A new internal `CardStep`, beside `FormStep`, opens the card, writing starting values as answers, and draws it
again from the answers after each update. Save, Cancel and Back are `#form:<event>`. A refusal on Save keeps the
conversation open and draws its line on the card.

**Tech Stack:** Java 25, Spring Boot 4.1, Project Reactor, Lombok, telegrambots 10.4.0, JUnit 5, AssertJ, Mockito.

**Spec:** `docs/superpowers/specs/2026-12-17-forms-v2-design.md`, section "Stage 1 in this library". Where it and the
vision above it differ, that section wins.

## Global Constraints

- A public library: opt-in and backward compatible. `@Form` with no attributes is #142's questionnaire, unchanged.
- Callback data is capped at 64 bytes: a tap carries a position and a value only, never a path or a label.
- Telegram never lets a bot edit a message sent with a `ForceReply`.
- The build fails on any compiler warning. Use only telegrambots' current API.
- New labels go in all three bundles, `sessionbot-labels.properties`, `_uk` and `_ru`, with the values given in Task 2.
- Code style:
  - no one-letter identifiers;
  - public members first, private helpers after, nested types last;
  - short javadoc;
  - SLF4J without repeating an exception's message.
- Run tests with `mvn clean test …`: the IDE overwrites `target/classes` with classes compiled without Lombok.
- Every new code file is `git add`ed in its task's commit.

## Review Focus

1. **A card in a group.** Another member's tap gets `conversation.notYours`, a text prompt carries a selective
   `ForceReply`, and only the member's own Save runs the method. Pinned by `aCardInAGroupIsTheMembersOwn` (Task 7).
2. **The edit flow.** An `@OnCallback` opens the form from a card message, and `values` reads the action. After Save,
   `Response.onCard` edits the card it was opened from, not the form. Pinned by
   `anActionsFormReadsItsValuesAndSaveEditsTheOpeningCard` (Task 5).
3. **Two Save taps queued.** The method runs once and the second tap is expired. Pinned by
   `aSecondSaveIsExpired` (Task 7).
4. **A starting value outside the options** (`values` gives "Grandma" for Who). It shows ticked on Other…, and Save
   takes it. Pinned by `aStartingValueOutsideTheOptionsShowsOnOther` (Task 2).
5. **Starting values against `MethodCommand`'s template rule.** A tap after the card opened keeps every other
   starting value, which Save then delivers. Pinned by `aTapKeepsTheOtherStartingValues` (Task 5).

---

## The test harness (used from Task 2 on)

`src/test/java/io/github/baevkir/sessionbot/internal/CardFormsTest.java` is built as `FormsTest` is. It copies
`FormsTest`'s Spring context, mock `TelegramClient`, `answer`, `run`, `handler()`, `tap`, `typed` and `reply`. Its
`describe` differs in one way: a `SendMessage` prints like an `EditMessageText`, with its buttons, and both join their
text's lines with ` / `:

```
send: New task / Title: — / Who: Me | ✏️ Title=#at:0&form, ✓ Me=me#at:1&form, …
edit 1001: New task / … | …
```

Its fixture form, positions 0 to 4, and command:

```java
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
    @Parameter(displayName = "Notify") @Default("true") Boolean notify) {}

@Component
public static class Today implements FormValue {          // a bean in the test context
    public Mono<String> value(FormContext form) { return Mono.just("2026-12-25"); }
}

public static class TaskCommands {                         // a MethodCommand "add", as FormsTest builds "ontask"
    @OnCommand(value = "add", description = "Add a task")
    public SendMessage add(NewTask task, String chatId) {
        return SendMessage.builder().chatId(chatId).text("saved " + task).build();
    }
}
```

`CARD` is the first card the harness shows; Telegram answers it with message 1001:

```java
static final String CARD = "New task / Title: — / Who: Me / Every: — / Due: 25 Dec / Notify: Yes"
    + " | ✏️ Title=#at:0&form, ✓ Me=me#at:1&form, Dad=dad#at:1&form, Other…=#at:1&form,"
    + " ✓ —=#skip:2&form, Daily=1#at:2&form, Weekly=7#at:2&form, Other…=#at:2&form,"
    + " —=#skip:3&form, ✓ 25 Dec=#at:3&form, ✓ Notify=false#at:4&form, 💾 Save=#form:save, ✖ Cancel=#form:cancel";
```

---

### Task 1: Declaring a card, its model and its startup checks

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/annotation/Form.java`
- Create: `src/main/java/io/github/baevkir/sessionbot/annotation/Default.java`, `annotation/ShowWhen.java`,
  `annotation/Group.java`
- Create: `src/main/java/io/github/baevkir/sessionbot/form/FormValue.java`, `form/FormValues.java`,
  `form/FormCondition.java`, `form/FormSummary.java`, `form/FormContext.java`, `form/package-info.java`
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/CardForm.java`
- Modify: `internal/ParameterRecord.java`, `internal/MethodDescriptor.java`, `internal/RecordChecks.java`,
  `internal/RendererChecks.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/CardFormTest.java` (new),
  `internal/RecordChecksTest.java`

**Interfaces:**
- Produces:
  - `@Form`: `Layout layout() default Layout.QUESTIONS`, `String title() default ""`,
    `Class<? extends FormSummary> summary() default FormSummary.class`,
    `Class<? extends FormValues> values() default FormValues.class`, and the nested `enum Layout { QUESTIONS, CARD }`.
    A default of the interface itself means "none".
  - `@Default` (`RECORD_COMPONENT`): `String[] value() default {}`,
    `Class<? extends FormValue> provider() default FormValue.class`.
  - `@ShowWhen` (`RECORD_COMPONENT`): `Class<? extends FormCondition> value()`.
  - `@Group` (`RECORD_COMPONENT`): `Class<? extends FormValues> values() default FormValues.class`.
  - In `io.github.baevkir.sessionbot.form`, each with its spec javadoc line:
    - `FormValue { Publisher<String> value(FormContext form); }`
    - `FormValues<T extends Record> { Publisher<T> values(FormContext form); }`
    - `FormCondition { Publisher<Boolean> test(FormContext form); }`
    - `FormSummary { Publisher<Text> summary(FormContext form); }`
    - `FormContext { CommandContext context(); <A> Optional<A> action(Class<A> type); Optional<String> answer(String path); <T> Optional<T> value(String path, Class<T> type); static Optional<FormContext> of(CommandContext context); }`.
      `of` returns empty until Task 6 implements it.
  - `final class CardForm` (internal):
    - `static CardForm of(Class<?> type)`;
    - `List<ParameterDescriptor> fields()`: depth-first, each named by its path;
    - `List<Member> members()`;
    - `Object construct(List<Object> fieldValues, Set<String> hiddenPaths)`: a hidden member is `null` and a
      hidden group's fields are not read.
    - `sealed interface Member permits Field, Section`, with:
      - `record Field(ParameterDescriptor parameter, String path, Optional<Default> preset, Optional<Class<? extends FormCondition>> showWhen)`;
      - `record Section(String path, Class<?> type, Optional<Class<? extends FormValues>> values, Optional<Class<? extends FormCondition>> showWhen, List<Member> members)`.
  - `ParameterRecord` gains a nullable `CardForm card` component and `Optional<CardForm> card()`. For a `CARD` form,
    `of(type)` takes `card.fields()` as its components, and `construct` is the card's.
  - `MethodDescriptor.getCard(): Optional<ParameterRecord>`: the `CARD` form the method takes.

- [ ] **Step 1: Write the failing tests**

`CardFormTest`:

```java
@Form(layout = Form.Layout.CARD)
record Task(String title, @Group(values = WhenValues.class) When when, @ShowWhen(Always.class) Reward reward) {}
record When(LocalDate date, @Parameter(required = false) LocalTime time) {}
record Reward(Integer amount) {}

@Test void fieldsFlattenDepthFirstNamedByPath() {
    assertThat(CardForm.of(Task.class).fields()).extracting(ParameterDescriptor::getName)
        .containsExactly("title", "when.date", "when.time", "reward.amount");
}
@Test void constructBuildsTheNestedRecords() {
    assertThat(CardForm.of(Task.class).construct(List.of("Milk", LocalDate.of(2026, 12, 25), LocalTime.NOON, 10), Set.of()))
        .isEqualTo(new Task("Milk", new When(LocalDate.of(2026, 12, 25), LocalTime.NOON), new Reward(10)));
}
@Test void aHiddenGroupIsNull() {
    assertThat(((Task) CardForm.of(Task.class).construct(Arrays.asList("Milk", null, null, 10), Set.of("when"))).when())
        .isNull();
}
@Test void membersKeepTheGroupsRules() {
    var section = (CardForm.Section) CardForm.of(Task.class).members().get(1);
    assertThat(section.values()).contains(WhenValues.class);
    assertThat(((CardForm.Section) CardForm.of(Task.class).members().get(2)).showWhen()).contains(Always.class);
}
```

`RecordChecksTest`. Each check fails startup with an `IllegalStateException` whose message names the record and the
member, as the existing checks do:
- `aTitleOnAQuestionsFormFails`, and the same for `summary`, `values`, `@Default`, `@ShowWhen` and `@Group` on a
  `QUESTIONS` form and on a plain parameter record;
- `aRecordComponentOfAQuestionsFormStillFails`;
- `aCardBesideAnotherFormFails`;
- `aDefaultWithAValueAndAProviderFails`;
- `aDefaultWithTwoValuesFails`;
- `aCardFieldWithAScreenRendererFails`;
- `aValidCardPasses`: the `Task` above.

- [ ] **Step 2: Run them to verify they fail**

Run: `mvn clean test -Dtest='CardFormTest,RecordChecksTest'`
Expected: compilation fails (no `CardForm`, `@Default`, `Form.Layout`).

- [ ] **Step 3: Add the annotations and the `form` interfaces with the signatures above**

- [ ] **Step 4: Implement `CardForm` and wire it into `ParameterRecord.of` and `MethodDescriptor.getCard`**

A record-typed component of a `CARD` form, with or without `@Group`, is a `Section`. `RecordChecks.checkRecord`
keeps failing on a record-typed component everywhere else.

- [ ] **Step 5: Add the checks to `RecordChecks` and `RendererChecks`**

`RendererChecks` already fails a `QUESTIONS` form field with a `ScreenParameterRenderer`. It now does the same for a
card's fields.

- [ ] **Step 6: Run the tests to verify they pass, then the whole suite**

Run: `mvn clean test -Dtest='CardFormTest,RecordChecksTest,FormsTest'`, then `mvn clean test`
Expected: PASS; `FormsTest` unchanged.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/annotation src/main/java/io/github/baevkir/sessionbot/form src/main/java/io/github/baevkir/sessionbot/internal src/test/java/io/github/baevkir/sessionbot/internal/CardFormTest.java src/test/java/io/github/baevkir/sessionbot/internal/RecordChecksTest.java
git commit -m "feat: @Form(layout = CARD), @Default, @ShowWhen, @Group and their startup checks (#168)"
```

---

### Task 2: Opening the card with its starting values

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/CardStep.java`
- Modify: `internal/CommandsDispatcher.java`, `internal/DispatcherBotCommand.java`, `internal/ConversationState.java`,
  `internal/CommandConstants.java`, `i18n/BotLabels.java`, the three label bundles
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/CardFormsTest.java` (new, the harness above),
  `i18n/BotLabelsTest.java` if it lists keys

**Interfaces:**
- Consumes: Task 1's `CardForm`, `MethodDescriptor.getCard()`, `@Default`, `@Form.values`, `@Group.values`.
- Produces:
  - `CommandConstants.FORM_DYNAMIC_PARAM = "form"`, plus `FORM_SAVE = "save"`, `FORM_CANCEL = "cancel"` and
    `FORM_BACK = "back"`.
  - `final class CardStep` (internal):
    - `Flux<PartialBotApiMethod<?>> show(ConversationState conversation, MethodDescriptor method, ParameterRecord card)`:
      opens the card on its first call, sends it, and records it with `ConversationState.showsCard`. Later calls edit
      it.
  - `ConversationState`:
    - `Optional<MessageRef> getFormCard()`;
    - `ConversationState showsCard(MessageRef card)`;
    - `boolean cardOpened()`.
    The card is a question message, so the close deletes it.
  - `InvocationResult.askedParameter` may be `null` for a card step. `DispatcherBotCommand.dispatch` calls `asking`
    only when it is set.
  - `BotLabels`:
    - `formSelected(ctx, String value)`;
    - `formOther(ctx)`;
    - `formNone(ctx)`;
    - `formEdit(ctx, String field)`;
    - `formSave(ctx)`;
    - `formCancel(ctx)`;
    - `formMissing(ctx, String fields)`;
    - `formExpired(ctx)`;
    - `formBack(ctx)`;
    - `formDate(ctx)` and `formDateWithYear(ctx)`, which return patterns.

Labels (en / uk / ru):

| key | en | uk | ru |
|---|---|---|---|
| `form.selected` | `✓ {0}` | `✓ {0}` | `✓ {0}` |
| `form.other` | `Other…` | `Інше…` | `Другое…` |
| `form.none` | `—` | `—` | `—` |
| `form.edit` | `✏️ {0}` | `✏️ {0}` | `✏️ {0}` |
| `form.save` | `💾 Save` | `💾 Зберегти` | `💾 Сохранить` |
| `form.cancel` | `✖ Cancel` | `✖ Скасувати` | `✖ Отменить` |
| `form.missing` | `Fill in: {0}` | `Заповни: {0}` | `Заполни: {0}` |
| `form.expired` | `This form has expired, start again` | `Форма застаріла, почни знову` | `Форма устарела, начни заново` |
| `form.back` | `← Back` | `← Назад` | `← Назад` |
| `form.date` | `d MMM` | `dd.MM` | `dd.MM` |
| `form.dateWithYear` | `d MMM yyyy` | `dd.MM.yyyy` | `dd.MM.yyyy` |

- [ ] **Step 1: Write the failing tests in `CardFormsTest`**

```java
@Test void aCardShowsEveryFieldWithItsStartingValue() {
    assertThat(run(Fixtures.commandWrapper("/add"))).containsExactly("send: " + CARD);
}
@Test void anAnswerGivenWithTheCommandStays() {
    assertThat(run(Fixtures.commandWrapper("/add?Milk")).getFirst()).startsWith("send: New task / Title: Milk / Who: Me");
}
@Test void aRecordFromValuesCountsWholeItsNullsToo() {       // EditTask: @Form(values = Stored.class), Stored gives
    assertThat(run(Fixtures.commandWrapper("/edit")).getFirst())   // new EditTask("Milk", "dad", null, null, true)
        .startsWith("send: Edit task / Title: Milk / Who: Dad / Every: — / Due: — / Notify: Yes");
}
@Test void emptyValuesLeaveTheDefaults() {                  // Stored gives Mono.empty() for /create
    assertThat(run(Fixtures.commandWrapper("/create")).getFirst()).contains("Due: 25 Dec");
}
@Test void aGroupsValuesCoverItsFields() { … }              // GroupedTask: @Group(values = WhenValues.class) When when
@Test void aStartingValueOutsideTheOptionsShowsOnOther() {  // Stored gives Who "Grandma"
    assertThat(run(Fixtures.commandWrapper("/edit-grandma")).getFirst())
        .contains("Who: Grandma").contains("Me=me#at:1&form, Dad=dad#at:1&form, ✓ Grandma=#at:1&form");
}
@Test void aDateOutsideThisYearShowsItsYear() { … }         // "Due: 3 Jan 2027"
@Test void aCardInUkrainianReadsItsValuesSo() { … }         // uk locale: "Коли: 25.12", "💾 Зберегти", "Інше…"
@Test void aParameterOutsideTheCardIsAskedFirst() {         // add(@Parameter("list") String list, NewTask task)
    assertThat(run(Fixtures.commandWrapper("/addto"))).containsExactly("send: Please provide the field 'list'.");
}
@Test void aFailingValuesProviderIsTheCommandsError() { … } // the generic error is sent, no card
@Test void aQuestionsFormIsUnchanged() { … }                // FormsTest's NewTask on @Form still asks each field
```

- [ ] **Step 2: Run them to verify they fail**

Run: `mvn clean test -Dtest=CardFormsTest`
Expected: compilation fails (no `CardStep`, no labels) or the assertions fail.

- [ ] **Step 3: Add the labels and `CommandConstants`' `form` constants**

- [ ] **Step 4: Implement `CardStep.show` and route a card method to it from `CommandsDispatcher.invoke`**

- **The flow in `invoke`:**
  - `unanswered` leaves the card's fields out, so the method's other parameters are asked first.
  - Once nothing else is missing, a method with a card returns `cardStep.show(…)` as the invocation argument. Task 5
    adds Save.
- **Opening** writes starting values as committed answers:
  - each `Section`'s and the form's `values`, through the form's or group's record by component;
  - then `@Default`, but only for fields whose `values` gave no record.
- **Drawing:**
  - the text: the title, resolved and HTML-escaped, then `form.value` lines;
  - the rows in member order, as `CARD` above spells them out;
  - option rows through `OptionRows`' layout;
  - every button built with `CommandBuilder`: `addAnswer(value).at(position).addParam("form")`,
    `skipAnswer(position).addParam("form")` for "none", and `addParam("form", "save")`.

- [ ] **Step 5: Run the tests, then the whole suite**

Run: `mvn clean test -Dtest='CardFormsTest,FormsTest,FormsGroupTest'`, then `mvn clean test`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot src/main/resources src/test/java/io/github/baevkir/sessionbot/internal/CardFormsTest.java
git commit -m "feat: a card form opens with its starting values (#168)"
```

---

### Task 3: A tap changes a value on the card

**Files:**
- Modify: `internal/CardStep.java`, `internal/CommandsDispatcher.java` (`place`, `rejectedAnswer` for card fields)
- Test: `CardFormsTest`

**Interfaces:**
- Consumes: Task 2's `CardStep.show`, `getFormCard()`, the wire.
- Produces: none new; `show` now edits the card it recorded.

- [ ] **Step 1: Write the failing tests**

```java
@Test void aTapMovesTheTick() {
    assertThat(run(Fixtures.commandWrapper("/add"), tap(2, 1001, "dad#at:1&form")))
        .containsExactly("send: " + CARD, "edit 1001: " + CARD.replace("Who: Me", "Who: Dad")
            .replace("✓ Me=me#at:1&form, Dad=dad#at:1&form", "Me=me#at:1&form, ✓ Dad=dad#at:1&form"));
}
@Test void noneClearsAnOptionalField() { … }                // "7#at:2&form" then "#skip:2&form": "Every: —", "✓ —=#skip:2&form"
@Test void aBooleanButtonFlipsIt() { … }                    // "false#at:4&form": "Notify: No", "Notify=true#at:4&form"
@Test void aTapDoesNotRunTheMethod() {
    assertThat(run(Fixtures.commandWrapper("/add?Milk"), tap(2, 1001, "dad#at:1&form"))).noneMatch(call -> call.contains("saved"));
}
@Test void anOptionOutsideAnOnlyOptionsFieldIsRejected() { … }   // the card is drawn again unchanged
```

- [ ] **Step 2: Run them to verify they fail**

Run: `mvn clean test -Dtest=CardFormsTest`
Expected: the new tests fail. The card is not edited, or a prompt is sent.

- [ ] **Step 3: Draw the card again after a placed answer**

Draw it as an edit of `getFormCard()` (`MessageRef.editText` with HTML and the keyboard). Answers placed at a card
field never prompt. A rejected answer on a card field clears that one answer, as #142 does, and draws the card again
without prompting.

- [ ] **Step 4: Run the tests, then the whole suite**

Run: `mvn clean test -Dtest='CardFormsTest,FormsTest'`, then `mvn clean test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal src/test/java/io/github/baevkir/sessionbot/internal/CardFormsTest.java
git commit -m "feat: a tap on a card moves its tick and edits the card (#168)"
```

---

### Task 4: Opening a field, and typed text

**Files:**
- Modify: `internal/CardStep.java`, `internal/CommandsDispatcher.java` (the card's prompt), `internal/ConversationState.java`
  (`typedField` for a card), `internal/TelegramUpdateHandler.java` (a typed message the card does not take)
- Test: `CardFormsTest`, `internal/CardFormsGroupTest.java` (new, built as `FormsGroupTest`)

**Interfaces:**
- Consumes: Tasks 2 and 3.
- Produces:
  - `CardStep.open(ConversationState conversation, MethodDescriptor method, ParameterRecord card, ParameterDescriptor field): Flux<PartialBotApiMethod<?>>`.
  - `ConversationState.cardTakes(UpdateWrapper typed): boolean`: whether a typed message has a field on the open card
    (the asked one, else the first visible required text field without a value).

- [ ] **Step 1: Write the failing tests**

```java
@Test void otherOpensTheRenderersKeyboardOnTheCard() {
    var calls = run(Fixtures.commandWrapper("/add"), tap(2, 1001, "#at:3&form"));
    assertThat(calls.get(1)).startsWith("edit 1001: Please provide the field 'Due'.").endsWith("← Back=#form:back")
        .doesNotContain("Skip");                            // asked as required, without options
}
@Test void aCalendarPageTurnKeepsBack() { … }               // the month arrow's keyboard edit of 1001 ends with Back
@Test void aPickedDateBringsTheCardBack() {                 // tap "2026-12-31" on 1001
    … .contains("edit 1001: New task / Title: — / Who: Me / Every: — / Due: 31 Dec") … "✓ 31 Dec=#at:3&form"
}
@Test void backBringsTheCardBackUnchanged() { … }           // "#form:back": "edit 1001: " + CARD
@Test void editAsksForTextUnderTheCard() {
    assertThat(run(Fixtures.commandWrapper("/add"), tap(2, 1001, "#at:0&form"), typed(3, "Milk")))
        .containsExactly("send: " + CARD, "send: Please provide the field 'Title'.",
            "edit 1001: " + CARD.replace("Title: —", "Title: Milk"), "delete 1002");
}
@Test void otherOnAnOptionFieldAsksForText() { … }          // Who → text prompt; "Grandma" → "✓ Grandma=#at:1&form"
@Test void aTypedMessageFillsTheFirstEmptyRequiredTextField() { … }   // /add, typed "Milk": "Title: Milk"
@Test void aTypedMessageTheCardDoesNotTakeGoesToTheHandlers() {
    // /add?Milk, typed "hello" with an echoing TextHandler: "send: echo hello", no card edit; then a tap still edits 1001
}
@Test void aRejectedTypedValueIsAskedAgain() { … }          // Every → Other… → "abc": "Please enter a valid value for the field 'Every'."
```

`CardFormsGroupTest`:
- `aTextPromptInAGroupCarriesASelectiveForceReply`;
- `aMembersReplyToThePromptFillsTheField`.

- [ ] **Step 2: Run them to verify they fail**

Run: `mvn clean test -Dtest='CardFormsTest,CardFormsGroupTest'`
Expected: the new tests fail.

- [ ] **Step 3: Implement `CardStep.open`**

- The field's renderer is called with no options and `required = true`.
- A `SendMessage` whose markup is an `InlineKeyboardMarkup` becomes `getFormCard().editText(…)` of its text and
  keyboard, plus a `form.back` row (`#form:back`). Any `EditMessageReplyMarkup` or `EditMessageText` the renderer
  returns for the card while it asks the field gets that row too.
- Any other `SendMessage` is sent as a question message (#142's `asPrompt` shapes it in a group). The step after its
  answer deletes it.
- The answered field, or Back, draws the card again.

- [ ] **Step 4: Route typed text**

- **In the dispatcher:** a reply to the prompt or the card, then the asked field, then the first visible required
  text field without a value.
- **In `TelegramUpdateHandler`'s private-chat fold:** a typed message that `cardTakes` refuses goes to the bare path,
  as an update that does not fold. The conversation stays as it was.

- [ ] **Step 5: Run the tests, then the whole suite**

Run: `mvn clean test -Dtest='CardFormsTest,CardFormsGroupTest,FormsTest,TelegramUpdateHandlerTest'`, then `mvn clean test`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal src/test/java/io/github/baevkir/sessionbot/internal/CardFormsTest.java src/test/java/io/github/baevkir/sessionbot/internal/CardFormsGroupTest.java
git commit -m "feat: Other… and ✏️ open a field on the card; typed text finds its field (#168)"
```

---

### Task 5: Save, a refusal on the card, and Cancel

**Files:**
- Modify: `internal/CommandsDispatcher.java`, `internal/DispatcherBotCommand.java`, `internal/CardStep.java`,
  `internal/InvocationResult.java`
- Test: `CardFormsTest`

**Interfaces:**
- Consumes: Tasks 2–4. #171's rule that a `Refusal` is found in the cause chain (`TelegramUpdateHandler.refusalIn`):
  move it to a package-private static helper `Refusals.in(Throwable): Optional<Refusal>` in `internal`, used by both.
- Produces:
  - `CardStep.refused(ConversationState conversation, MethodDescriptor method, ParameterRecord card, String text): Flux<PartialBotApiMethod<?>>`:
    draws the card with `text` as its last text line. The line goes at the next drawing.
  - `InvocationResult.cardSave: boolean`.

- [ ] **Step 1: Write the failing tests**

```java
@Test void saveRunsTheMethodWithTheRecordThenDeletesTheCard() {
    assertThat(run(Fixtures.commandWrapper("/add?Milk"), tap(2, 1001, "#form:save"))).containsExactly(
        "send: " + CARD.replace("Title: —", "Title: Milk"),
        "send: saved NewTask[title=Milk, assignee=me, days=null, due=2026-12-25, notify=true]",
        "delete 1001");
}
@Test void saveWithAnEmptyRequiredFieldIsAToast() {         // the AnswerCallbackQuery's text is "Fill in: Title"; no "saved"
}
@Test void aRefusalFromTheConstructorIsALineOnTheCard() {   // Checked: compact constructor refuses days > 0 without due
    // "7#at:2&form", "#skip:3&form", "#form:save": edit 1001 ends its text with " / A repeating task needs a due date",
    // the tap is answered without text, and a later "dad#at:1&form" edits 1001 without the line
}
@Test void aRefusalFromTheMethodIsALineOnTheCard() { … }    // the method refuses title "Taken"
@Test void anyOtherFailureIsTheCommandsError() { … }        // the generic error is sent and the conversation ends
@Test void cancelDeletesTheCardWithoutRunningTheMethod() {
    assertThat(run(Fixtures.commandWrapper("/add"), tap(2, 1001, "#form:cancel")))
        .containsExactly("send: " + CARD, "delete 1001");
}
@Test void aTapKeepsTheOtherStartingValues() {              // Review Focus 5
    // /add?Milk, "dad#at:1&form", "#form:save": "saved NewTask[title=Milk, assignee=dad, days=null, due=2026-12-25, notify=true]"
}
@Test void anActionsFormReadsItsValuesAndSaveEditsTheOpeningCard() {   // Review Focus 2
    // @OnCallback edit(TaskAction action, NewTask task) with values reading the action; tapped on message 500:
    // the card is sent as 1001; Save's Response.onCard(Screen.of(Text.of("Saved"))) edits 500, and 1001 is deleted
}
```

- [ ] **Step 2: Run them to verify they fail**

Run: `mvn clean test -Dtest=CardFormsTest`
Expected: the new tests fail.

- [ ] **Step 3: Implement Save and Cancel**

- **In `invoke`:**
  - `#form:cancel` closes the conversation and returns no invocation. The close's deletes remove the card and
    prompts.
  - `#form:save` with a visible required field empty answers the tap with `form.missing` (the command's
    `AnswerCallbackQuery`) and leaves the card as it is.
  - Otherwise it builds the record through `CardForm.construct` and sets `cardSave`.
- **`DispatcherBotCommand.dispatch` for `cardSave`:**
  - It does not close before the invocation.
  - On completion it closes and deletes as today.
  - On an error whose chain holds a `Refusal`, it keeps the conversation in progress, answers the tap without text,
    and returns `cardStep.refused(…)`.
  - Any other error propagates.
- **Building the record:** a `Refusal` from it takes the same path.

- [ ] **Step 4: Run the tests, then the whole suite**

Run: `mvn clean test -Dtest='CardFormsTest,RefusalsTest,FormsTest'`, then `mvn clean test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal src/test/java/io/github/baevkir/sessionbot/internal/CardFormsTest.java
git commit -m "feat: Save runs a card's method, a refusal stays on the card, Cancel drops it (#168)"
```

---

### Task 6: Conditions, dependent options and groups

**Files:**
- Modify: `internal/CardStep.java`, `form/FormContext.java` (`of`), `internal/ConversationState.java`, a new
  `internal/CardContext.java` (the `FormContext` of a conversation), `internal/ParameterOptions.java` (no change
  expected; options providers see `FormContext.of(context)`)
- Test: `CardFormsTest`, `src/test/java/io/github/baevkir/sessionbot/form/FormContextTest.java` (new)

**Interfaces:**
- Consumes: Task 1's `Member`s, Task 2's opening, Task 5's Save.
- Produces:
  - `FormContext.of(CommandContext)`: the open card's context, empty outside one.
  - `final class CardContext implements FormContext` (internal), with `CardContext(ConversationState conversation, MethodDescriptor method, CardForm card, Set<String> hiddenPaths)`.
  - `CardStep` evaluates `@ShowWhen` before each drawing, and before Save's record, member by member in declaration
    order.

- [ ] **Step 1: Write the failing tests**

Fixture: `Planned(@Parameter String title, @Default("0") Integer days (options 0 Once, 7 Weekly), @ShowWhen(Recurring.class) @Default("completion") String anchor, @ShowWhen(ForDad.class) Reward reward)`,
with `Reward(@Parameter(required = true) Integer amount)` and `Recurring` true when `days` is not `0`.

```java
@Test void aHiddenFieldIsNotOnTheCard() { … }               // no "Anchor" line or row while days is 0
@Test void aTapThatMeetsAConditionShowsTheField() { … }     // "7#at:1&form": the Anchor line and row appear
@Test void aHiddenFieldIsNullAndKeepsItsAnswer() { … }      // 7, then 0, then Save: anchor null; 7 again: "Anchor: completion"
@Test void aHiddenRequiredFieldDoesNotBlockSave() { … }     // hidden Reward.amount empty: Save runs
@Test void aGroupIsASectionOfTheCard() { … }                // the Reward lines and rows sit in its place
@Test void aHiddenGroupIsNull() { … }                       // saved record's reward is null
@Test void optionsMayDependOnAnotherField() { … }           // an OptionsProvider reading FormContext.of(context).answer("days")
@Test void aConditionsErrorIsTheCommandsError() { … }
@Test void aSummaryReplacesTheLines() { … }                 // @Form(summary = Line.class): the title, then its text
```

`FormContextTest`:
- `answerReadsTheRawAnswerByPath`;
- `valueConvertsItAsTheRecordWill` (`value("reward.amount", Integer.class)`);
- `aMemberHiddenEarlierReadsEmpty`;
- `actionReadsTheOpeningAction`;
- `ofIsEmptyOutsideACard`.

- [ ] **Step 2: Run them to verify they fail**

Run: `mvn clean test -Dtest='CardFormsTest,FormContextTest'`
Expected: the new tests fail.

- [ ] **Step 3: Implement `CardContext`, `FormContext.of`, conditions in `CardStep`, and the summary**

- `FormContext.of` finds the conversation's open card: `ConversationState` keeps the card's `MethodDescriptor` once
  shown.
- A hidden member is left off the card and out of Save's required check, and it is `null` through
  `construct(…, hiddenPaths)`.

- [ ] **Step 4: Run the tests, then the whole suite**

Run: `mvn clean test -Dtest='CardFormsTest,FormContextTest'`, then `mvn clean test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot src/test/java/io/github/baevkir/sessionbot/internal/CardFormsTest.java src/test/java/io/github/baevkir/sessionbot/form/FormContextTest.java
git commit -m "feat: @ShowWhen, FormContext, dependent options, groups and a card's summary (#168)"
```

---

### Task 7: An expired card

**Files:**
- Modify: `internal/TelegramUpdateHandler.java`, `internal/GroupChats.java`
- Test: `CardFormsTest`, `CardFormsGroupTest`

**Interfaces:**
- Consumes: the `form` marker (Task 2), `getFormCard()` and the field prompt (Task 4).
- Produces: a form's tap that no live card owns is answered `form.expired`, and that message's keyboard is removed
  (`EditMessageReplyMarkup` without markup). It never folds.

- [ ] **Step 1: Write the failing tests**

```java
@Test void aCardsTapAfterARestartIsExpired() {
    // run "/add" on one handler, then tap(2, 1001, "dad#at:1&form") on a fresh handler (a restart), carrying the card's keyboard:
    // the tap's answer is "This form has expired, start again", "keyboard 1001" is sent, and no /help
}
@Test void aRenderersTapOnAnExpiredCardIsExpired() { … }    // data "2026-12-31", the tapped keyboard holds "#form:back"
@Test void aTapOnACardAnotherCommandReplacedIsExpired() { … } // /add, /plain, then tap 1001
@Test void aSecondSaveIsExpired() { … }                     // Review Focus 3: "saved" once, the second Save expired
@Test void aPlainStaleTapIsUnchanged() { … }                // a "#at:1" tap without form keeps today's path
```

`CardFormsGroupTest`:
- `aCardInAGroupIsTheMembersOwn` (Review Focus 1): Bob's tap on Alice's card gets `conversation.notYours`, and Alice's
  Save runs the method;
- `aFormsTapNobodyOwnsInAGroupIsExpired`.

- [ ] **Step 2: Run them to verify they fail**

Run: `mvn clean test -Dtest='CardFormsTest,CardFormsGroupTest'`
Expected: the new tests fail. The tap shows `/help`, or the group's `action.stale`.

- [ ] **Step 3: Recognise a form's tap and expire it**

- **`isFormTap(UpdateWrapper)`:** the data carries the `form` dynamic parameter, or the tapped message's keyboard holds
  a button whose data does (as `holdsCloseButton` reads it).
- **Private chat:** check it before folding. A form's tap on a message that is neither the conversation's
  `getFormCard()` nor its open field prompt is expired.
- **Group:** `GroupChats.route` gives a tap on another member's live card `notYours`, as today. It expires a form's
  tap that no member's conversation owns, in place of `action.stale`.

- [ ] **Step 4: Run the tests, then the whole suite**

Run: `mvn clean test -Dtest='CardFormsTest,CardFormsGroupTest,TelegramUpdateHandlerGroupTest,TelegramUpdateHandlerTest'`, then `mvn clean test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal src/test/java/io/github/baevkir/sessionbot/internal/CardFormsTest.java src/test/java/io/github/baevkir/sessionbot/internal/CardFormsGroupTest.java
git commit -m "feat: a tap on an expired card says so and drops its keyboard (#168)"
```

---

### Task 8: `Response.start`, and the docs

**Files:**
- Modify: `screen/Response.java`, `internal/ResponseExecutor.java`, `internal/TelegramUpdateHandler.java`,
  `internal/RegisteredCommand.java`, `internal/DispatcherBotCommand.java`, `internal/CommandsDispatcher.java`
- Modify: `README.md` (Forms), `CHANGELOG.md` (0.11.0 Added), `CLAUDE.md` (Command dispatch: the card bullet)
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/ResponseStartTest.java` (new),
  `screen/ResponseTest.java`

**Interfaces:**
- Consumes: Tasks 2–7.
- Produces:
  - `public static Response start(String command, Map<String, String> answers)` and
    `public record Start(String command, Map<String, String> answers) implements Step`.
    `then` keeps the order of steps.
  - `RegisteredCommand.placeNamed(ConversationState conversation, Map<String, String> answers)`. The default WARNs
    and places nothing. `DispatcherBotCommand` delegates to `CommandsDispatcher.placeNamed`, which places each answer
    at its placeholder in the method taking most of the names and WARNs for each name it does not take.

- [ ] **Step 1: Write the failing tests**

`ResponseStartTest`, through `TelegramUpdateHandler` in a private chat with `CardFormsTest`'s `add`:

```java
@Test void aHandlerOpensACommandWithAnswers() {             // TextHandler: Response.start("add", Map.of("title", text))
    // typed "Milk": "send: " + CARD.replace("Title: —", "Title: Milk"); a tap on 1001 then edits the card
}
@Test void startRunsAfterTheResponsesOtherSteps() { … }     // Response.send(Screen.of(Text.of("Got it"))).then(start): "Got it" first
@Test void anUnknownCommandStartsNothing() { … }            // WARN, nothing sent, stream goes on
@Test void anUnknownAnswerNameIsDropped() { … }             // WARN naming it, the card opens without it
@Test void startInACommandsResponseIsDropped() { … }        // WARN, the command's other steps run
@Test void aStartedCommandIsGuarded() { … }                 // a guard denying /add answers as a denied typed /add
```

`ResponseTest`: `startKeepsItsCommandAndAnswers`.

- [ ] **Step 2: Run them to verify they fail**

Run: `mvn clean test -Dtest='ResponseStartTest,ResponseTest'`
Expected: compilation fails (no `Response.start`).

- [ ] **Step 3: Implement `Response.start`**

- `ResponseExecutor.execute` drops a `Start` step with a WARN.
- In `TelegramUpdateHandler`, a bare handler's result is read before it is resolved. A `Response` holding a `Start`
  is carried out without it, then its command is dispatched as `dispatchRouted` dispatches a routed text:
  `ConversationState.forCommand(UpdateWrapper.typed(update, "/" + command))`, then `placeNamed`, through
  `continueIn`.

- [ ] **Step 4: Write the docs**

- **README, Forms section:** a "Cards" subsection:
  - the `NewTask` declaration;
  - the controls and their buttons;
  - starting values (`values` counts whole, `@Default` otherwise);
  - `@ShowWhen` and `FormContext`, groups;
  - Save, a `Refusal` as a line, Cancel, expiry;
  - typed text;
  - `Response.start`.
- **CHANGELOG 0.11.0 Added:** the card (#168).
- **CLAUDE.md, "Command dispatch":** one bullet on the card: `CardForm`, `CardStep`, the `form` marker, Save's
  refusal path and expiry.

- [ ] **Step 5: Run the tests, then the whole suite**

Run: `mvn clean test -Dtest='ResponseStartTest,ResponseTest,CardFormsTest'`, then `mvn clean test`
Expected: PASS, 0 warnings.

- [ ] **Step 6: Commit**

```bash
git add README.md CHANGELOG.md CLAUDE.md src/main/java/io/github/baevkir/sessionbot src/test/java/io/github/baevkir/sessionbot/internal/ResponseStartTest.java src/test/java/io/github/baevkir/sessionbot/screen/ResponseTest.java
git commit -m "feat: Response.start opens a command with answers; docs for card forms (#168)"
```
