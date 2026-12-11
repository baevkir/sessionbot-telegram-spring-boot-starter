# Parameter Records Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A method parameter whose type is a record (without `@Parameter`, not a `@CallbackAction`) is expanded into one answer parameter per component, asked, checked and converted exactly as `@Parameter`s are, and built through the canonical constructor.

**Architecture:** `ParameterDescriptor` learns to describe a record component and to carry a `ParameterRecord` (the record type, its component descriptors, its canonical constructor). `AnswerParameters` is the one place that turns a method's parameters into its answer parameters (each `@Parameter`, each record's components, in declaration order); every place that walks or counts `@Parameter`s today walks or counts answer parameters instead. `RecordChecks` adds the record-only startup checks.

**Tech Stack:** Java 25, Spring Boot 4.2 (`MergedAnnotation`, `ReflectionUtils`), Lombok, Jackson, Reactor, JUnit 5, AssertJ, StepVerifier, Maven.

**Spec:** `docs/superpowers/specs/2026-12-11-parameter-records-design.md`

## Global Constraints

- Starts after the fix "a `@CommandMethod` asks its missing answers in the template's order" is on `master` (`CommandsDispatcher.unanswered`): rebase `feature/record-parameters` onto `origin/master` first.
- `mvn -B clean verify` passes; the compiler fails on any warning (deprecations included).
- No one-letter identifiers except a classic `for` loop index; members ordered public first, private helpers near what they serve, nested types last.
- Javadoc and comments one or two sentences: what it is, or why when the code cannot show it.
- An existing bot behaves exactly as before: only an unannotated, non-`@CallbackAction` record parameter (an invocation error today) changes meaning.
- Commits: `feat: …` / `docs: …`, no attribution trailers; never stage `target/`, `.idea/`, `.DS_Store`.

## Review Focus

1. A record that declares an explicit (non-compact) canonical constructor: `@Parameter` on its components is still read (Task 1 test `aComponentAnnotationSurvivesAnExplicitConstructor`).
2. A record that is not public (a private nested record): it is still built (Task 1 test `aPrivateRecordIsBuilt`).
3. An optional component skipped with the skip button: the record gets `null` there and the command runs (Task 2 test `aSkippedOptionalComponentIsNull`).
4. A typed answer that does not convert to a component's type: that component alone is asked again with `param.invalid` (Task 2 test `anUnconvertibleComponentIsAskedAgain`).
5. A record parameter that carries `@Parameter` (a value type with a `String` `@JsonCreator`): still one answer, not expanded (Task 1 test `anAnnotatedRecordStaysOneAnswer`).

---

