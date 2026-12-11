# @OnCommand: a command as a method on any bean (#69) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A command declared as an `@OnCommand` method on any bean, its `@Parameter`s asked in declaration order,
shown and dispatched like a `@BotCommand`.

**Architecture:** A new internal `MethodCommand` (a `DispatcherBotCommand`, like `ActionCommand`) wraps the
`@OnCommand` methods of one bean that share a name, over a `CommandsDispatcher` whose `MethodMatcher` gives each
method the template of its `@Parameter` placeholders. `ActionHandlers` becomes `HandlerMethods`: one pass over the
beans finds both annotations and registers the commands (in bean, then declaration order) before the actions.
The default menu moves from `CommandsSessionBot`'s `@PostConstruct` to a `SmartLifecycle`, so it lists them.

**Tech Stack:** Java 25, Spring Boot 4, Reactor, telegrambots 10.4.0, JUnit 5, AssertJ, Mockito.

**Spec:** `docs/superpowers/specs/2026-12-11-on-command-design.md`

## Global Constraints

- Branch `feature/on-command` off `master`; one PR "Closes #69", milestone 0.9.0; `mvn -B clean verify` green
  before it. The spec and this plan go in with the first commit.
- Additive: an existing bot compiles unchanged and behaves the same, except that its default menu is sent at
  context start instead of when `CommandsSessionBot` is built.
- Startup failures are `IllegalStateException`s naming the method as `TrainingCommands.train (@OnCommand /train)`
  (user class simple name, Java method name, command name).
- A visible name matches `[a-z0-9_]{1,32}`; any name is non-empty and holds no whitespace and none of `/@?&#:%`.
- Style: public members first, no one-letter identifiers, lines ≤ 120, short javadoc, `getFirst()`/`getLast()`,
  no fully-qualified class names, SLF4J without `ex.getMessage()`. The compiler fails on any warning.
- Commits: no AI attribution; stage every new file; never `target/`, `.idea/`, `.DS_Store`, `.claude/`.
- Planner's calls beyond the spec: `ActionHandlers` is renamed `HandlerMethods` (bean method `handlerMethods`),
  since it now registers commands too; the per-command checks live in a new `OnCommandChecks` that
  `MethodCommand`'s constructor calls; CHANGELOG gets a "0.9.0 — unreleased" section above 0.8.0 (#69's
  milestone); no real-bot check, since nothing new is asked of Telegram (the same `SetMyCommands`, a moment later).

## Review Focus

1. A button sent when the name was a `@BotCommand` (`/today?module&5&mcp&on`) runs the command afresh, it is not
   answered "unsupported options" — test in Task 1.
2. A rejected answer (`abc` for a `Long`) is asked again and the command then runs, as for a `@CommandMethod` —
   test in Task 1.
3. A bean behind a CGLIB proxy (`@Transactional`, `@Cacheable`) is found and its advice runs — test in Task 3.
4. An `@OnCommand` method on a `@BotCommand` class registers beside that class's own command — test in Task 3.
5. A context without a token fails on a misdeclared `@OnCommand`, and does not need the guard beans of a
   well-declared one — test in Task 3.

---

