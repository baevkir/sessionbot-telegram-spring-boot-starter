# Callback Actions Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A button carries a typed action (a record annotated `@CallbackAction("key")`), handled by an `@OnCallback` method on any bean, dispatched as a hidden command, so the compiler checks a button against its handler.

**Architecture:** `ActionType` (internal) encodes a record into the existing wire format (`/key?component&component`) with fixed rules and decodes it back. Each `@OnCallback` method becomes an `ActionCommand`, a `DispatcherBotCommand` over a `CommandsDispatcher` built for one method, so a tap folds, authorizes, runs guards and asks `@Parameter`s exactly as a command tap does; `ActionCommand` only adds the stale check. `ActionHandlers` finds the methods after the singletons exist (as `@EventListener` methods are found) and registers them in `CommandsFactory`; the bot's long-polling registration moves to a `SmartLifecycle` that starts after that.

**Tech Stack:** Java 25, Spring Boot 4.1 (`SmartInitializingSingleton`, `SmartLifecycle`, `MethodIntrospector`), Reactor, telegrambots 10, JUnit 5, AssertJ, Mockito, `ApplicationContextRunner`.

**Spec:** `docs/superpowers/specs/2026-12-04-screens-design.md` — "Part 2. Actions (#47)" only. `Screen` and `Response` return types belong to Part 3.

## Global Constraints

- Additive and backward compatible: existing public APIs keep their signatures; existing commands, hidden commands and buttons already in chats behave as before. An app that declares its own `TelegramBotsLongPollingApplication` bean still registers the bot itself, as today.
- Components: `String`, `boolean`, `int`, `long`, `BigDecimal`, `UUID`, `LocalDate`, their boxes, and enums. The library encodes them itself, not through Jackson: ISO for dates, `name()` for enums, `toPlainString()` for decimals, `Boolean.toString` / `Integer.toString` / `Long.toString` / `UUID.toString`. A `null` component is the existing marker `null` (`CommandConstants.NULL_ANSWER`).
- A key must not be empty, hold whitespace or any of `/ @ ? & # : %`, equal `help`, or equal another command's or action's key. Startup failures name the record and the method.
- Callback data is at most 64 bytes (`CommandConstants.MAX_CALLBACK_BYTES`).
- Stale tap: toast label `action.stale` = "This button is out of date" (en), "Ця кнопка застаріла" (uk), "Эта кнопка устарела" (ru); no handler runs.
- Owner's Java rules: members public-first, nested types last; no one-letter identifiers (lambdas included, `i`/`j` loop indices excepted); short javadoc; SLF4J without `ex.getMessage()` next to `ex`; `getFirst()`/`getLast()`.
- Run Maven with `clean`. Commits carry no AI attribution; never stage `target/`, `.idea/`, `.DS_Store`.

## Decisions this plan makes (the spec leaves them to the implementer)

- **String components** are written as is, except `""`, `"null"` and a value starting with `~`, which get a leading `~` (`""` → `~`, `"null"` → `~null`, `"~x"` → `~~x`). Decoding: `null` is the null marker, a leading `~` is dropped, anything else is the value. No component is ever empty on the wire, so `split("&")` keeps every position.
- **A record constructor that throws** on decoded values (e.g. `requireNonNull` on a component appended later) makes the tap stale, logged at DEBUG.
- **A stale action typed as text** (`/sb abc`, no callback query) gets no reply, only a DEBUG log, as Part 3 does for a toast without a tap.
- **Actions are not in `CommandsFactory.getCommands()`**, so `/help`, `CommandMenus` and `CommandMenuService` never see them; `getCommand(key)` finds them.
- **Bot registration** moves into a nested configuration `@ConditionalOnMissingBean(TelegramBotsLongPollingApplication.class)` holding both the application bean (created without registering) and a `BotRegistration` `SmartLifecycle` that registers the bot on `start()`. An app's own application bean disables both, as the single bean method did.

## Review Focus