### Task 1: Describe parameter records and expand answer parameters

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/annotation/Parameter.java` (`@Target({ElementType.PARAMETER, ElementType.RECORD_COMPONENT})`)
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/ParameterRecord.java`
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/AnswerParameters.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/ParameterDescriptor.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/MethodDescriptor.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/ParameterDescriptorTest.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/AnswerParametersTest.java` (new)

**Interfaces:**
- Produces:
  - `record ParameterRecord(Class<?> type, List<ParameterDescriptor> components, Constructor<?> constructor)` with
    `static boolean isParameterRecord(java.lang.reflect.Parameter parameter)` (a record type, no `@Parameter`, no
    `@CallbackAction` on the type), `static ParameterRecord of(Class<?> type)` (components in declaration order,
    constructor made accessible) and `Object construct(List<Object> values)` (rethrows the constructor's own
    exception, unwrapped from `InvocationTargetException`; a canonical constructor cannot declare checked ones).
  - `ParameterDescriptor`: field `ParameterRecord parameterRecord` (`getParameterRecord()`, `null` unless the
    parameter is a parameter record; such a descriptor is not `annotated`); `handleParameter` sets it;
    `static ParameterDescriptor ofComponent(RecordComponent component)`: annotated, name and display name defaulting
    to the component's name, the component's type; an unannotated component reads as `@Parameter` with every
    default (`MergedAnnotation.of(Parameter.class).synthesize()`), through the same code `handleParameter` uses.
  - `final class AnswerParameters`: `static List<ParameterDescriptor> of(List<ParameterDescriptor> parameters)`
    (each annotated one, each record's components, in order; injected ones dropped),
    `static List<ParameterDescriptor> of(Method method)`, `static int count(Method method)`.
  - `MethodDescriptor.getAnswerParameters()` = `AnswerParameters.of(parameters)`.

- [ ] **Step 0: Rebase** `git rebase origin/master` (after `git fetch`); confirm `CommandsDispatcher` has `unanswered`.
- [ ] **Step 1: Failing tests.** In `ParameterDescriptorTest` (fixture records as nested types of the test):
  - `aComponentWithoutAnnotationIsARequiredAnswerNamedAfterIt`: `record Plain(String title)` → `ofComponent`: `isAnnotated()` true, `getName()` and `getDisplayName()` `"title"`, `isRequired()` true, `getRenderer()` `"defaultParameterRenderer"`, `getParameterType()` `String.class`.
  - `aComponentAnnotationIsRead`: `record Annotated(@Parameter(value = "who", displayName = "Assignee", required = false, rendering = @Rendering(options = @RenderingOption("me"), onlyOptions = true)) String assignee)` → name `"who"`, display name `"Assignee"`, not required, `isOnlyOptions()` true, one option `me`.
  - `aComponentAnnotationSurvivesAnExplicitConstructor`: a record with an explicit non-compact canonical constructor and `@Parameter("code")` on its component → name `"code"`.
  In `AnswerParametersTest` (methods on a nested fixture class, records nested):
  - `recordsAreExpandedInDeclarationOrder`: `run(@Parameter("first") String first, Pair pair, User from, @Parameter("last") String last)` with `record Pair(String left, String right)` → names `first, left, right, last`; `count` 4.
  - `anAnnotatedRecordStaysOneAnswer`: `run(@Parameter("point") Point point)` → names `point`, its descriptor has no `parameterRecord`.
  - `anActionRecordIsNotExpanded`: `run(OpenBoard action)` (fixture `@CallbackAction`) → no answer parameters.
  - `aPrivateRecordIsBuilt`: `ParameterRecord.of(Hidden.class).construct(List.of("x"))` on a `private record Hidden(String value)` → `new Hidden("x")`.
  - `aConstructorExceptionIsRethrownUnwrapped`: a compact constructor throwing `IllegalArgumentException("blank")` → `construct` throws that `IllegalArgumentException` with message `blank`.
- [ ] **Step 2: Run** `mvn -q -B test -Dtest='ParameterDescriptorTest,AnswerParametersTest'` — Expected: compilation fails (`ofComponent`, `AnswerParameters`, `ParameterRecord` missing).
- [ ] **Step 3: Implement** the Produces block above.
- [ ] **Step 4: Run** the same command — Expected: PASS; then `mvn -q -B test` — Expected: PASS (nothing uses answer parameters yet).
- [ ] **Step 5: Commit** `feat: a record parameter describes its components as answer parameters`.

### Task 2: Bind, ask and build records in every kind of method

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/MethodMatcher.java` (`generated`: placeholders for `AnswerParameters`)
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/CommandsDispatcher.java` (`unanswered`, `rejectedAnswer`, the record branch of `invoke`)
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/TemplateChecks.java`, `ParameterOptions.java` (walk `getAnswerParameters()`)
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/HandlerMethods.java`, `MethodCommand.java`, `ActionCommand.java`, `OnCommandChecks.java` (count and name answer parameters through `AnswerParameters`)
- Modify (fixtures): `src/test/java/io/github/baevkir/sessionbot/fixtures/OrderCommand.java`, `TrainingCommands.java`, `BoardActions.java`; Create: `src/test/java/io/github/baevkir/sessionbot/fixtures/MoveList.java`
- Test: `TelegramUpdateHandlerTest`, `CommandsDispatcherTest`, `MethodCommandTest`, `ActionCommandTest`

**Interfaces:**
- Consumes: Task 1's `AnswerParameters`, `MethodDescriptor.getAnswerParameters()`, `ParameterDescriptor.getParameterRecord()`, `ParameterRecord.construct`.
- Produces (fixtures):
  - `OrderCommand`: `public record Delivery(String street, @Parameter(required = false) Long house)`, its compact constructor throwing `IllegalArgumentException("house must be positive")` when `house` is not null and ≤ 0; `@CommandMethod(arguments = "deliver&{street}&{house}") deliver(Delivery delivery, String chatId)` replying `deliver:<street>/<house>`.
  - `TrainingCommands`: `public record Plan(String code, Long weeks)`; `@OnCommand(value = "plan", description = "Plan") plan(Plan plan)` replying `plan:<code>/<weeks>`.
  - `MoveList`: `@CallbackAction("mv") public record MoveList(long listId)`; `BoardActions`: `public record Target(String board)`, `@OnCallback move(MoveList action, Target target)` replying `move:<listId>:<board>`.

- [ ] **Step 1: Failing tests.**
  - `TelegramUpdateHandlerTest.aRecordsComponentsAreAskedInTurn`: `/order?deliver`, `Main`, `12` → texts: one containing `'street'`, one containing `'house'`, then `deliver:Main/12`.
  - `TelegramUpdateHandlerTest.anUnconvertibleComponentIsAskedAgain`: `/order?deliver&Main`, `abc`, `12` → a text containing `Please enter a valid value for the field 'house'`, then `deliver:Main/12`.
  - `TelegramUpdateHandlerTest.aSkippedOptionalComponentIsNull`: `/order?deliver&Main`, then a tap with data `CommandBuilder.create().skipAnswer(2).build()` → last text `deliver:Main/null`.
  - `CommandsDispatcherTest.aRecordsConstructorFailureIsTheCommandsError`: invoke with answers `deliver, Main, 0` → `getInvocationError()` is a `BotCommandException` whose cause is an `IllegalArgumentException` with message `house must be positive`.
  - `MethodCommandTest.aRecordIsAskedAndBuilt`: `/plan` → prompt (state `progress`); reply `push` → prompt; reply `4` → `plan:push/4`.
  - `MethodCommandTest.aTypedRecordRunsAtOnce`: `/plan?push&4` → `plan:push/4` (typed text after a space is one answer, so two answers take the `?` form).
  - `ActionCommandTest.aRecordIsAskedAfterTheComponents`: tap `/mv?7` → prompt, no call; reply `Archive` → `move:7:Archive`.
  - `ActionCommandTest.answersBeyondComponentsAndRecordAreStale`: tap `/mv?7&Archive&extra` → the stale toast, no call.
- [ ] **Step 2: Run** `mvn -q -B test -Dtest='TelegramUpdateHandlerTest,CommandsDispatcherTest,MethodCommandTest,ActionCommandTest'` — Expected: the new tests fail ("Cannot resolve parameter 'delivery'", and alike).
- [ ] **Step 3: Implement.** Replace each walk of `getParameters()` filtered by `isAnnotated` with `getAnswerParameters()`, and each count of `@Parameter`-annotated `java.lang.reflect.Parameter`s with `AnswerParameters.count(method)` (`OnCommandChecks.checkParameterNames` compares `ParameterDescriptor.getName()` of `AnswerParameters.of(method)`). In `invoke`, a parameter with a `parameterRecord` gets `parameterRecord.construct(values)`, the values being `getArgument(answers, methodDescriptor, component).orElse(null)` per component; its exception reaches the existing `catch (Throwable)`.
- [ ] **Step 4: Run** the Step 2 command — Expected: PASS; then `mvn -q -B test` — Expected: PASS.
- [ ] **Step 5: Commit** `feat: a record parameter's components are asked, bound and built`.

