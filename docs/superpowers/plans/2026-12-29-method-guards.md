# Guards on `@OnCommand` and `@OnCallback` methods Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `@Guarded` (and an app's annotation meta-annotated with it) may go on an `@OnCommand` or `@OnCallback`
method; it combines with the class's guards and is honoured by dispatch, `/help` and the menus (#179).

**Architecture:** A method's guards join the existing `RegisteredCommand.guards()` list, which dispatch, `/help` and
the menus already evaluate through `CommandGuards.permits`, so none of those change. `GuardResolver` answers for a
method on a bean; `MethodCommand` and `ActionCommand` pass those guard types to `DispatcherBotCommand`; startup checks
refuse methods of one command that disagree, and a guard on any other method of any bean.

**Tech Stack:** Java 25, Spring Boot 4.1 (`MergedAnnotations`, `MethodIntrospector`), Reactor, JUnit 5, AssertJ,
`ApplicationContextRunner`.

**Spec:** `docs/superpowers/specs/2026-12-29-method-guards-design.md`

## Global Constraints

- The build fails on any compiler warning; code using deprecated `@BotCommand`/`@CommandMethod` carries
  `@SuppressWarnings("removal")`.
- No one-letter identifiers (only `i`/`j` in a classic `for`); public members first, nested types last; short javadoc
  (what or why, never restating code or listing callers); `getFirst()`/`getLast()`.
- Backward compatible: a bot with class guards only behaves exactly as before.
- Branch `feat/method-guards`; commits carry no AI attribution; never stage `target/`, `.idea/`, `.DS_Store`.

## Review Focus

- A method a guarded bean inherits from an unguarded parent: the bean's class guard still applies. (Task 1,
  `aBeanGuardCoversAMethodItInherits`)
- A guard on an interface method the bean implements, or on an overridden method: found. (Task 1,
  `aGuardOnAnOverriddenOrInterfaceMethodIsFound`)
- A proxied bean (AOP) whose `@OnCommand` method is guarded: the guard applies through the proxy. (Task 2,
  `aMethodGuardOnAProxiedBeanApplies`)
- A Mockito mock of a bean with a guarded `@OnCommand` method in the offline checks: no false "misplaced guard"
  failure. (Task 3, `aMockedBeanWithAMethodGuardPassesTheOfflineChecks`)
- A guard on a `@CommandFallback` named for a guarded command: refused, so a fallback never looks separately guarded.
  (Task 3, `aGuardOnACommandFallbackFails`)

---

### Task 1: `@Guarded` on a method, and `GuardResolver` answers for one

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/guard/Guarded.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/GuardResolver.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/GuardResolverTest.java`

**Interfaces:**
- Produces: `public static List<Class<? extends CommandGuard>> guardTypes(Class<?> beanType, Method method)` in
  `GuardResolver`: `guardTypes(beanType)` followed by the method's own guards
  (`MergedAnnotations.from(method, SearchStrategy.TYPE_HIERARCHY)`), de-duplicated, class's first.

- [ ] **Step 1: Write the failing tests** in `GuardResolverTest`. Add `ElementType.METHOD` to a new meta-annotation
  `@AllowMethod` (`@Target({TYPE, METHOD})`, `@Guarded(AllowGuard.class)`); fixtures as nested static classes.

```java
@Test void aMethodGuardFollowsItsClassGuards()          // @Guarded(AllowGuard) class, @Guarded(OtherGuard) method
    → guardTypes(Bean.class, method) containsExactly(AllowGuard.class, OtherGuard.class)
