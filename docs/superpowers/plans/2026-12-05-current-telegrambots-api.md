# Current telegrambots API Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** No deprecated telegrambots API in the starter, and a build that fails on any deprecated API.

**Architecture:** `CommandsSessionBot` extends `DefaultLongPollingUpdateConsumer`; `TelegramClientMessageExecutor` sends a non-`BotApiMethod` `CallbackReplyMethod` through `executeWithResult`; the compiler fails on warnings.

**Tech Stack:** Java 25, telegrambots 10.4, Reactor, JUnit 5, AssertJ, Mockito, Awaitility.

**Spec:** `docs/superpowers/specs/2026-12-05-current-telegrambots-api-design.md`

## Global Constraints

- The starter's public API does not change.
- Owner's Java rules: members public-first, nested types last; no one-letter identifiers (`i`/`j` loop indices excepted); short javadoc; SLF4J without `ex.getMessage()` next to `ex`.
- Run Maven with `clean`. No AI attribution in commits; never stage build output or IDE/OS files.

## Review Focus

- A burst of updates in one poll keeps its order on the bus. `aBatchReachesTheBusInOrder`.
- An update the bus refuses (it throws) does not stop the next ones. `aRefusedUpdateDoesNotStopTheNext`.
- Updates after `close()` are dropped without an exception reaching the poll loop. `afterCloseUpdatesAreDropped`.

---

### Task 1: Current intake, current sends, and a build that fails on deprecations

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/CommandsSessionBot.java`, `internal/TelegramClientMessageExecutor.java`, `pom.xml` (maven-compiler-plugin: `<showDeprecation>true</showDeprecation>`, `<failOnWarning>true</failOnWarning>`)
- Docs: `CHANGELOG.md` (0.5.0 Changed), `CLAUDE.md` (the `CommandsSessionBot` line: "a `DefaultLongPollingUpdateConsumer`"; one line on the build failing on deprecations)
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/CommandsSessionBotTest.java`, `MessageExecutorTest.java`

**Interfaces:**
- Produces: `public class CommandsSessionBot extends DefaultLongPollingUpdateConsumer` (constructor unchanged); `TelegramClientMessageExecutor.executeOrThrow` routes a `CallbackReplyMethod` that is not a `BotApiMethod` to `executeWithResult(...).getMessage()`.

- [ ] **Step 1: Write the failing tests.**
  - `MessageExecutorTest`: replace the three typed-overload tests by `aMediaSendGoesThroughExecuteWithResult` (`SendPhoto`, `SendDocument`, `SendVideoNote`, `SendAnimation`: `executeWithResult(any())` stubbed with `SendMessageResult.message(sent)` → the result is `sent`, `executeWithResult` called once each) and `aCallbackOnlyReplyIsNotSupportedYet` (`SendMessageResult.callbackSuccess()` → `executeOrThrow` throws `TelegramApiException` mentioning "callback-only").
  - `CommandsSessionBotTest`, with a recording `InboundUpdateBus` (records emitted updates; throws for an id it is told to refuse): `aBatchReachesTheBusInOrder` (`consume(List.of(u1, u2, u3))` → Awaitility until three recorded, in order); `aRefusedUpdateDoesNotStopTheNext` (refuses `u1` → `u2` recorded); `afterCloseUpdatesAreDropped` (`close()`, then `consume(List.of(u1))` → nothing recorded within 200 ms, no exception).
- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='MessageExecutorTest,CommandsSessionBotTest'` — Expected: FAIL (`executeWithResult` not called; a refused update stops nothing today but is not caught, `close()` does not exist on the deprecated interface's implementation as a shutdown of the executor).
- [ ] **Step 3: Implement** the two changes; then add the compiler flags and run `mvn -B -q clean test-compile` — Expected: PASS (no deprecation left in main or test code).
- [ ] **Step 4: Run** `mvn -B -q clean test` — Expected: PASS.
- [ ] **Step 5: Docs** as listed.
- [ ] **Step 6: Commit** `build: only current telegrambots API, and the build fails on a deprecated one (#83)`.
