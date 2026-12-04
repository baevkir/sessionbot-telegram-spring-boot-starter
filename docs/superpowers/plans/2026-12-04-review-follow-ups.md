# Review Follow-ups — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Close the #46 checklist: the code fixes behind it, the docs it names, and the tests it lists.

**Architecture:** Small, independent changes; the only structural one is `CallbackAnswers.Pending` travelling in the Reactor context so `dispatchCommand` can claim a tap before it sends a command's own answer.

**Tech Stack:** Java 25, Spring Boot 4.1, Reactor (`Context`, `doOnEach`, `VirtualTimeScheduler`), JUnit 5, AssertJ, Mockito, `OutputCaptureExtension`.

**Spec:** `docs/superpowers/specs/2026-12-04-review-follow-ups-design.md`

## Global Constraints

- No public API is removed or renamed; `CallbackAnswers` is internal (its `sent` may go).
- Owner's Java rules: members public-first, nested types last; no one-letter identifiers; SLF4J without `ex.getMessage()` beside `ex`; short javadoc.
- Run Maven with `clean`. Commits carry no AI attribution; never stage build output or IDE/OS files.

## Review Focus

- A command that returns its own answer for another query id while its own tap is pending: the tap still gets the automatic answer.
- The context carrying `Pending` through `dispatchCommand` for every path that reaches it (commands, routed text, guard denial).
- `EphemeralTimers.schedule` racing `shutdown()` on another thread.

---

### Task 1: Code fixes

**Files:** `internal/CallbackAnswers.java`, `internal/TelegramUpdateHandler.java`, `internal/EphemeralTimers.java`, `internal/ExecutorMessageSender.java`, `internal/ConversationState.java`, `internal/OfflineFileDownloader.java`; tests `internal/CallbackAnswersTest.java`, `internal/TelegramUpdateHandlerTest.java`, `internal/EphemeralTimersTest.java`.

**Interfaces:**
- `CallbackAnswers.Pending.claim(AnswerCallbackQuery answer)` → `boolean`: `true` when the answer may be sent — another query's answer, or this tap's while still unanswered (it is then marked answered); `false` when this tap was answered already. `Pending.sent` is removed.
- `CallbackAnswers` answers with `messageExecutor.executeOrThrow` and logs a `TelegramApiException` at DEBUG.
- `TelegramUpdateHandler.handleUpdates` writes the `Pending` into the inner dispatch's context (`contextWrite(Context.of(CallbackAnswers.Pending.class, pending))`); `dispatchCommand` executes each result in `doOnEach`, skipping an `AnswerCallbackQuery` the pending refuses (DEBUG log).
- `ExecutorMessageSender(MessageExecutor, boolean warnWithoutExecuteOrThrow)` package-private; the public constructor passes `true`; the handler's default close-tap sender passes `false`.
- `EphemeralTimers`: a `volatile boolean stopped`, set first in `shutdown()`; `schedule` returns at once when stopped, and disposes and removes its own handle if `stopped` turned true after it stored it; failures logged at DEBUG.