- A `String` component holding `& ? # %`, starting with `~`, equal to `""` or `"null"`, or `null`, in any position (first, middle, last) — round-trips. Task 1 `stringComponentsRoundTrip`.
- A button built before a component was appended, on a handler that also asks a `@Parameter`: the typed reply goes to the `@Parameter`, the appended component is `null`. Task 2 `anAppendedComponentIsNullAndTheReplyGoesToTheParameter`.
- A record whose constructor rejects the decoded values: a stale toast, not an error reply. Task 1 `aConstructorThatRejectsTheValuesIsStale`, Task 2 `aRejectedRecordIsStale`.
- A handler bean behind a CGLIB proxy (`@Transactional`): found at startup and invoked through the proxy. Task 3 `aProxiedHandlerIsFoundAndRunsItsAdvice`.
- `permitCommands` naming an action key lets the tap skip a denying `AuthInterceptor`. Task 3 `permitCommandsTakeAnActionKey`.

---

### Task 1: The action wire format

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/annotation/CallbackAction.java`
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/ActionType.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/CommandBuilder.java` (new static `action`)
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/ActionTypeTest.java`, `src/test/java/io/github/baevkir/sessionbot/CommandBuilderTest.java`

**Interfaces:**
- Produces:
  - `@CallbackAction(String value)`: `@Target(TYPE) @Retention(RUNTIME) @Documented`; javadoc: the key of a record a button carries; components are positional, so dropping or reordering one needs a new key.
  - `public final class ActionType` (internal):
    - `static ActionType of(Class<?> type)` — cached per class (`ClassValue`); `IllegalArgumentException` naming the type when it is not a record, has no `@CallbackAction`, has an invalid key (`checkKey`), or has a component of an unsupported type (naming the component and its type).
    - `static void checkKey(String key, Class<?> type)` (package-private) — the key rule from Global Constraints except `help` and uniqueness, which `CommandsFactory` checks.
    - `String key()`, `Class<?> type()`, `int componentCount()`
    - `List<String> encode(Object action)` — the components in declaration order, in their wire form before `WireFormat` escaping; `IllegalArgumentException` when `action` is not of this type.
    - `Optional<Object> decode(List<String> answers)` — reads the first `componentCount()` answers (decoded by `MessageDescriptor` already); a missing answer is `null` for a reference component. Empty when a primitive component is missing or `null`, a component does not decode, or the constructor throws.
    - `String callbackData(Object action)` — `/key?…` exactly as `CommandBuilder.action(action).build()`, but `IllegalArgumentException` naming the record when over 64 bytes (no WARN).
  - `public static CommandBuilder action(Object action)` on `CommandBuilder` — a builder seeded with the key and the encoded components; `build()` keeps today's 64-byte warning.

- [ ] **Step 1: Write the failing tests.** Test records nested in `ActionTypeTest`: `@CallbackAction("sb") record OpenBoard(long listId)`, `@CallbackAction("all") record Everything(String text, boolean flag, int count, long id, BigDecimal amount, UUID uuid, LocalDate day, Mode mode, Integer boxedCount, Long boxedId, Boolean boxedFlag)`, `enum Mode { BUY, SELL }`, `@CallbackAction("n") record Note(String text, long id)`, `@CallbackAction("t") record Tail(long id, String text)`, `@CallbackAction("se") record SearchList(long listId, String query)`, `@CallbackAction("v") record Validated(String name)` with `Objects.requireNonNull(name)` in its compact constructor, `@CallbackAction("x") record Unsupported(Instant at)`, `@CallbackAction("x") static class NotARecord`, `record NoAnnotation(long id)`, `@CallbackAction("lt") record LongText(String text)`. Helper `wire(action)` = `MessageDescriptor.parse(ActionType.of(action.getClass()).callbackData(action)).getAnswers()`.

```java
assertThat(ActionType.of(OpenBoard.class).callbackData(new OpenBoard(42))).isEqualTo("/sb?42");     // anActionIsAHiddenCommand
assertThat(CommandBuilder.action(new OpenBoard(42)).build()).isEqualTo("/sb?42");                   // (CommandBuilderTest.actionSeedsTheBuilder)
var everything = new Everything("a&b?c#d%e", true, -3, 1L << 40, new BigDecimal("1E+3"), UUID.randomUUID(),
    LocalDate.of(2026, 12, 5), Mode.SELL, null, null, null);
