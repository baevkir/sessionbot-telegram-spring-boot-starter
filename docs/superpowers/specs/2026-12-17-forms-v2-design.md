# Forms v2: editable forms with groups, variants and layouts

Date: 2026-12-17, moved from family-iot on 2026-12-25 · Status: stage 1 approved by the owner on 2026-12-25 (whole,
with a `Refusal` in place of `FormRejection` and a refusal keeping the form open); stage 1 decisions are in
"Stage 1 in this library" below · Issues #168 (stage 1, 0.11.0), #175, #176, #177 (stages 2 to 4, 0.12.0); takes in
#158 and #52

## Intent

#142's forms work as a questionnaire. Every field starts open, an answered one collapses to `Field: value [Change]`,
and the command runs as soon as the last field is answered. Bots mostly need something else when they create or edit
a record: choices that already hold sensible values, where the person changes one or two and then saves. Sometimes
everything belongs on one card. Sometimes each field gets its own message. Sometimes the person is led step by step.

family-iot's task draft is such a card today, built by hand: 13 hidden commands, `DraftService` (375 lines) and a
`task_drafts` table hold its state. The aim is for that card, and every other input of more than one value, to become
a record taken by an `@OnCommand` or `@OnCallback` method. The library runs the conversation, and the method's body
only does the work.

## What a person sees

**A card** (layout `CARD`, flow `ALL`), which is family-iot's task draft today:

```
📝 Нове завдання
Винести сміття
Хто: Женя · щотижня · від виконання · з сьогодні
[Я] [Алла] [✓ Женя] [Всі]
[Раз] [Щодня] [✓ Тиждень]
[Місяць] [Інше…]
[✓ від виконання] [за графіком]
[✓ Сьогодні] [Завтра] [📅 Інша…]
[✓ Без часу] [08:00] [20:00] [🕐 Інший…]
[10 грн] [20 грн] [50 грн]
[Інша…] [✓ Без грошей]
[✏️ Назва] [📝 Опис] [🔔 Нагадувати]
[💾 Зберегти] [✖ Скасувати]
```

A tap on «Щодня» moves the tick, and the card is edited in place. A tap on «Раз» hides the anchor row, because the
anchor only means something for a recurring task. A tap on «Я» hides the money rows, because money is offered only
when an adult gives a task to a child. A tap on «📅 Інша…» turns the card into the calendar, and the picked date
brings the card back with «✓ 25.12» on that button.

**A message per member** (layout `FIELDS`, flow `ALL`). The last message carries Save and Cancel:

```
Хто?        [Я] [Алла] [✓ Женя] [Всі]
Як часто?   [Раз] [Щодня] [✓ Тиждень] [Місяць] [Інше…]
Відлік?     [✓ від виконання] [за графіком]
Коли?       [✓ Сьогодні] [Завтра] [📅 Інша…]
            [💾 Зберегти] [✖ Скасувати]
```

**Step by step.** With flow `STEPS`, the next member appears under the previous one once it is answered, and earlier
answers stay editable. With flow `STEPS_IN_PLACE`, one member shows at a time on one message, as a wizard:

```
📝 Нове завдання · 2/4
Винести сміття · Хто: Женя
Як часто?
[Раз] [Щодня] [Тиждень] [Місяць] [Інше…]
[← Назад]
```

## Decided by the owner

- **Controls, not questions.** Every field starts with a value, ticked. The buttons stay after a tap, which moves
  the tick. The command runs only on an explicit Save, next to Cancel. All three matter.