### Task 1: The command over a bean's methods

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/annotation/OnCommand.java`
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/MethodCommand.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/MethodMatcher.java` (`forCommand`, sharing
  `forAction`'s descriptor building), `src/main/java/io/github/baevkir/sessionbot/internal/CommandsDispatcher.java`
  (`forCommand`)
- Create: `src/test/java/io/github/baevkir/sessionbot/fixtures/TrainingCommands.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/MethodCommandTest.java`

**Interfaces:**
- Produces: `@OnCommand` (`@Target(METHOD)`, runtime, `@Documented`): `String value()`,
  `String description() default ""`, `boolean hidden() default false`, `boolean ephemeral() default false`.
- Produces: `public MethodCommand(Object bean, String name, List<Method> methods, ApplicationContext
  applicationContext, boolean resolveBeans)`, `methods` being the bean user class's `@OnCommand(name)` methods;
  `public String origin()` (the first method, as in Global Constraints).
- Produces: `public static MethodMatcher forCommand(Object bean, List<Method> methods)` (each method keyed by its
  `@Parameter` placeholders joined with `&`; the bare method keyed `""`, so `getMatchingMethod` takes it for no
  answers); `public static CommandsDispatcher forCommand(Object bean, String name, String description,
  boolean hidden, boolean ephemeral, List<Method> methods, ApplicationContext applicationContext,
  boolean resolveBeans)`, running `checked(...)` like the `@BotCommand` path.

- [ ] **Step 1: Fixture and failing tests.** `TrainingCommands` (each method returns a `SendMessage` to
  `Fixtures.CHAT_ID` whose text names what it got): `@OnCommand(value = "today", description = "Today's
  training") today(User from)` → `"today:" + userName`; `@OnCommand(value = "train", description = "Start a
  training") train(@Parameter("planCode") String planCode)` → `"train:" + planCode`; `@OnCommand(value = "start",
  description = "Join the bot") start()` → `"start"`; `@OnCommand("start") start(@Parameter("code") String code)`
  → `"start:" + code`; `@OnCommand(value = "count", description = "Count") count(@Parameter("count") Long count)`
  → `"count:" + count`; `@OnCommand(value = "secret", hidden = true, ephemeral = true) secret()` → `"secret"`.
  `MethodCommandTest` sets up like `ActionCommandTest` and builds `new MethodCommand(bean, name,
  <the fixture's @OnCommand(name) methods>, context, true)`:
  - `aCommandWithoutParametersRuns`: `commandWrapper("/today")` → `["today:tester"]`, state `close`.
  - `aMissingParameterIsAsked`: `/train` → a prompt, state `progress`; then `messageUpdate(…, "push")` →
    `["train:push"]`.
  - `aTypedArgumentRunsAtOnce`: `/train push` → `["train:push"]`.
  - `theBareOverloadRunsWithoutAnswers`: `/start` → `["start"]`.
  - `theOverloadWithAnArgumentRunsWithOne`: `/start ABC` → `["start:ABC"]`.
  - `extraTypedAnswersAreDropped`: `/today kitchen` → `["today:tester"]`.
  - `anOldButtonWithMoreAnswersRunsTheCommandAfresh`: `buttonCommandWrapper("/today?module&5&mcp&on")` →
    `["today:tester"]`; `buttonCommandWrapper("/start?a&b")` → `["start:a"]`.
  - `aRejectedAnswerIsAskedAgain`: `/count`, then `abc` → one text containing "Please enter a valid value", state
    `progress`; then `3` → `["count:3"]`.
  - `describesItselfFromItsAnnotations`: `start` → identifier `"start"`, `getDescription(null)` `"Join the bot"`,
    not hidden, not ephemeral; `secret` → hidden and ephemeral.
- [ ] **Step 2: Run** `mvn -B test -Dtest=MethodCommandTest` — Expected: FAIL to compile (`OnCommand`,
  `MethodCommand` missing).
- [ ] **Step 3: Implement** the Interfaces above. `MethodCommand` reads `description` (the first non-empty),
  `hidden` and `ephemeral` (the first method's) from the annotations. Its `process` first drops answers beyond the
  largest `@Parameter` count of its methods — only when `conversation.getAnswers()` exceeds it, through
  `conversation.dropAnswersFrom(largest)` — then calls `super.process`. Class-level `@Guarded` applies through
  `DispatcherBotCommand`'s constructor, as for actions.
- [ ] **Step 4: Run** `mvn -B test -Dtest=MethodCommandTest+ActionCommandTest+MethodMatcherTest` — Expected: PASS.
- [ ] **Step 5: Commit** "feat: an @OnCommand method runs as a command (#69)", with the spec and this plan.

### Task 2: Startup checks of a command's methods

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/OnCommandChecks.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/MethodCommand.java` (call it first)
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/OnCommandChecksTest.java`

**Interfaces:**
- Consumes: `MethodCommand`'s constructor (Task 1).
- Produces: `static void check(Class<?> beanType, String name, List<Method> methods)` in `OnCommandChecks`
  (package-private), throwing `IllegalStateException`; spec checks 1 and 3–6 (check 2 is Task 3's, check 7 already
  runs in `CommandsDispatcher`).

- [ ] **Step 1: Failing tests**, each building a `MethodCommand` over a misdeclared nested class and asserting the
  message holds the fragments:
  - `anEmptyNameFails` (`""` → "empty"); `aNameWithAReservedCharacterFails` (`"a?b"` → `/@?&#:%`);
    `aVisibleNameTheMenuRefusesFails` (`"Train"` → "1 to 32 lowercase"); `aHiddenNameNeedNotFitTheMenu`
    (`"Train"`, `hidden = true` → builds).
  - `twoMethodsWithOneParameterCountFail`: both method names and "number of @Parameters".
  - `methodsDisagreeingOnHiddenFail`, `methodsDisagreeingOnEphemeralFail`, `twoDescriptionsFail` (both texts);
    `theSameDescriptionTwiceIsAllowed` and `aDescriptionOnOneMethodIsEnough` build.
  - `aVisibleCommandWithoutADescriptionFails`: "needs a description" and "hidden = true".
  - `aMethodThatIsAlsoACommandMethodFails`, `…AlsoACommandFallbackFails`, `…AlsoAnOnCallbackFails` (the other
    annotation's name); `aMethodTakingAnActionRecordFails` (`OpenBoard`, "@OnCallback").
  - `anOptionsMistakeFailsAsForACommandMethod`: a `@Parameter` with the options misconfiguration the
    `ParameterOptions` tests use fails the same way.
- [ ] **Step 2: Run** `mvn -B test -Dtest=OnCommandChecksTest` — Expected: FAIL (no checks yet; the builds succeed
  or fail with other messages).
- [ ] **Step 3: Implement** `OnCommandChecks.check`, called at the top of `MethodCommand`'s constructor, before the
  dispatcher is built (two bare methods would otherwise collide on the `""` key).
- [ ] **Step 4: Run** `mvn -B test -Dtest=OnCommandChecksTest+MethodCommandTest` — Expected: PASS.
- [ ] **Step 5: Commit** "feat: a misdeclared @OnCommand fails startup (#69)".

### Task 3: Found at startup and registered

**Files:**
- Rename: `internal/ActionHandlers.java` → `internal/HandlerMethods.java` (javadoc: finds both annotations)
- Modify: `internal/CommandsFactory.java` (`registerCommands`), `internal/CommandChecks.java`,
  `autoconfigure/SessionBotAutoConfiguration.java` (bean `handlerMethods`), `internal/BotRegistration.java` (javadoc)
- Test: `src/test/java/io/github/baevkir/sessionbot/autoconfigure/OnCommandHandlersTest.java`,
  `src/test/java/io/github/baevkir/sessionbot/autoconfigure/OfflineCommandChecksTest.java`,
  `src/test/java/io/github/baevkir/sessionbot/autoconfigure/ActionHandlersTest.java` (the renamed type only)

**Interfaces:**
- Consumes: `MethodCommand` (Tasks 1–2).
- Produces: `public void registerCommands(Collection<MethodCommand> commands)` on `CommandsFactory`: fails on
  `/help`, on a name already registered (`taken by <other.origin()>` for a `MethodCommand`, `taken by the command
  /x` for a `@BotCommand`), else adds it to the registry and appends it to the list `HelpCommand` shares
  (`helpCommand.getBotCommands()`), so `getCommands()` and `/help` list it.
- Produces: `HandlerMethods` (same constructors as `ActionHandlers`); in `afterSingletonsInstantiated` it walks
  `getBeanNamesForType(Object.class)` once, groups each bean's `@OnCommand` methods by name, orders the groups by
  the declaration position of their first method, and calls `registerCommands` before `registerActions`.

- [ ] **Step 1: Failing tests** in `OnCommandHandlersTest` (runners as in `ActionHandlersTest`):
  - `registersACommandMethod`: `withBean(TrainingCommands.class)` → `getCommand("today")` is a `MethodCommand`
    and `getCommands()` lists `today`.
  - `theMenuOrderIsBeanThenDeclarationOrder`: `OrderCommand` (the `@BotCommand` fixture), then a bean declaring
    `zeta` before `alpha`, then a second bean with `beta` → identifiers `[help, order, zeta, alpha, beta]`.
  - `helpListsACommandMethod`: `HelpCommand.render` text contains `/today` and "Today's training".
  - `aProxiedBeanIsFoundAndRunsItsAdvice` (as the action test, `/today` → advice called once).
  - `permitCommandsTakeACommandMethodsName`: `permit-commands=today` with a refusing `AuthInterceptor` → runs.
  - `aGuardOnTheBeanGuardsItsCommands`: a bean `@Guarded` by a denying guard → `/today` gets the unknown-command
    reply and `/help` does not list it.
  - `aCommandMethodOnABotCommandClassRegistersBesideIt`: both names resolve.
  - `aNameTakenByABotCommandFails` ("/order"), `aNameTakenInAnotherBeanFails` (both origins), `aHelpNameFails`,
    `anActionKeyTakenByACommandMethodFails` ("the key 'sb' is taken by the command /sb").
  - In `OfflineCommandChecksTest`: `aMisdeclaredCommandMethodFailsWithoutAToken`,
    `aGuardedCommandMethodNeedsNoGuardBeanWithoutAToken`.
- [ ] **Step 2: Run** `mvn -B test -Dtest=OnCommandHandlersTest+OfflineCommandChecksTest` — Expected: FAIL.
- [ ] **Step 3: Implement** as in Interfaces. Declaration order comes from
  `SimpleMetadataReaderFactory(classLoader).getMetadataReader(userClass.getName()).getAnnotationMetadata()
  .getAnnotatedMethods(OnCommand.class.getName())`: a group's position is the first index of any of its methods'
  Java names there; methods it does not list (inherited) and an unreadable class file sort after, by name; equal
  positions by command name.
- [ ] **Step 4: Run** `mvn -B test -Dtest=OnCommandHandlersTest+OfflineCommandChecksTest+ActionHandlersTest+CommandsFactoryTest+HelpCommandTest`
  — Expected: PASS.
- [ ] **Step 5: Commit** "feat: @OnCommand methods are found at startup and listed with the commands (#69)".

### Task 4: The default menu after the methods

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/DefaultMenu.java`
- Modify: `internal/CommandsSessionBot.java` (drop `SetMyCommands` from `init()`),
  `autoconfigure/SessionBotAutoConfiguration.java` (bean, outside the polling-application condition),
  `menu/CommandMenuService.java` (javadoc: call it once the context has started)
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/DefaultMenuTest.java`,
  `internal/CommandsSessionBotTest.java`, the autoconfiguration tests that count `SetMyCommands`

**Interfaces:**
- Produces: `public DefaultMenu(CommandsFactory commandsFactory, MessageExecutor messageExecutor)`, a
  `SmartLifecycle` whose `start()` executes one `SetMyCommands` of `CommandMenus.defaultCommands(getCommands())`
  through `messageExecutor.execute` (which logs a refusal, as today).

- [ ] **Step 1: Failing tests:** `DefaultMenuTest.startSendsTheMenuOnce` (a `CommandsFactory` with a
  `MethodCommand` for `today` → one `SetMyCommands` listing `today`, `isRunning()` true); in
  `OnCommandHandlersTest`, `theDefaultMenuListsCommandMethods`: the active runner with `TrainingCommands` → the
  mocked `TelegramClient` executed a `SetMyCommands` listing `today` (the runner's own polling application bean
  shows the menu does not need `BotRegistration`).
- [ ] **Step 2: Run** `mvn -B test -Dtest=DefaultMenuTest+OnCommandHandlersTest` — Expected: FAIL.
- [ ] **Step 3: Implement**; tests counting the menu among `bot.init()`'s calls now count without it.
- [ ] **Step 4: Run** `mvn -B clean verify` — Expected: PASS.
- [ ] **Step 5: Commit** "feat: the default menu is sent once the context has started, @OnCommand included (#69)".

### Task 5: Docs and PR

**Files:**
- Modify: `README.md` (a "Commands as methods" section after `@BotCommand`'s: the example of the spec, one command
  per name and bean, the pick by number of `@Parameter`s and that only the picked method's parameters are asked,
  the pick made again on each update (the spec's re-ask case), extra answers dropped, a description for a visible command, menu order, guards on the class,
  `CommandMenuService` after start), `CHANGELOG.md` ("0.9.0 — unreleased": Added `@OnCommand`; Changed: the
  default menu is sent at context start), `CLAUDE.md` (dispatch: `@OnCommand`, `MethodCommand`,
  `MethodMatcher.forCommand`, `OnCommandChecks`; `ActionHandlers` → `HandlerMethods` everywhere; `DefaultMenu`)

- [ ] **Step 1: Docs** as listed; `mvn -B clean verify` — Expected: PASS.
- [ ] **Step 2: Commit, push, PR** "@OnCommand: a command as a method on any bean", body "Closes #69", milestone
  0.9.0; wait for CI, merge, pull `master`, delete the branch.