assertThat(ActionType.of(Everything.class).decode(wire(everything))).contains(everything);       // everyTypeRoundTrips
assertThat(ActionType.of(Everything.class).encode(everything).get(4)).isEqualTo("1000");          // decimalsArePlain
// stringComponentsRoundTrip: for text in ["", "null", "~", "~x", null, "a&b"]: Note(text, 1) and Tail(1, text) decode to themselves
assertThat(ActionType.of(SearchList.class).decode(List.of("7"))).contains(new SearchList(7, null)); // anAppendedComponentIsNull
assertThat(ActionType.of(OpenBoard.class).decode(List.of())).isEmpty();                            // aMissingPrimitiveIsStale
assertThat(ActionType.of(OpenBoard.class).decode(List.of("null"))).isEmpty();
assertThat(ActionType.of(OpenBoard.class).decode(List.of("abc"))).isEmpty();                       // anUndecodableComponentIsStale
// a renamed enum constant ("HOLD") and a boolean "yes" make Everything's decode empty
assertThat(ActionType.of(OpenBoard.class).decode(List.of("42", "extra"))).contains(new OpenBoard(42)); // decodeReadsOnlyTheComponents
assertThat(ActionType.of(Validated.class).decode(List.of())).isEmpty();                            // aConstructorThatRejectsTheValuesIsStale
// invalidKeysFail: checkKey(key, OpenBoard.class) throws IllegalArgumentException containing "OpenBoard"
//   for "", " sb", "s b", "s/b", "s@b", "s?b", "s&b", "s#b", "s:b", "s%b"; "sb" passes
// ofNamesWhatIsWrong: of(Unsupported.class) → message contains "Unsupported", "at", "Instant";
//   of(NotARecord.class) → contains "record"; of(NoAnnotation.class) → contains "@CallbackAction"
// tooLongFailsWhenBuilt: callbackData(new LongText("x".repeat(70))) throws, message contains "LongText" and "64";
//   CommandBuilder.action(new LongText("x".repeat(70))).build() returns the string
// encodeChecksTheType: ActionType.of(OpenBoard.class).encode(new Note("a", 1)) throws IllegalArgumentException
```

- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='ActionTypeTest,CommandBuilderTest'` — Expected: FAIL (compilation: `ActionType`, `CallbackAction`, `CommandBuilder.action` do not exist).
- [ ] **Step 3: Implement** `CallbackAction`, `ActionType` and `CommandBuilder.action`. Record access through `RecordComponent.getAccessor()` and the canonical constructor, both made accessible (`ReflectionUtils.makeAccessible`), since app records may be package-private. One small codec per component type (a private record or enum inside `ActionType`, nested types last).
- [ ] **Step 4: Run** `mvn -B -q clean test` — Expected: PASS.
- [ ] **Step 5: Commit** `feat: typed callback actions, their wire format (#47)`.