- **The method receives the finished record** and does the work in its body. Forms are declared on records taken by
  `@OnCommand` and `@OnCallback`. `@BotCommand` and `@CommandMethod` are on their way out (#144).
- **Maximum flexibility.** The same form works as one card, as a message per field, or step by step, and groups
  within a form can follow different rules.
- **Dependent fields live in the library.** A field or a group shows only while a condition on the other answers
  holds, and the form re-renders what changed.
- **Groups** are nested records with their own rules. **Variants** are sealed interfaces of records, where the
  person's choice picks the subtype.
- **After Save** the form's messages are deleted, the method runs, and its result is shown as any command's.
- **In memory.** A form lives in the conversation and is gone after a restart or `chat-idle-ttl`. A tap on it then
  says the form has expired.
- **The opt-in is a layout on `@Form`**, not a second annotation. `@Form` with no attributes stays #142's
  questionnaire.
- **Values read in the viewer's language** on buttons and in the card's text: a date as `25.12`, a time as `08:00`,
  never `2026-12-25`.
- **`FormContext` paths are strings** (`"schedule.recurrence.days"`).
- **Several values in one field:** a `List` or `Set` field with options takes several ticks (a member's modules,
  a child's parents, a list's members).
- **Saving on each change** as well as on Save, so settings screens, which apply every tap at once today, become
  forms too.
- **Every multi-value input in family-iot moves to forms** (the adoption plan below).
- **Stages:** see Stages below. Claude split the owner's three into four, giving several values and saving on each
  change a stage of their own.
- **Stage 1 is one piece** (2026-12-25): conditions, groups and `Response.start` stay in it, since the task draft,
  its first user, needs them.
- **A refusal is a `Refusal`** (#171, 2026-12-25), not a form's own exception, and on a form it is a line on the form,
  which stays open, whether the record's constructor or the method refuses.

## Approaches

**Opt-in:**
- **A layout on `@Form`. Picked by the owner.** `@Form` with no attributes stays #142's
  questionnaire (`Layout.QUESTIONS`), so nothing changes for existing users. `CARD` and `FIELDS` are the editable
  layouts. One annotation marks a record as a form, and the layout says how it is asked.
- **A second annotation** (`@EditForm`). This keeps #142 untouched in the code too, but two annotations would share
  every field rule, and a record could carry both.

**Layouts:**
- **Two settings on a recursive model. Picked.** `layout` (`CARD`: one message; `FIELDS`: a message per member) and
  `flow` (`ALL`, `STEPS`, `STEPS_IN_PLACE`) make every combination the owner listed. Stage 4 adds an app-supplied
  layout for anything else.
- **A fixed list of modes** (card, messages, wizard). Simpler to name, but each new look would be a library release.

**Dependent fields:**
- **Variants for structure, conditions for values. Picked.** A sealed interface expresses "these fields exist only
  for this kind", and a condition expresses "this field shows only when another holds this value".
- **Conditions only.** This works, but planing's anchor, "no date" and start date would each need a condition that
  repeats the recurrence rule.

## Behaviour

### Declaring a form

```java
@Form(layout = Form.Layout.CARD, title = "📝 Нове завдання")
public record NewTask(
    @Parameter(displayName = "Назва") String title,
    @Parameter(displayName = "Хто", rendering = @Rendering(optionsProvider = Assignees.class))
    @Default(provider = Me.class) String assignee,
    @Parameter(displayName = "Як часто", rendering = @Rendering(options = {
        @RenderingOption(value = "0", displayValue = "Раз"), @RenderingOption(value = "1", displayValue = "Щодня"),
        @RenderingOption(value = "7", displayValue = "Тиждень"), @RenderingOption(value = "30", displayValue = "Місяць")}))
    @Default("0") Integer intervalDays,
    @Parameter(displayName = "Відлік") @Default("completion") @ShowWhen(Recurring.class) Anchor anchor,
    @Parameter(displayName = "Коли", required = false) @Default(provider = Today.class) LocalDate date) {}
```

- `@Form` gains `layout` (`QUESTIONS` by default, then `CARD`, `FIELDS`), `flow` (`ALL` by default, then `STEPS`,
  `STEPS_IN_PLACE`), `title` (a `{key}` label allowed; the card's first line, or the first message's), `values` (a
  provider of the whole record's starting values, below) and `summary` (the card's text, below).
- **Members** of a form are its fields (record components) and its groups (record components whose type is a record).
  A component whose type is a sealed interface of records is a variant choice.
- Every field rule of #138 and #142 holds: `@Parameter`'s name, display name, `required`, renderer and options.
- `@Form` with `layout = QUESTIONS` is #142, unchanged. The attributes and annotations below fail startup on it.

### Starting values

A field's starting value comes from the first of these that gives one:
1. an answer the form was opened with, from the command's text, a button, or a handler (see Opening);
2. the whole record's values, from `@Form(values = …)` or a group's `@Group(values = …)`;
3. the field's `@Default`: a static answer (`@Default("0")`, converted like any answer) or a provider
   (`@Default(provider = Me.class)`).

```java
@FunctionalInterface
public interface FormValue {                         // one field's starting answer; empty for none
    Publisher<String> value(FormContext form);
}

@FunctionalInterface
public interface FormValues<T extends Record> {      // a record's or group's starting values; a null component gives none
    Publisher<T> values(FormContext form);
}

public interface FormContext {
    CommandContext context();
    <A> Optional<A> action(Class<A> type);            // the @OnCallback action the form was opened with
    Optional<String> answer(String path);             // "title", "schedule.time", "schedule.recurrence.days"
    <T> Optional<T> value(String path, Class<T> type); // the answer converted, as the record will get it
}
```

`FormValues` is what editing needs: the provider reads the stored task by the action's id and returns it as the form
record. A required field left without a value starts empty and marked unanswered.

### Fields as controls

- **Options** show as buttons, with the current value ticked (`form.selected`: `✓ {0}`). A tap moves the tick and
  the field's message is edited in place. The buttons carry `#at:<position>&<value>`, as #139's buttons do.
- **"Other…"** (`form.other`: `Інше…`) ends the row of a field whose options do not restrict it (no `onlyOptions`).
  It opens the field's own renderer: the calendar for a `LocalDate`, the time picker for a `LocalTime`, a text prompt
  otherwise. The answer brings the field back. A value that matches no option shows ticked on the Other button
  (`✓ 25.12`).
- **Values read in the viewer's language.** A date or time shows in the viewer's language on its button and in the
  card's text (`25.12`, `08:00`), never as the raw answer. A field with options shows the option's label, as in #142.
- **No value**: an optional field gets a "none" option. An option whose value is empty is that option, so a field
  can name it («Без часу», «Без грошей»). Without one, the field gets `form.none` (`—`) first.
- **A text field** (no options) shows its value in the card's text, or in its own message, with an edit button
  (`form.edit`: `✏️ {0}`). A tap on it, or a reply to the field's message, asks for the new text.
- **A `Boolean`** with two options is one toggle button that shows the current value's label («🔔 Нагадувати»), and
  a tap flips it. Without options it reads `✓ {name}` or `{name}`.
- **A rejected answer** (outside `onlyOptions`, not convertible) is asked again for that field, as in #142.

### Conditions and dependent options

```java
@FunctionalInterface
public interface FormCondition {
    Publisher<Boolean> test(FormContext form);
}

@Component
@RequiredArgsConstructor
class ForChild implements FormCondition {             // money only when an adult gives the task to a child
    private final CallerDirectory callers;
    private final Members members;

    @Override
    public Mono<Boolean> test(FormContext form) {
        String assignee = form.answer("assignee").orElse(null);
        return callers.current(form.context().getUser().getId())
            .flatMap(viewer -> viewer.child()
                ? Mono.just(false)
                : members.of(viewer).map(family -> family.stream()
                    .anyMatch(member -> member.child() && member.login().equals(assignee))));
    }
}
```

- `@ShowWhen(SomeCondition.class)` goes on a field or a group: a bean that reads the current answers and the
  conversation. A hidden member is `null` in the record, whatever it held before, and its answer is kept while it is
  hidden, so showing it again brings the value back.
- An `OptionsProvider` reads the other answers through `FormContext.of(context)`, so a field's options may depend on
  another field (dates offer «Без дати» only for a one-time task).
- After each change, the form re-evaluates conditions and option providers. It edits the messages whose content
  changed, and sends or deletes members that appear or disappear. On a card, it redraws the card.

### Groups

```java
@Form(layout = Form.Layout.FIELDS)
public record NewTask(
    @Group Basics basics,                                         // one message: title and who
    @Group(flow = Form.Flow.STEPS) Schedule schedule,             // its fields appear one after another
    @Group @ShowWhen(ForChild.class) Reward reward) {}            // only for a child's task

public record Basics(String title, @Default(provider = Me.class) String assignee) {}
public record Schedule(Recurrence recurrence, @Parameter(required = false) LocalTime time) {}
public record Reward(@Parameter(required = false) BigDecimal amount) {}
```

- A record-typed member is a group, with or without `@Group`. Groups nest, and one group record can serve several
  forms.
- A group's rules: `layout` (`CARD` by default, or `FIELDS`), `flow`, `values`, plus `@ShowWhen` on the member.
- **The layout is recursive.** A `CARD` group is one message holding everything inside it. A `FIELDS` group gives
  each member its own message, and each nested group is laid out by its own layout. A group inside a `CARD` is part
  of that card, so `layout = FIELDS` there fails startup.
- **The flow** says how a group's members appear: all at once; one after another, each under the previous (`STEPS`);
  or one at a time in the same place (`STEPS_IN_PLACE`, with «← Назад»). On a card, the flow applies to the card's
  rows.
- In the step flows, `@Form(stopOnFilled = true)` (the default) stops on a member that already has a value, with its
  value ticked and «Далі →» (`form.next`). `false` skips it, and it can still be changed in the summary before Save.

### Variants

```java
public sealed interface Recurrence permits Once, Every {}

@Variant(value = "once", label = "Раз")
public record Once(@Parameter(displayName = "Коли", required = false) LocalDate date) implements Recurrence {}

@Variant(value = "every", label = "Повторюване")
public record Every(@Default("7") int days, @Default("completion") Anchor anchor,
                   @Default(provider = Today.class) LocalDate start) implements Recurrence {}
```

- A sealed-interface member shows as a choice row, one option per permitted record (`@Variant(value, label)`), with
  the chosen one's members after it. `@Default("once")` on the member picks the starting variant.
- The method gets the chosen subtype: `switch (task.schedule().recurrence()) { case Once once -> …; case Every every -> … }`.
- Each variant keeps its own answers, so switching back and forth loses nothing.

### Several values in one field

```java
@Parameter(displayName = "Модулі", rendering = @Rendering(optionsProvider = Modules.class))
Set<String> modules
```

- A `List` or `Set` component with options shows every option as a toggle. A tap adds or removes that option's tick,
  and several may be ticked. `@Default` takes several values (`@Default({"planing", "shopping"})`).
- A required one needs at least one tick. Its options restrict it, so it has no "Other…".
- The record gets the ticked values in the options' order.

### Saving on each change

```java
@Form(layout = Form.Layout.CARD, save = Form.Save.EACH_CHANGE, values = MemberValues.class, buttons = MemberButtons.class)
public record MemberSettings(Role role, Boolean child, Set<String> modules, /* … */) {}

@OnCallback
public Mono<Void> change(AdminActions.Member action, User from, MemberSettings settings, FormChange change) {
    return switch (change.path()) {
        case "child" -> users.setChild(caller(from), action.userId(), settings.child());
        case "modules" -> users.setModules(caller(from), action.userId(), settings.modules());
        default -> Mono.empty();
    };
}
```

- `@Form(save = …)`: `BUTTON` (the default) runs the method on Save, while `EACH_CHANGE` runs it after every change
  and keeps the form open. The form then has no Save or Cancel, only `form.close` («✖ Закрити»), which deletes it.
- The method may take a `FormChange`: the path that changed, with its old and new answers. Settings that are stored
  field by field need to know which one changed.
- A `Refusal` from the method undoes that change and shows its text as an alert. family-iot's
  `bootstrap_managed` and `child_restricted` refusals map onto it.
- After the method succeeds, a form with `values` reads them again and shows what was stored. A change can move other
  fields: marking a member a child drops his `mcp` grant.
- A tap answer (a toast) from a returned `Response` is shown, and the rest of its steps are ignored.

### Buttons of its own

`@Form(buttons = …)` names a bean that adds buttons to the form's last rows: ordinary `Button`s whose actions are
handled by `@OnCallback` methods outside the form. A tap on one ends the form first. family-iot needs them for «🗑
Видалити список», the `/admin` card's «← Назад» and the family card's invite links.

```java
@FunctionalInterface
public interface FormButtons {
    Publisher<List<Button>> buttons(FormContext form);
}
```

### The card's text

The card's text is the `title`, then a line per visible field, `form.value` (`{0}: {1}`). `@Form(summary = …)` names
a bean that writes it instead:

```java
@FunctionalInterface
public interface FormSummary {
    Publisher<Text> summary(FormContext form);
}
```

family-iot uses one for «Хто: Женя · щотижня · з сьогодні · о 08:00».

### Saving and cancelling

- **Save** (`form.save`: `💾 Зберегти`) is refused while a visible required field has no value. The refusal is a
  toast, `form.missing` (`Заповни: {0}`), naming the empty fields.
- On Save the record is built through its canonical constructor, and the method runs. A `Refusal` (#171) from the
  compact constructor or from the method keeps the form open and shows its text: on a card, as a line under the
  text; in the other layouts, in the Save message. Any other exception is the command's error, as in #138.
- Once the method has run, its result is shown as any command's, and the form's messages are deleted (with the
  person's typed answers, as a conversation's are). `Response.onCard` edits the card the conversation was opened
  from, so an edit started from a task card updates that card.
- **Cancel** (`form.cancel`: `✖ Скасувати`) deletes the form's messages and ends the conversation without running the
  method.

### Opening a form

- **From a command:** `/add` opens the form with its starting values. `/add Винести сміття` answers the first
  position, as today.
- **From a button:** an `@OnCallback` method taking the action and the form opens it, with `values` reading the
  action.
- **From a handler (new):** `Response.start("add", Map.of("title", text))` opens a command's form in the handler's
  chat with these answers given. family-iot's plain text "Винести сміття" opens `/add` with the title filled in.
- Typed text with no field waiting for it goes to the first visible required text field without a value. With none,
  the form does not take it, and the bot's handlers get it as usual.

### Lifetime

A form lives in the conversation, in memory. After a restart or `chat-idle-ttl`, a tap on one of its messages answers
`form.expired` (`Форма застаріла, почни знову`) and removes that message's keyboard. It is never a silent no-op, and
the tap never starts the command afresh.

### Groups chats and private conversations

#142's rules hold: in a group, a text prompt carries a selective `ForceReply`, which Telegram never lets the bot edit,
so on a card it is a separate message, deleted after the answer. `FIELDS` sends a message per member, so #142's rate
limit note applies. A tap on another member's form gets `conversation.notYours`.

### Stage 4: a layout supplied by the app

```java
public interface FormLayout {
    Publisher<Response> render(FormState state);      // the form's current state as screens: one message or many
}
```

`@Form(layout = Form.Layout.CUSTOM, renderer = MyLayout.class)` hands rendering to a bean. The library keeps the
model: values, conditions, Save, Cancel and expiry. The layout turns state into `Screen`s whose buttons carry form
events (set a value, open a field, next, back, save, cancel) through a public `FormEvents` builder.

## Stages

| Stage | Holds | Enough for, in family-iot |
|---|---|---|
| 1 | `@Form(layout = CARD, flow = ALL)`, `title`, `summary`, `values`; `@Default`, `FormValue`, `FormValues`; controls (ticks, Other…, none, text, Boolean) with values in the viewer's language; `@ShowWhen`, `FormCondition`, `FormContext`, dependent options; nested groups as sections of the card; Save, a `Refusal` on the form, Cancel; `Response.start`; expiry | the task draft (create and edit), `/gkeep`, the family card and a new family, `/log` |
| 2 | several values in one field; `save = EACH_CHANGE`, `FormChange`, `form.close`; `buttons`, `FormButtons` | the `/admin` member card, `/health` settings, a list's settings, a new list |
| 3 | variants (`@Variant`); flows `STEPS`, `STEPS_IN_PLACE`, `stopOnFilled`; layout `FIELDS`; per-group `layout` and `flow` | equipment add and edit, check-in, discomfort, the task's recurrence as a variant |
| 4 | `Layout.CUSTOM`, `FormLayout`, `FormState`, `FormEvents` | anything else |

## family-iot as the first user

**Planing's task draft, on stage 1:**

```java
@Form(layout = Form.Layout.CARD, title = "📝 Нове завдання", summary = TaskSummary.class, values = TaskValues.class)
public record TaskForm(
    @Parameter(displayName = "Назва") String title,
    @Parameter(displayName = "Хто", rendering = @Rendering(optionsProvider = Assignees.class))
    @Default(provider = Me.class) @ShowWhen(Adult.class) String assignee,
    @Parameter(displayName = "Як часто", rendering = @Rendering(options = { /* Раз, Щодня, 3 дні, Тиждень, 2 тижні, Місяць */ }))
    @Default("0") Integer intervalDays,
    @Parameter(displayName = "Відлік", rendering = @Rendering(options = { /* від виконання, за графіком */ }))
    @Default("completion") @ShowWhen(Recurring.class) Anchor anchor,
    @Parameter(displayName = "Коли", required = false, rendering = @Rendering(optionsProvider = DateChoices.class))
    @Default(provider = Today.class) LocalDate date,
    @Parameter(displayName = "О котрій", required = false, rendering = @Rendering(options = {
        @RenderingOption(value = "", displayValue = "Без часу"), @RenderingOption("08:00"), @RenderingOption("20:00")}))
    @ShowWhen(Dated.class) LocalTime time,
    @Parameter(displayName = "💰 Сума", required = false, rendering = @Rendering(options = {
        @RenderingOption("10"), @RenderingOption("20"), @RenderingOption("50"),
        @RenderingOption(value = "", displayValue = "Без грошей")}))
    @ShowWhen(ForChild.class) BigDecimal reward,
    @Parameter(displayName = "📝 Опис", required = false) String description,
    @Parameter(displayName = "Нагадування", rendering = @Rendering(options = {
        @RenderingOption(value = "true", displayValue = "🔔 Нагадувати"),
        @RenderingOption(value = "false", displayValue = "🔕 Без нагадувань")}))
    @Default("true") Boolean notify) {

    public TaskForm {
        if (intervalDays != null && intervalDays > 0 && date == null) {
            throw new Refusal("Повторюване завдання потребує дати");
        }
    }
}

@Component
@RequiredArgsConstructor
public class TaskCommands {

    @OnCommand(value = "add", description = "Додати завдання")
    public Mono<Screen> add(User from, TaskForm task) { ... }

    @OnCallback                                      // ✏️ on a task card
    public Mono<Screen> edit(TaskActions.Edit action, User from, TaskForm task) { ... }
}
```

`TaskTextHandler` shrinks to `Response.start("add", Map.of("title", text))`. `DraftService`, `task_drafts`,
`DraftActions`, `DraftCardPresenter` and the 13 `Draft*Command`s go. The child rules stay in `TaskService`: a child's
`assignee` is hidden (`Adult`) and set to himself there.

**Workout's equipment add, on stage 3:**

```java
@Form(layout = Form.Layout.FIELDS, flow = Form.Flow.STEPS)
public record NewEquipment(
    @Parameter(displayName = "Назва предмета") String name,
    @Parameter(displayName = "Скільки штук?", rendering = @Rendering(options = {
        @RenderingOption("1"), @RenderingOption("2"), @RenderingOption("4")}))
    @Default("1") Integer quantity,
    @Parameter(displayName = "Ваги одного предмета, кг (через пробіл)", required = false) String weights) {}
```

**Shopping's `/gkeep`, on stage 1:** a `CARD` with the Keep list's name (a text field) and the priority (options 1–5,
`@Default("3")`).

**The adoption plan.** Every multi-value input in family-iot moves to forms, in this order, each as its own issue and
PR:

| # | Bot | Place | Form | Replaces | Stage |
|---|---|---|---|---|---|
| 1 | shopping | `/gkeep` | card, Save | two prompts in a row | 1 |
| 2 | planing | task draft, create and edit | card, Save; conditions; `values` from the task | `DraftService`, `task_drafts`, `DraftActions`, `DraftCardPresenter`, 13 `Draft*Command`s | 1 |
| 3 | bot-admin | family card (name, AI limit), new family | card, Save | `FamilyActions` rename and limit pickers | 1 |
| 4 | workout | `/log`, a manual reading (metric, value, date) | card, Save | new; readings are logged only through Claude today | 1 |
| 5 | bot-admin | `/admin` member card: role, child, modules, report day and time, parents, AI limit | card, each change; conditions | `AdminPresenter`'s card and pickers and most of `AdminActions` | 2 |
| 6 | workout | `/health` settings: alerts, digest, day, time | card, each change | `HealthCommand`'s `alerts`/`digest`/`digestday`/`digesttime` branches | 2 |
| 7 | shopping | a list's settings: name, digest, members (and «🗑», a button of its own) | card, each change | `SettingsCommand`, `RenameCommand`, `MemberCommand` | 2 |
| 8 | shopping | a new list: name, members, digest | card, Save | the name prompt | 2 |
| 9 | workout | equipment add and edit | steps, Save | `EquipmentActionCommand`'s add, rename, quantity and weights | 3 |
| 10 | workout | check-in (sleep, then energy) and discomfort (area, then severity) | steps in place | `CheckinStepCommand`, `Discomfort*Command` | 3 |

Out of scope: the meal questions (#144 in family-iot), whose fields the model writes per meal, so no record describes
them.

## Goals, non-goals, anti-goals

- **Goals:**
  - one record describes a form;
  - the same form works as a card, a message per member or step by step;
  - values start filled and stay changeable until Save;
  - conditions and variants replace hand-written draft state;
  - editing reuses the creating form.
- **Non-goals:**
  - persistence across restarts;
  - validation rules beyond `required`, options and the compact constructor;
  - forms inside inline mode;
  - a visual editor.
- **Anti-goals:**
  - `@Form` without a layout behaving differently from #142;
  - a renderer needing a change to work in a form;
  - an answer landing silently in another field than the one it was given for;
  - a tap on an expired form doing anything but saying so.

## Constraints

- A public library: opt-in and backward compatible. New labels in the en, uk and ru bundles: `form.selected`,
  `form.other`, `form.none`, `form.edit`, `form.save`, `form.cancel`, `form.missing`, `form.next`, `form.back`,
  `form.expired`, `form.close`.
- Callback data is capped at 64 bytes: a tap carries a position and a value only, never a path or a label.
- The build fails on any compiler warning, and only the current telegrambots API may be used.
- Telegram never lets a bot edit a message sent with a `ForceReply`.

## Left to the builder

Stage 1 answers these in "Stage 1 in this library" below; later stages answer theirs in their own designs.

- How answers map to positions. A group's members flatten depth-first in declaration order. A variant choice takes
  one position, followed by every variant's members in `permits` order. Reordering changes positions, as for records
  today.
- How a form button is recognised once its form has expired.
- How a plain renderer's `SendMessage` becomes an edit of the card when a field is opened on it, the gap #158 named.
  A `ScreenParameterRenderer` already can.
- How `Response.start` enters the dispatcher.
- Docs: the README's Forms section, the CHANGELOG and CLAUDE.md.

## Calls made by Claude, for the owner to check

- Starting values come from given answers, then `values`, then `@Default`. (The owner decided on 2026-12-25 that a
  record from `values` counts whole, its `null` components too, and `@Default` applies only when `values` gives none.)
- A hidden member is `null` in the record, and its answer is kept for when it shows again.
- An optional field's "none" is an option with an empty value, or `form.none`.
- A `Boolean` with two options is a toggle.
- A `Refusal` keeps the form open with its text, and any other exception stays the command's error (the owner
  chose `Refusal` over a `FormRejection` of its own).
- Typed text with nothing waiting goes to the first empty required text field, else to the bot's handlers.
- A group inside a `CARD` cannot be `FIELDS`.
- In the step flows, `stopOnFilled = true` by default.
- Save is refused with a toast while a visible required field is empty.
- Several values and saving on each change form a stage of their own (stage 2), ahead of variants and steps.
- Saving on each change shows «✖ Закрити» in place of Save and Cancel, undoes a change its method rejects, and reads
  `values` again after a change.
- A method saving on each change learns what changed through `FormChange`.
- A form's own buttons end the form before their action runs.

## Stage 1 in this library

Decided on 2026-12-25 for #168, from the code as #142 left it. Where this section and the vision above differ, this
section is stage 1's.

### Approaches to building it

- **On #142's answers by position. Picked.** A form's fields are positions of the method's template, as #142's are. A
  tap writes an answer at its position (`#at`), and the card is drawn again from the answers. This keeps what positions
  already carry: placing an answer, the option and conversion checks, asking a field again, the renderers, the group
  routing and the stale-tap rules. The 64-byte cap settles it too: a tap can carry a position, never a path.
- **A form engine of its own, keyed by path.** Its model would suit the later stages, but it would repeat each of
  those rules, a path does not fit in a button, and #142's forms would run on a second engine beside it.

### What stage 1 holds

As the Stages table says: `@Form(layout = CARD)` with `title`, `summary` and `values`; `@Default`, `FormValue`,
`FormValues`; the controls; `@ShowWhen`, `FormCondition`, `FormContext` and dependent options; nested groups as sections
of the card; Save, a refusal on the form, Cancel; `Response.start`; expiry. An attribute of a later stage (`flow`,
`save`, `buttons`, `stopOnFilled`, a group's `layout` or `flow`) is added in that stage, not before.

### Declaring

- `@Form` gains `layout` (`QUESTIONS`, the default, which is #142; `CARD`), `title` (a `{key}` label allowed),
  `summary` (a `FormSummary` bean type) and `values` (a `FormValues` bean type).
- `@Default` goes on a component: `String[] value()` (one value in stage 1; stage 2 takes several) or
  `Class<? extends FormValue> provider()`, never both. An empty value is the field's "none".
- `@ShowWhen(Class<? extends FormCondition>)` goes on a component, a field or a group.
- `@Group(values = …)` may go on a record-typed component. Such a component is a group with or without it.
- The beans (`FormValue`, `FormValues`, `FormCondition`, `FormSummary`) are looked up as options providers are:
  with `resolveBeans`, a missing bean fails startup, and offline they are not looked up.
- Startup fails, naming the record and the member, on:
  - `title`, `summary`, `values`, `@Default`, `@ShowWhen` or `@Group` on a `QUESTIONS` form or a plain parameter
    record;
  - a record-typed component of a `QUESTIONS` form or of a plain parameter record (as today);
  - a method taking a `CARD` form and another `@Form`;
  - a `@Default` with both a value and a provider, or with more than one value;
  - a field of a `CARD` form with a `ScreenParameterRenderer` (as #142's `RendererChecks` does).

### Positions and paths

- A card's members flatten depth-first in declaration order. A field of a nested group is named by its path
  (`schedule.time`), and that path is its placeholder name. Names thus stay unique across groups, and `FormContext`
  paths are placeholder names. An explicit `arguments` template writes them as `{schedule.time}`.
- A method's other answer parameters are asked before the card shows, whatever their place in the template. The card
  is the last step before the method runs.

### Opening and starting values

- The card is opened when the method's other parameters are answered and the conversation shows no card yet. Each
  field without an answer then gets its starting value: the form's or its group's `values`, then its `@Default`. A
  hidden field gets one too, so it has a value when it shows.
- **A record from `values` is a record that exists** (decided by the owner on 2026-12-25). Each of its components is
  the field's starting value, a `null` one too: an optional field starts at none, a required one starts unanswered,
  and `@Default` is not applied to the fields that record covers. A `values` that gives nothing (an empty `Mono`, as a
  form that creates rather than edits returns) leaves its fields to their `@Default`. A group's `values` covers that
  group's fields, and the form's covers the rest. A starting value is written as an answer, so the record
  is built from answers alone. An answer given with the command (`/add Винести сміття`) or by `Response.start` stays.
- Starting values are read once, when the card opens. A provider's failure is the command's error.
- A required field still without a value is marked unanswered on the card: its line reads `form.none`.

### The card

- One message: the `title`, a line per visible field (`form.value`, `{0}: {1}`), or the `summary` bean's text in their
  place, then a refusal's line if one is shown. Its keyboard holds each visible field's rows in member order, then
  `[💾 Save] [✖ Cancel]`.
- **Options** come from `@Rendering`'s options, an `OptionsProvider` or an enum's constants. They are laid out as
  `TextParameterRenderer` lays them out (`OptionRows`), with the current one ticked (`form.selected`, `✓ {0}`).
- **"Other…"** (`form.other`) ends the row of a field whose options do not restrict it (no `onlyOptions`, not an
  enum). It shows `✓ {value}` while the value matches no option. A field with no options but a renderer of its own (a
  date, a time) has only that button.
- **None.** An optional field offers "none": its option with an empty value, else `form.none` (`—`) first. A tap on it
  writes the empty answer, which is no value for an optional field, as `skip` leaves it today.
- **A text field** (a `String` without options) shows its value in its line, with `✏️ {name}` (`form.edit`).
- **A `Boolean`** with two options is one button showing the current option and carrying the other. Without options it
  reads `✓ {name}` or `{name}`.
- **Values in the viewer's language.** A date reads by `form.date` (`dd.MM`), or by `form.dateWithYear` outside the
  current year. A time reads `HH:mm`. An option reads its display value, a `Boolean` without options yes or no, and a
  text field reads as given, HTML-escaped.
- After each change, conditions and options are evaluated again and the card is edited once. An unchanged edit
  completes, as `MessageSender`'s does.

### The wire

- A form button carries the new dynamic parameter `form`, which marks it as a form's, beside what it does:
  - an option: `Weekly#at:3&form`;
  - opening a field: `#at:6&form`;
  - Save: `#form:save`;
  - Cancel: `#form:cancel`;
  - Back from an opened field: `#form:back`.
- A value is an option's value, as #139's buttons carry it. A button over 64 bytes is the warning `CommandBuilder` logs
  today.

### Opening a field on the card

- "Other…" or `✏️` asks the field through its renderer, as #142 asks it, but without its options and as required:
  the card already shows both, so the renderer adds no option rows and no Skip. A text field's prompt is thus always
  a text prompt, and in a group it always gets its `ForceReply`.
- The renderer's `SendMessage` with an inline keyboard (the calendar, the time grid) becomes an edit of the card's text
  and keyboard, with a `form.back` row added. A method the renderer returns for the card while it asks the field (the
  calendar's month switch edits the keyboard) gets that row too. The answer, or Back, draws the card again.
- A text prompt (a `SendMessage` without an inline keyboard) is sent as its own message. In a group it carries a
  selective `ForceReply`, which Telegram never lets the bot edit. The card stays above it, and the prompt is deleted
  once answered or with the form.
- A rejected answer asks that field again, as #142 does.

### Typed text

- A reply to the field's prompt, or to the card while it asks a field, answers that field.
- A message that replies to nothing goes to the asked field while one is asked. Otherwise it goes to the first visible
  required text field without a value.
- With neither, the form does not take it. The update goes to the bot's handlers as a bare update, and the form stays
  open. In a group, a message that replies to no bot message already goes only to the handlers.

### Conditions and dependent options

- A condition is evaluated on every drawing, member by member in declaration order, with the current answers. Its
  error is the command's.
- `FormContext.answer` and `value` read a form as it would be saved: a member hidden by a condition evaluated before
  it reads empty, and every other member reads its answer.
- A hidden member is not on the card, is not required, and is `null` in the record. Its answer is kept.
- `FormContext.of(CommandContext)` gives `Optional<FormContext>`, empty outside a card. An `OptionsProvider` reads the
  other answers through it.

### Groups

A group is a section of the card: its fields' lines and rows, in its place. It has no heading in stage 1. Groups nest.
A hidden group hides each of its fields and is `null` in the record.

### Save, a refusal, Cancel

- **Save** is refused while a visible required field has no value. The refusal is the toast `form.missing`
  (`Fill in: {0}`), naming them.
- Otherwise the record is built and the method runs.
  - **A `Refusal`** from the compact constructor or from the method (found in the cause chain, as #171 finds it) keeps
    the form open. Its text shows as a line under the card's text until the next change, and the tap is answered
    without text.
  - **Any other exception** is the command's error, as #171 handles it.
- On success the method's results are shown, then the conversation closes, which deletes the card and the form's
  prompts with the person's typed answers.
- **Cancel** ends the conversation without running the method. That deletes the same messages.

### Expiry

A tap is a form's when its data carries `form` or the tapped message's keyboard holds a button whose data does (a
renderer's calendar on the card sits beside its Back row), as the close button is recognised today. A form's tap on a
message that is not the open card or field prompt of the tapper's conversation is answered `form.expired` and that
message's keyboard is removed. That covers a restart, `chat-idle-ttl`,
and a conversation another command replaced. Like the close button, it never folds: it starts nothing and shows no
`/help`. In a group, a tap on another member's live card still gets `conversation.notYours`.

### `Response.start`

- `Response.start(String command, Map<String, String> answers)` opens a command, as typed, in place of the chat's or
  member's conversation, with the answers given by name (a path for a form's field).
- It runs after the response's other steps, through the command path, so auth and guards apply as for a typed command.
  It is a routed command as `TextRouter`'s are: its step never ends the chat's stream.
- A command the bot does not have starts nothing, with a WARN. A name the matched method does not take is dropped, with
  a WARN.
- Only a bare handler's response carries it out (a `TextHandler`, `PhotoHandler`, `DocumentHandler`,
  `ContactHandler`, `UpdateHandler` or `BotMembershipHandler`), as the vision's "from a handler" says. In a command's or
  action's response, a `ScreenParameterRenderer`'s or an `ErrorHandler`'s, it is dropped, with a WARN: a command's
  response runs after its conversation closed, and opening a form again after Save is no stage 1 need.

### Labels

New in the en, uk and ru bundles: `form.selected`, `form.other`, `form.none`, `form.edit`, `form.save`, `form.cancel`,
`form.missing`, `form.expired`, `form.back`, `form.date`, `form.dateWithYear`. `form.next` and `form.close` come with
their stages.

### Risks

- **`MethodCommand.process` drops committed answers that no template matches.** Starting values are committed answers,
  so a card must still match its method's template once they are written.
- **One edit per change.** A tap on a card in a busy chat edits it once per tap. #181, the latest edit winning, keeps
  them in order later.
- **The private group conversation.** A card opened from an ephemeral message is edited as that member's copy, as
  `EphemeralSends` edits one today.