- [ ] **Step 1: Write the failing tests**
  - `CallbackAnswersTest`: `aClaimOfTheTapStopsTheAutomaticAnswer` (claim → true; settle → no answer); `aClaimAfterTheDeadlineIsRefused` (advance past the deadline → one answer; claim → false); `anotherTapsAnswerIsNotClaimed` (claim of "other" → true; settle → one answer); `aRefusedAnswerDoesNotThrow` (`executeOrThrow` throws `TelegramApiException`; settle completes). Existing tests switch from `execute` to `executeOrThrow` and from `sent` to `claim`.
  - `TelegramUpdateHandlerTest.aCommandsLateAnswerIsNotSent` — a `CallbackAnswers` on a `VirtualTimeScheduler` with timeout 1 s; `/echo?toastLater` whose answer comes after `Mono.delay(2 s)` (virtual time via `VirtualTimeScheduler.getOrSet()`); advance 3 s → exactly one `AnswerCallbackQuery`, without text.
  - `TelegramUpdateHandlerTest.theOldConstructorLogsNoExecuteOrThrowWarning` (`@ExtendWith(OutputCaptureExtension.class)` on the method's class or a captured output parameter) — build the 8-argument handler with a lambda executor → output lacks `does not override executeOrThrow`.
  - `EphemeralTimersTest.nothingIsScheduledAfterShutdown` — `shutdown()`, `schedule(...)`, advance past the TTL → no delete, `pendingCount()` 0.
- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='CallbackAnswersTest,TelegramUpdateHandlerTest,EphemeralTimersTest'` — Expected: FAIL (compilation: `claim`; then behaviour).
- [ ] **Step 3: Implement**, plus `ConversationState.getCallbackMessage()` via `getOpeningCallbackMessage()` and the `OfflineFileDownloader` message ("sessionbot.telegram.token or bot-username is not set, so no file can be downloaded").
- [ ] **Step 4: Run** `mvn -B -q clean test` — Expected: PASS.
- [ ] **Step 5: Commit** `fix: a command's own answer claims its tap; quieter refused answers and ephemeral failures; no timers after shutdown`.

### Task 2: Tests the reviews asked for

**Files:** `autoconfigure/SessionBotOfflineAutoConfigurationTest.java`, `internal/OfflineBeansTest.java`, `TelegramHtmlTest.java`, `CommandContextTest.java`, `internal/TelegramUpdateHandlerTest.java`, `internal/ConversationStateTest.java`, `render/DateParameterRendererTest.java`, `render/TimeParameterRendererTest.java`; the renderers' import order.

- [ ] **Step 1: Add the tests** (they pin behaviour that already holds; each is checked against a deliberately broken variant where noted):
  - offline: `aUsernameWithoutATokenIsOffline`; `aWhitespaceTokenIsOffline` (a `MapPropertySource` with `"   "` through `withInitializer`); `anAppsSenderIsUsedByTheOfflineEphemeralMessages`; `anOnlineContextDoesNotWarn` (captured output lacks `nothing is sent to Telegram`);
  - `OfflineBeansTest.theOfflineMenuServiceOverridesEveryPublicMethod` — every public method declared on `CommandMenuService` is declared on `OfflineCommandMenuService`;
  - `TelegramHtmlTest.anEntityIsEscapedAgain` — `escape("&amp;")` is `&amp;amp;`;
  - `CommandContextTest.openingCallbackMessageIsTheCardAfterATypedAnswer`;
  - choices: `aRejectionInTheMiddleAsksForTheLaterAnswersAgain` (a fixture `book&{plan}&{qty}` with the plan provider: `/order?book&p9&3` → re-ask plan, tap `p1` → ask qty, type `4` → `book:p1/4`); `anEmptyProviderRejectsEveryAnswer` (a fixture provider returning nothing: the prompt has no buttons, an answer is asked again);
  - refresh: `aRefreshedCommandDeletesWhatCameBeforeTheRefresh` asserts the exact ids with `containsExactlyInAnyOrder`, after two refreshes in a row; `refreshRebuildSemantics` calls `refresh`.
- [ ] **Step 2: Style**: `ParseMode` import before `PartialBotApiMethod` in the date and time renderers; the double blank line in their tests; rename the local `runner` in `SessionBotOfflineAutoConfigurationTest`.
- [ ] **Step 3: Run** `mvn -B -q clean test` — Expected: PASS.
- [ ] **Step 4: Commit** `test: the cases the 0.3.0 reviews asked for`.

### Task 3: Docs

**Files:** `README.md`, `CHANGELOG.md`, `CLAUDE.md`, `src/main/java/io/github/baevkir/sessionbot/CommandContext.java` (javadoc), `docs/superpowers/plans/2026-12-02-offline-context.md` (a note).

- [ ] **Step 1: Write** each item of the spec's Docs section.
- [ ] **Step 2: Run** `mvn -B -q clean test` — Expected: PASS.
- [ ] **Step 3: Commit** `docs: the follow-ups the 0.3.0 reviews named (#46)`.