### Task 2: Dispatching a tap

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/annotation/OnCallback.java`
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/ActionCommand.java`
- Modify: `internal/CommandsDispatcher.java`, `internal/MethodMatcher.java`, `internal/DispatcherBotCommand.java`, `internal/ConversationState.java`, `internal/CommandsFactory.java`, `i18n/BotLabels.java`, `src/main/resources/sessionbot-labels.properties`, `sessionbot-labels_uk.properties`, `sessionbot-labels_ru.properties`
- Create (test fixtures): `src/test/java/io/github/baevkir/sessionbot/fixtures/BoardActions.java` and public records `OpenBoard` (`"sb"`, `long listId`), `RenameList` (`"rn"`, `long listId`), `SearchList` (`"se"`, `long listId, String query`), `NamedList` (`"nl"`, `String name`, `Objects.requireNonNull(name)` in its compact constructor) in the same package
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/ActionCommandTest.java`, `CommandsFactoryTest`, `ConversationStateTest`, `i18n/BotLabelsTest`

**Interfaces:**
- Consumes: Task 1's `ActionType` (`of`, `key`, `type`, `componentCount`, `decode`).
- Produces:
  - `@OnCallback`: `@Target(METHOD) @Retention(RUNTIME) @Documented`.
  - `public class ActionCommand extends DispatcherBotCommand`:
    - `ActionCommand(Object bean, Method method, ActionType action, ApplicationContext applicationContext)` — `method` is the user-class method (its annotations and parameters); the invocation goes through `AopUtils.selectInvocableMethod(method, bean.getClass())` on `bean`.
    - `ActionType getAction()`; `String origin()` → e.g. `"OpenBoard (handled by BoardActions.open)"`, for startup messages.
    - `process(ConversationState)`: stale when the tap's own answers (`conversation.getCommandUpdate().getAnswers()`) number more than components + `@Parameter`s, or `action.decode(them)` is empty. Stale: `conversation.close()`, and an `AnswerCallbackQuery` with `labels.staleAction(conversation)` for the tap's callback query, or nothing (DEBUG) when the update has none. Otherwise `conversation.fillAnswers(action.componentCount(), NULL_ANSWER)`, then `super.process`.
    - `hidden()` is true, the description empty; `@Guarded` on the bean's class applies (the superclass resolves it).
  - `DispatcherBotCommand(Object handler, CommandsDispatcher dispatcher, ApplicationContext applicationContext)` — protected; the public constructor delegates to it.
  - `static CommandsDispatcher forAction(Object bean, Method method, ActionType action, ApplicationContext applicationContext)` — command id = key, empty description, hidden; `invoke` binds the parameter whose type is `action.type()` to `action.decode(context.getAnswers())`.
  - `static MethodMatcher forAction(Object bean, Method method, int componentCount)` — one `MethodDescriptor`: template = `componentCount` × `"{}"` then `"{name}"` per `@Parameter` in declaration order; placeholder index of the i-th `@Parameter` = `componentCount + i`; `arguments` = the template joined with `&` (`""` when empty).
  - `ConversationState fillAnswers(int count, String filler)` — appends `filler` to the committed answers (before any pending ones) until there are `count`.
  - `CommandsFactory.registerActions(Collection<ActionCommand> actions)` — fails with `IllegalStateException` starting with `action.origin()` when the key is `help`, or is taken by a command (`"… the key 'sb' is taken by the command /sb"`) or another action (naming its `origin()`). Actions stay out of `getCommands()`.
  - `BotLabels.staleAction(CommandContext ctx)` → label `action.stale`.

- [ ] **Step 1: Write the failing tests.** Fixture `BoardActions` (a plain class; tests register it as a bean):

```java
@OnCallback public Mono<SendMessage> open(OpenBoard action, User from, String chatId)        // text "open:<listId>:<from.userName>"
@OnCallback public SendMessage rename(RenameList action, @Parameter("name") String name)       // "rename:<listId>:<name>"
@OnCallback public SendMessage search(SearchList action, @Parameter("note") String note)       // "search:<listId>:<query>:<note>"
@OnCallback public SendMessage named(NamedList action)                                          // "named:<name>"
```

`ActionCommandTest` builds an `AnnotationConfigApplicationContext` from `FixtureCommandConfig` plus `BoardActions`, and `ActionCommand`s over `BoardActions` methods:
  - `aTapRunsTheHandlerWithTheDecodedAction`: `buttonCommandWrapper("/sb?42")` → one `SendMessage` `"open:42:tester"`; the conversation is closed.
  - `aParameterIsAskedAfterTheComponents`: `/rn?7` → a prompt, state `progress`; after `addUpdate(wrap(messageUpdate(2, CHAT_ID, 101, "Groceries")))` → `"rename:7:Groceries"`.
  - `answersBeyondTheComponentsGoToTheParameters`: `/rn?7&Groceries` → `"rename:7:Groceries"` at once.
  - `anAppendedComponentIsNullAndTheReplyGoesToTheParameter`: `/se?7` → a prompt; reply `"milk"` → `"search:7:null:milk"`.
  - `aMissingPrimitiveIsStale` (`/sb`), `anUndecodableComponentIsStale` (`/sb?abc`), `extraAnswersWithoutParametersAreStale` (`/sb?42&1`), `aRejectedRecordIsStale` (`/nl`): each emits exactly one `AnswerCallbackQuery` with callback id `"cb-1"` and text `"This button is out of date"`, the conversation is closed and the handler is not called.
  - `aTypedStaleActionAnswersNothing`: `commandWrapper("/sb?abc")` → completes empty; closed.
  - `aProxiedHandlerRunsItsAdvice`: `BoardActions` behind a CGLIB `ProxyFactory` with a counting advice → `"open:42:tester"`, one advice call.
  - `anActionIsHidden`: `hidden()` true, `getDescription(null)` empty, `getCommandIdentifier()` `"sb"`.
  - `aGuardOnTheBeanClassApplies`: an `ActionCommand` over a `@Guarded(AllowGuard.class)` handler class (nested in the test, with `AllowGuard` registered in the context) has that guard in `guards()`.
- `ConversationStateTest.fillAnswersPadsTheCommittedAnswers`: `contextFor("/x?a").fillAnswers(3, "null").getAnswers()` is `["a", "null", "null"]`; `fillAnswers(1, "null")` changes nothing.
- `CommandsFactoryTest`: `anActionIsFoundButNotListed`; `anActionClashingWithACommandFails`, `…WithHelpFails`, `…WithAnotherActionFails` (each message contains the action's `origin()`).
- `BotLabelsTest`: `staleAction` in en, uk, ru as in Global Constraints.
- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='ActionCommandTest,CommandsFactoryTest,ConversationStateTest,BotLabelsTest'` — Expected: FAIL (compilation).
- [ ] **Step 3: Implement** in the order of the Interfaces block; existing `CommandsDispatcher(Object, ApplicationContext)` and `MethodMatcher.create` keep their behaviour (the existing suite proves it).
- [ ] **Step 4: Run** `mvn -B -q clean test` — Expected: PASS.
- [ ] **Step 5: Commit** `feat: an @OnCallback method handles a tap on its action (#47)`.