### Task 3: Startup checks for parameter records

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/RecordChecks.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/CommandsDispatcher.java` (the private constructor runs `RecordChecks.check(commandId, method)` for every `methodMatcher.getMethods()` and the fallback, so `@BotCommand`, `@OnCommand` and `@OnCallback` are all covered, offline too)
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/RecordChecksTest.java` (new), `TemplateChecksTest`, `OnCommandChecksTest`, `CommandFallbackTest`

**Interfaces:**
- Consumes: `MethodDescriptor.getParameters()` / `getAnswerParameters()`, `ParameterDescriptor.getParameterRecord()`.
- Produces: `final class RecordChecks` with `static void check(String commandId, MethodDescriptor method)`, failing with an `IllegalStateException` worded as `TemplateChecks.misconfigured` (`Command '<id>', method <name>: …`).

- [ ] **Step 1: Failing tests** (each `assertThatThrownBy(...).isInstanceOf(IllegalStateException.class).hasMessageContainingAll(...)` with the fragments given, on a `@BotCommand` fixture built through `new CommandsDispatcher(command, context)`):
  - `RecordChecksTest.aComponentNameTakenTwiceFails`: `@Parameter("street") String street` beside `Delivery` → `"street"`.
  - `RecordChecksTest.anOptionalPrimitiveComponentFails`: `record Count(@Parameter(required = false) int count)` → `"count"`, `"primitive"`.
  - `RecordChecksTest.aGenericRecordFails`: `record Box<T>(T value)` → `"Box"`, `"generic"`.
  - `RecordChecksTest.anInjectedTypeComponentFails`: `record Note(String text, User from)` → `"from"`, `"User"`.
  - `RecordChecksTest.twoRecordsWithDistinctNamesPass`: two records with no shared names → no exception.
  - `TemplateChecksTest.aComponentWithoutAPlaceholderFails`: template `buy&{street}` with `Delivery` → `"house"`.
  - `OnCommandChecksTest.aRecordCountsItsComponents`: `plan(Plan plan)` and `plan(@Parameter("a") String a, @Parameter("b") String b)` → `"2 @Parameter(s)"`-style message of the existing count check.
  - `CommandFallbackTest.aFallbackTakingARecordFails`: a `@CommandFallback` taking `Delivery` → `"@CommandFallback"`.
  - `RecordChecksTest.aComponentsOptionsMistakeFails`: `record Pick(@Parameter(rendering = @Rendering(onlyOptions = true)) String choice)` → `"'choice'"`, `"accepts only options but has none"` (the `ParameterOptions` check, reached through Task 2).
