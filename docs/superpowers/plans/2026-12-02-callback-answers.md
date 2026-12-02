# Answer Every Callback Query — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every callback query the bot handles is answered once — when its dispatch ends or at a deadline from its arrival — unless the command answered it itself.

**Architecture:** An internal `CallbackAnswers` owns the per-tap deadline and the single answer; `TelegramUpdateHandler.handleUpdates` creates a `Pending` per update on arrival and settles it after the dispatch.

**Tech Stack:** Java 25, Reactor (`VirtualTimeScheduler`, `Disposable`), telegrambots `AnswerCallbackQuery`, Mockito, JUnit 5, AssertJ.

**Spec:** `docs/superpowers/specs/2026-12-02-callback-answers-design.md`

## Global Constraints

- One `AnswerCallbackQuery` per tap at most, with the query id only (no text); none for a non-callback update.
- Default deadline 3 seconds; property `sessionbot.telegram.callback-answer-timeout`.
- Existing `TelegramUpdateHandler` constructors keep compiling and behaving, plus the answering.
- Owner's Java rules: members public-first, nested types last; no one-letter identifiers (only `i`/`j` in a classic for loop); SLF4J without `ex.getMessage()` beside `ex`; short javadoc.
- Run Maven with `clean`. Commits carry no AI attribution; never stage `target/`, `.idea/`, `.DS_Store`.

## Review Focus

- A tap queued behind an update that closes the chat's stream (`takeUntil`): answered by its deadline, never twice.
- The deadline firing while the dispatch is still running, then the dispatch ending: one answer.
- A command whose own `AnswerCallbackQuery` names another query id: the tap is still answered.
- An error in the dispatch (auth refusal, command failure): answered, and the error still reaches `CommandsSessionBot`'s handlers.
- Existing handler tests that count executed calls now see the extra answers.

---

### Task 1: `CallbackAnswers`

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/CallbackAnswers.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/CallbackAnswersTest.java`

**Interfaces:**
- Produces:
  - `public final class CallbackAnswers` — `public CallbackAnswers(MessageExecutor messageExecutor, Duration timeout, Scheduler scheduler)`; `public Pending arrived(UpdateWrapper update)`.
  - nested `public static final class Pending` — `public UpdateWrapper update()`; `public void sent(List<? extends PartialBotApiMethod<?>> results)`; `public void settle()`.
  - The answer is `AnswerCallbackQuery.builder().callbackQueryId(id).build()`, executed through `messageExecutor.execute`; an `AtomicBoolean` makes it happen once; the deadline is `Mono.delay(timeout, scheduler)` subscribed in `arrived` and disposed in `settle`.

- [ ] **Step 1: Write the failing tests** (`MessageExecutor` mocked, `VirtualTimeScheduler`, timeout 3 s; a tap is `Fixtures.wrap(Fixtures.callbackUpdate(1, CHAT_ID, 100, "/order"))`, query id `cb-1`):
  - `aTapIsAnsweredOnceWhenSettled` — `settle()` twice → one `AnswerCallbackQuery` with id `cb-1`.
  - `aSlowTapIsAnsweredAtTheDeadline` — nothing at 2999 ms, one at 3000 ms, still one after `settle()`.
  - `aTapTheCommandAnsweredIsNotAnsweredAgain` — `sent(List.of(answer for cb-1))`, `settle()`, advance past the deadline → none.
  - `anotherQuerysAnswerDoesNotCount` — `sent(List.of(answer for "other"))`, `settle()` → one.
  - `aMessageOwesNoAnswer` — a message update, `settle()`, advance → none.

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -B -q clean test -Dtest=CallbackAnswersTest`
Expected: FAIL — compilation (`CallbackAnswers` does not exist).

- [ ] **Step 3: Implement `CallbackAnswers`.**

- [ ] **Step 4: Run them**

Run: the same. Expected: PASS, 5 tests.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/CallbackAnswers.java src/test/java/io/github/baevkir/sessionbot/internal/CallbackAnswersTest.java
git commit -m "feat: CallbackAnswers answers a tap once, when it is settled or at its deadline"
```

### Task 2: Answer every tap the handler sees

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandler.java`, `src/main/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotProperties.java`, `src/main/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotAutoConfiguration.java`
- Fixture: `src/test/java/io/github/baevkir/sessionbot/fixtures/EchoCommand.java`
- Tests: `internal/TelegramUpdateHandlerTest.java`, `autoconfigure/SessionBotAutoConfigurationTest.java`
- Docs: `README.md`, `CHANGELOG.md`, `CLAUDE.md`