@Test void aMethodWithoutAGuardHasItsClassGuards()      // → containsExactly(AllowGuard.class)
@Test void aMetaGuardOnAMethodIsFound()                 // @AllowMethod on the method of a plain class → containsExactly(AllowGuard.class)
@Test void aGuardOnTheClassAndTheMethodIsOneGuard()     // AllowGuard on both → containsExactly(AllowGuard.class)
@Test void aBeanGuardCoversAMethodItInherits()          // @Guarded(AllowGuard) Child extends plain Parent; method declared in Parent
    → guardTypes(Child.class, Parent's method) containsExactly(AllowGuard.class)
@Test void aGuardOnAnOverriddenOrInterfaceMethodIsFound() // Impl overrides an interface method carrying @Guarded(OtherGuard), unannotated
    → guardTypes(Impl.class, Impl's method) containsExactly(OtherGuard.class)
```

- [ ] **Step 2: Run them to verify they fail**

Run: `mvn -q clean test -Dtest=GuardResolverTest`
Expected: compilation fails (`guardTypes(Class, Method)` does not exist; `@Guarded` not applicable to a method).

- [ ] **Step 3: Implement.** `@Guarded` targets `{TYPE, METHOD, ANNOTATION_TYPE}`; its javadoc says it also goes on an
  `@OnCommand` or `@OnCallback` method, after the class's guards, and that a meta-annotation adds `METHOD` to its own
  `@Target`. Add `guardTypes(Class<?> beanType, Method method)` to `GuardResolver` (the class part through the existing
  `guardTypes(Class)`, so the user-class unwrapping stays in one place).

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -q clean test -Dtest=GuardResolverTest`
Expected: all pass.

- [ ] **Step 5: Run the suite and commit**

Run: `mvn clean test` — expected: all green, 0 warnings.

```bash
git add src/main/java/io/github/baevkir/sessionbot/guard/Guarded.java src/main/java/io/github/baevkir/sessionbot/internal/GuardResolver.java src/test/java/io/github/baevkir/sessionbot/internal/GuardResolverTest.java
git commit -m "feat: @Guarded goes on a method too, and GuardResolver answers for one (#179)"
```

### Task 2: `@OnCommand` and `@OnCallback` commands carry their method's guards

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/DispatcherBotCommand.java` (protected constructor)
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/MethodCommand.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/ActionCommand.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/OnCommandChecks.java` (`checkAgreement`)
- Modify: `README.md`, `CHANGELOG.md`, `CLAUDE.md`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/ActionCommandTest.java`,
  `src/test/java/io/github/baevkir/sessionbot/internal/OnCommandChecksTest.java`,
  `src/test/java/io/github/baevkir/sessionbot/autoconfigure/OnCommandHandlersTest.java`,
  `src/test/java/io/github/baevkir/sessionbot/autoconfigure/ActionHandlersTest.java`

**Interfaces:**
- Consumes: `GuardResolver.guardTypes(Class<?> beanType, Method method)` (Task 1).
- Produces: `protected DispatcherBotCommand(CommandsDispatcher commandsDispatcher,
  List<Class<? extends CommandGuard>> guardTypes, ApplicationContext applicationContext, boolean resolveBeans)`,
  replacing the protected `(Object handler, CommandsDispatcher, ApplicationContext, boolean)` one; the public
  constructors pass `GuardResolver.guardTypes(AopUtils.getTargetClass(handler))`.

- [ ] **Step 1: Write the failing tests.**

`ActionCommandTest` (register an `OtherGuard` bean beside `AllowGuard` in `setUp`):

```java
@Test void aGuardOnTheMethodApplies()                // unguarded bean, @OnCallback method @Guarded(AllowGuard)
    → command.guards() containsExactly(allow bean)
@Test void theClassGuardsRunBeforeTheMethodGuards()  // @Guarded(AllowGuard) bean, method @Guarded(OtherGuard)
    → command.guards() containsExactly(allow bean, other bean)
```

`OnCommandChecksTest` (its `assertFails(bean, name, fragments...)` helper):

```java
@Test void methodsDisagreeingOnGuardsFail()          // /x: first() @Guarded(AllowGuard), second(int) unguarded
    → assertFails(new DisagreeingGuards(), "x", "DisagreeingGuards.second (@OnCommand /x)", "guards differ from first's")
@Test void theSameGuardsInAnotherOrderAreAllowed()    // first @Guarded({A, B}), second @Guarded({B, A}) → command builds
```

`OnCommandHandlersTest` (`activeRunner`, `DenyGuard`, `texts(...)`, `assertFails`):

```java
@Test void aGuardOnACommandMethodGuardsOnlyThatCommand()   // bean MixedCommands: @OnCommand("open") unguarded,
                                                            // @OnCommand("vip") @Guarded(DenyGuard) — one bean
    → /vip gets no "vip"; /open answers "open"; /help lists /open, not /vip;
      CommandMenus.defaultCommands(...) (as theDefaultMenuListsCommandMethods reads it) holds open, not vip
@Test void aMethodGuardWithoutABeanFails()                  // MixedCommands without a DenyGuard bean
    → assertFails(context, "Command 'vip' is @Guarded by", DenyGuard.class.getName(), "no bean of that type")
@Test void aMethodGuardOnAProxiedBeanApplies()             // MixedCommands through proxied(...) as in
                                                            // aProxiedBeanIsFoundAndRunsItsAdvice → /vip denied
```

`ActionHandlersTest`:

```java
@Test void aGuardOnAnOnCallbackMethodGuardsOnlyThatAction() // one bean: open(OpenBoard) unguarded,
                                                             // count(CountList) @Guarded(DenyGuard)
    → a tap "/sb?42" runs ("open:42:tester"); a tap on the CountList key gets no handler text
```

- [ ] **Step 2: Run them to verify they fail**

Run: `mvn -q clean test -Dtest='ActionCommandTest,OnCommandChecksTest,OnCommandHandlersTest,ActionHandlersTest'`
Expected: the guard tests fail (method guards are ignored; disagreeing methods build); the "another order" test
passes already and pins the set comparison.

- [ ] **Step 3: Implement.**
  - `DispatcherBotCommand`: the protected constructor above; it resolves each type as today (`resolveGuard`).
  - `MethodCommand`: `super(dispatcher(...), GuardResolver.guardTypes(userType, methods.getFirst()), ...)` with
    `userType = ClassUtils.getUserClass(AopUtils.getTargetClass(bean))`; the dispatcher argument comes first, so
    `OnCommandChecks.check` (inside `dispatcher`) runs before the guard types are read.
  - `ActionCommand`: `GuardResolver.guardTypes(userType, method)`.
  - `OnCommandChecks.checkAgreement`: after the `ephemeral` check, a method whose
    `Set.copyOf(GuardResolver.guardTypes(beanType, method))` differs from the first method's fails with
    `misdeclared(beanType, name, methods.get(i), "its guards differ from " + first's name + "'s; give every method of
    the command the same @Guarded")`.
  - Docs:
    - README "Command guards": a guard goes on the bean (every command and action on it) or on an `@OnCommand` /
      `@OnCallback` method; the class's guards run first, then the method's; every method of one command carries the
      same guards; an example with two commands of different guards on one bean.
    - The `@OnCommand` and `@OnCallback` examples' comments ("on the class, as for @OnCallback", "any bean; @Guarded
      on the class applies"), and the migration note "keep `@Guarded` on the class" (keep it on the class, or move it
      to the methods).
    - CHANGELOG 0.11.0 "Added": a bullet for #179.
    - CLAUDE.md "Command guards": method guards, the order, the agreement rule, `GuardResolver.guardTypes(beanType,
      method)`.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -q clean test -Dtest='ActionCommandTest,OnCommandChecksTest,OnCommandHandlersTest,ActionHandlersTest,DispatcherBotCommandGuardsTest,ProxiedCommandTest'`
Expected: all pass.

- [ ] **Step 5: Run the suite and commit**

Run: `mvn clean test` — expected: all green, 0 warnings.

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/DispatcherBotCommand.java src/main/java/io/github/baevkir/sessionbot/internal/MethodCommand.java src/main/java/io/github/baevkir/sessionbot/internal/ActionCommand.java src/main/java/io/github/baevkir/sessionbot/internal/OnCommandChecks.java src/test/java/io/github/baevkir/sessionbot/internal/ActionCommandTest.java src/test/java/io/github/baevkir/sessionbot/internal/OnCommandChecksTest.java src/test/java/io/github/baevkir/sessionbot/autoconfigure/OnCommandHandlersTest.java src/test/java/io/github/baevkir/sessionbot/autoconfigure/ActionHandlersTest.java README.md CHANGELOG.md CLAUDE.md
git commit -m "feat: an @OnCommand or @OnCallback method's guards apply after its class's (#179)"
```

### Task 3: A guard on any other method fails startup

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/GuardChecks.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/HandlerMethods.java` (`afterSingletonsInstantiated`)
- Modify: `README.md`, `CLAUDE.md` (one sentence each on the startup failure)
- Test: `src/test/java/io/github/baevkir/sessionbot/autoconfigure/OnCommandHandlersTest.java`,
  `src/test/java/io/github/baevkir/sessionbot/autoconfigure/OfflineCommandChecksTest.java`

**Interfaces:**
- Produces: `final class GuardChecks` with `static void checkPlacement(Class<?> beanType, Method method)`: fails with
  an `IllegalStateException` when `method` carries `@Guarded` (direct, inherited or meta-present) and is neither
  `@OnCommand` (`MethodCommand.declaration(method) != null`) nor `@OnCallback`
  (`AnnotatedElementUtils.hasAnnotation(method, OnCallback.class)`). Message:
  `beanType.getSimpleName() + "." + method.getName() + " is @Guarded, but a guard goes on the class or on an @OnCommand
  or @OnCallback method"`.

- [ ] **Step 1: Write the failing tests** (fixtures as nested static classes; `@SuppressWarnings("removal")` where a
  fixture is a `@BotCommand`).

`OnCommandHandlersTest`:

```java
@Test void aGuardOnAPlainMethodFails()            // bean PlainGuarded (no handler annotation), method act() @Guarded(DenyGuard)
    → assertFails(context, "PlainGuarded.act is @Guarded")
@Test void aMetaGuardOnAPlainMethodFails()        // the same through a meta-annotation with METHOD in its @Target
    → assertFails(context, "MetaGuarded.act is @Guarded")
@Test void aGuardOnACommandFallbackFails()        // @OnCommand("vip") vip() and @CommandFallback("vip") @Guarded(DenyGuard) other()
    → assertFails(context, "FallbackGuarded.other is @Guarded")
@Test void aGuardOnACommandMethodOfABotCommandFails() // @BotCommand class, @CommandMethod @Guarded(DenyGuard) run()
    → assertFails(context, "GuardedCommandMethod.run is @Guarded")
```

`OfflineCommandChecksTest` (`offline` runner):

```java
@Test void aMisplacedGuardFailsOffline()          // PlainGuarded → hasFailed, message contains "PlainGuarded.act is @Guarded"
@Test void aMockedBeanWithAMethodGuardPassesTheOfflineChecks() // Mockito.mock(MixedCommands.class) as a bean, as
                                                   // aMockedCommandIsChecked registers one → hasNotFailed
```

- [ ] **Step 2: Run them to verify they fail**

Run: `mvn -q clean test -Dtest='OnCommandHandlersTest,OfflineCommandChecksTest'`
Expected: the four "fails" tests and `aMisplacedGuardFailsOffline` fail (the contexts start); the mock test passes
already and pins that the check must not refuse it.

- [ ] **Step 3: Implement.** `GuardChecks.checkPlacement` as in Interfaces. In `HandlerMethods`, add `Guarded.class` to
  the `isCandidateClass` list, and before the first `continue` that skips a bean without handler methods, select the
  bean type's methods carrying `@Guarded` (`MethodIntrospector.selectMethods` with a lookup on
  `MergedAnnotations.from(method, SearchStrategy.TYPE_HIERARCHY).isPresent(Guarded.class)`) and run
  `GuardChecks.checkPlacement(userType, method)` on each. Docs: README "Command guards" and CLAUDE.md "Command guards"
  say a guard on any other method fails startup, naming it.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -q clean test -Dtest='OnCommandHandlersTest,OfflineCommandChecksTest,ActionHandlersTest'`
Expected: all pass.

- [ ] **Step 5: Run the suite and commit**

Run: `mvn clean test` — expected: all green, 0 warnings.

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/GuardChecks.java src/main/java/io/github/baevkir/sessionbot/internal/HandlerMethods.java src/test/java/io/github/baevkir/sessionbot/autoconfigure/OnCommandHandlersTest.java src/test/java/io/github/baevkir/sessionbot/autoconfigure/OfflineCommandChecksTest.java README.md CLAUDE.md
git commit -m "feat: a guard on a method that is neither @OnCommand nor @OnCallback fails startup (#179)"
```