- [ ] **Step 2: Run** `mvn -q -B test -Dtest='RecordChecksTest,TemplateChecksTest,OnCommandChecksTest,CommandFallbackTest'` — Expected: the name-taken-twice, optional-primitive, generic and injected-type cases fail (no exception); the others pass already through Task 2 — if one does not, fix it here.
- [ ] **Step 3: Implement** `RecordChecks.check`: names among answer parameters taken twice where one is a record component; a primitive component that is not required; a record type with type parameters; a component of type `UpdateWrapper`, `Update`, `User`, `DynamicParameters` or `CommandContext`.
- [ ] **Step 4: Run** the Step 2 command — Expected: PASS; then `mvn -q -B test` — Expected: PASS.
- [ ] **Step 5: Commit** `feat: a misdeclared parameter record fails startup`.

### Task 4: Documentation

**Files:**
- Modify: `README.md` (the parameters section: a "Parameter records" part with the spec's example, the defaults of an unannotated component, the constructor's exception going to the `ErrorHandler`s; a note that reordering the `@Parameter`s or record components of an `@OnCommand` or `@OnCallback` reorders the positions its answers travel in)
- Modify: `CHANGELOG.md` (0.9.0 "Added": parameter records, one entry naming the startup checks)
- Modify: `CLAUDE.md` (the "Command dispatch & argument matching" section: `ParameterRecord`, `AnswerParameters`, `RecordChecks`)

- [ ] **Step 1: Write** the three changes.
- [ ] **Step 2: Run** `mvn -B clean verify` — Expected: `BUILD SUCCESS`, 0 failures.
- [ ] **Step 3: Commit** `docs: parameter records in the README, CHANGELOG and CLAUDE.md`.
- [ ] **Step 4: Report** the changes and the test count to the owner and wait for the go-ahead before the review; the PR comes after the review.