**Interfaces:**
- Consumes: Task 1's `CallbackAnswers`, `Pending`.
- Produces:
  - `TelegramUpdateHandler`: a constructor with today's thirteen parameters plus `CallbackAnswers callbackAnswers` last; the thirteen-parameter one delegates with `new CallbackAnswers(messageExecutor, Duration.ofSeconds(3), Schedulers.boundedElastic())`. In `handleUpdates`: `.filter(...).map(callbackAnswers::arrived).concatMap(pending -> Mono.defer(...today's body over pending.update()...).doOnNext(outcome -> pending.sent(outcome.results())).doFinally(signal -> pending.settle()))`.
  - `SessionBotProperties.callbackAnswerTimeout`: `Duration`, default `Duration.ofSeconds(3)`, javadoc one line.
  - The auto-configuration passes `new CallbackAnswers(messageExecutor, properties.getCallbackAnswerTimeout(), Schedulers.boundedElastic())`.
  - `EchoCommand`: `@CommandMethod(arguments = "toast") public AnswerCallbackQuery toast(UpdateWrapper command)` returning an answer for `command.getUpdate().getCallbackQuery().getId()` with text `Saved`.

- [ ] **Step 1: Write the failing tests**
  - `TelegramUpdateHandlerTest` (helper `answers()` = the executed `AnswerCallbackQuery`s):
    - `aTapIsAnsweredAfterItsDispatch` — callback `/order?buy&book` → one answer for `cb-1`, executed last.
    - `aTypedCommandIsNotAnswered` — typed `/order?buy&book` → none.
    - `aCloseTapIsAnswered` — `closeTap(1, 300)` → one answer.
    - `aTapThatFailsIsStillAnswered` — `handler(DENY)`, callback `/order?buy&book` → `expectError(BotAuthException.class)`, one answer.
    - `aCommandThatAnswersTheTapIsNotAnsweredAgain` — callback `/echo?toast` → exactly one answer, its text `Saved`.
  - `SessionBotAutoConfigurationTest.callbackAnswerTimeoutBinds` — `callback-answer-timeout=5s` → `SessionBotProperties.getCallbackAnswerTimeout()` is 5 s; the default is 3 s.

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -B -q clean test -Dtest='TelegramUpdateHandlerTest,SessionBotAutoConfigurationTest'`
Expected: FAIL — compilation (`getCallbackAnswerTimeout`); after adding the property: the four answer tests fail (no answer is sent), `aTypedCommandIsNotAnswered` passes.

- [ ] **Step 3: Implement** the property, the constructor, the wiring in `handleUpdates`, the auto-configuration.

- [ ] **Step 4: Run the full suite**

Run: `mvn -B -q clean test`
Expected: PASS; fix any existing test that counted executed calls only if it now also sees the answers, and record each such change in the ledger.

- [ ] **Step 5: Docs**
  - README, after the paragraph on the 64-byte callback cap: Every button tap is answered, which stops the spinner Telegram shows on it: when the tap has been handled, or after `sessionbot.telegram.callback-answer-timeout` (3 s) if that takes longer. To show a toast or an alert, a command returns its own `AnswerCallbackQuery` for the tap (`command.getUpdate().getCallbackQuery().getId()`) before the timeout; it is then not answered again. Plus a configuration-table row: `sessionbot.telegram.callback-answer-timeout` | `3s` | How long a tap may take before it is answered anyway, so its button stops spinning.
  - CHANGELOG 0.3.0 → Added: **Every button tap is answered** (as above, with the property).
  - CLAUDE.md, core flow: each callback update is answered once by `CallbackAnswers` — after its dispatch or at the deadline from its arrival — unless the dispatch sent its own `AnswerCallbackQuery` for it.

- [ ] **Step 6: Commit**

```bash
git add src/main src/test README.md CHANGELOG.md CLAUDE.md
git commit -m "feat: every button tap is answered, after its dispatch or at the callback-answer timeout"
```