### Task 3: Finding handlers at startup

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/ActionHandlers.java`, `src/main/java/io/github/baevkir/sessionbot/internal/BotRegistration.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotAutoConfiguration.java`
- Docs: `README.md` (a `## Buttons with typed actions` section after `### The conversation: CommandContext`), `CHANGELOG.md` (0.4.0, Added), `CLAUDE.md` (one paragraph under "Command dispatch")
- Test: `src/test/java/io/github/baevkir/sessionbot/autoconfigure/ActionHandlersTest.java`, `src/test/java/io/github/baevkir/sessionbot/internal/BotRegistrationTest.java`

**Interfaces:**
- Consumes: Task 2's `ActionCommand`, `CommandsFactory.registerActions`; Task 1's `ActionType.of`.
- Produces:
  - `public class ActionHandlers implements SmartInitializingSingleton` — `ActionHandlers(ApplicationContext applicationContext, CommandsFactory commandsFactory)`. In `afterSingletonsInstantiated`, over the bean factory (`ConfigurableListableBeanFactory`) the way `EventListenerMethodProcessor` does: every bean name except scoped targets, its type from `AutoProxyUtils.determineTargetClass`, skipped unless `AnnotationUtils.isCandidateClass(type, OnCallback.class)`, methods from `MethodIntrospector.selectMethods` with `AnnotatedElementUtils.findMergedAnnotation(method, OnCallback.class)`. Per method, failing with `IllegalStateException` naming `Type.method`: not exactly one parameter whose type carries `@CallbackAction`; `ActionType.of` failing (its message kept, the exception as cause); a second method for the same record (naming both). Then one `registerActions` call.
  - `public class BotRegistration implements SmartLifecycle` — `BotRegistration(TelegramBotsLongPollingApplication application, String token, LongPollingUpdateConsumer bot)`; `start()` calls `registerBot(token, bot)` (a `TelegramApiException` becomes `IllegalStateException`); `stop()` only marks it stopped (the application's `close` unregisters); `isRunning()`.
  - `SessionBotAutoConfiguration`: bean `actionHandlers`; the `telegramBotsApplication` bean moves into a nested `@Configuration(proxyBeanMethods = false) @ConditionalOnMissingBean(TelegramBotsLongPollingApplication.class)` class, created without registering, next to a `botRegistration` bean.

- [ ] **Step 1: Write the failing tests.** `ActionHandlersTest` uses the existing `activeRunner` setup (token, mocked `TelegramClient` and `TelegramBotsLongPollingApplication`) plus user beans:
  - `registersAHandlerAsAHiddenCommand`: with `BoardActions` → `getCommand("sb")` is an `ActionCommand`; no `getCommands()` entry has identifier `"sb"`.
  - `aProxiedHandlerIsFoundAndRunsItsAdvice`: `BoardActions` registered as a CGLIB proxy with a counting advice → `getCommand("sb").process(contextFor tap "/sb?42")` emits `"open:42:tester"`; one advice call.
  - `permitCommandsTakeAnActionKey`: `sessionbot.telegram.permit-commands=sb` and a deny-all `AuthInterceptor` bean → the context's `TelegramUpdateHandler.handleUpdates(Flux.just(buttonCommandWrapper("/sb?42")))` emits `"open:42:tester"`.
  - Startup failures, each `assertThat(context).hasFailed()` and the root cause's message containing what follows: two methods for `OpenBoard` (both method names); a method without an action (`"exactly one"` and the method); a method with two actions; an action keyed `sb` beside a `@BotCommand("sb")` (`"/sb"`); a key `help`; a key `"s b"` (the record and the method); a component of type `Instant` (`"Instant"` and the method).
  - `withoutATokenNothingIsChecked`: the plain `runner` with the invalid-key handler bean → `hasNotFailed()`.
  - `theAppsOwnPollingApplicationIsLeftAlone`: `activeRunner` → `doesNotHaveBean(BotRegistration.class)`.
- `BotRegistrationTest`: `startRegistersTheBot` (mock application: `registerBot("token", bot)` called once, `isRunning()` true); `aRefusedRegistrationFailsStartup` (`registerBot` throws `TelegramApiException` → `start()` throws `IllegalStateException`).
- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='ActionHandlersTest,BotRegistrationTest'` — Expected: FAIL (compilation).
- [ ] **Step 3: Implement** `ActionHandlers`, `BotRegistration` and the auto-configuration changes.
- [ ] **Step 4: Run** `mvn -B -q clean test` — Expected: PASS.
- [ ] **Step 5: Docs.** README `## Buttons with typed actions`: the spec's `OpenBoard` / `BoardActions` example; a button built with `CommandBuilder.action(new OpenBoard(42)).build()` as callback data; supported component types; a handler takes what a `@CommandMethod` can plus `@Parameter`s, asked after the components; stale buttons (an appended component is `null` on old buttons, dropping or reordering needs a new key, the `action.stale` toast); 64 bytes; trust (callback data can be forged and `/sb 42` typed: check the caller may act on the ids). CHANGELOG 0.4.0 Added: **Typed button actions** (#47). CLAUDE.md: actions are hidden commands registered by `ActionHandlers` after the singletons exist; the bot starts polling in `BotRegistration.start()`.
- [ ] **Step 6: Commit** `feat: @OnCallback handlers found at startup; the bot polls after them (#47)`.
