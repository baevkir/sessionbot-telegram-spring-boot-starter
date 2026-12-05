# Re-ask Unconvertible Answers Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** An answer that does not convert to its parameter's type is dropped and the parameter asked again with the hint `param.invalid`, instead of failing the command.

**Architecture:** `CommandsDispatcher.rejectedAnswer` checks conversion after the options check and returns a `RejectedAnswer` carrying why; `reask` picks the hint from it. The conversion is the invocation's own `mapper.convertValue`.

**Tech Stack:** Java 25, Reactor, Jackson, JUnit 5, AssertJ, `StepVerifier`.

**Spec:** `docs/superpowers/specs/2026-12-05-reask-unconvertible-design.md`

## Global Constraints

- Labels: `param.invalid` = "Please enter a valid value for the field ''{0}''." (en), "Будь ласка, введіть коректне значення для поля ''{0}''." (uk), "Пожалуйста, введите корректное значение для поля ''{0}''." (ru); `BotLabels.invalidAnswer(CommandContext, String field)`.
- An answer outside the options keeps `param.notAnOption`, even when it would not convert either.
- Owner's Java rules: members public-first, nested types last; no one-letter identifiers (`i`/`j` loop indices excepted); short javadoc.
- Run Maven with `clean`. No AI attribution in commits; never stage build output or IDE/OS files.

## Review Focus

- The null marker (or an empty answer) on a required parameter: not a conversion failure; it stays a missing answer, asked with `param.missing` as today. `theNullMarkerStaysMissing`.
- A `String` parameter: every answer converts, so nothing changes. `aStringAnswerIsNeverInvalid`.
- An `@OnCallback` handler's `@Parameter` gets the same re-ask. `anActionsParameterIsAskedAgain`.

---

### Task 1: Re-ask an unconvertible answer

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/CommandsDispatcher.java` (`rejectedAnswer`, `reask`, `RejectedAnswer`), `i18n/BotLabels.java`, `src/main/resources/sessionbot-labels.properties`, `_uk`, `_ru`
- Docs: `README.md` (the `## Parameters` paragraph on answers outside the options), `CHANGELOG.md` (0.4.0 Changed), `CLAUDE.md` (the `rejectedAnswer` sentence under "Parameter renderers")
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandlerTest.java`, `ActionCommandTest`, `i18n/BotLabelsTest`

**Interfaces:**
- Produces: `public record RejectedAnswer(int index, ParameterDescriptor parameter, boolean anOption)` — `anOption` true when the answer is outside the options, false when it does not convert; `BotLabels.invalidAnswer(CommandContext ctx, String field)`.

- [ ] **Step 1: Write the failing tests.** In `TelegramUpdateHandlerTest`, through `handler(ALLOW).handleUpdates(...)` and its `texts(...)` helper, with `OrderCommand`'s `qty&{count}` (`Long`) and `schedule&{date}` (`LocalDate`):
  - `aTypedAnswerThatDoesNotConvertIsAskedAgain`: `/order?qty`, then a typed `abc`, then a typed `5` → a prompt containing `"count"`, then one containing `"Please enter a valid value"`, then `"qty:5"` (the fixture's reply text; read `OrderCommand.qty` for the exact text).
  - `anOpeningAnswerThatDoesNotConvertIsAskedAgain`: `/order?schedule&2026-13-45`, then a typed `2026-06-02` → a hint containing `"Please enter a valid value"`, then the command's reply.
  - `theNullMarkerStaysMissing`: `/order?qty&null` → a prompt containing `"Please provide the field"`, not the new hint.
  - `aStringAnswerIsNeverInvalid`: `/order?buy`, then a typed `!!!` → the command's reply, no hint.
  - `anOutsideOptionKeepsItsHint`: the existing `aTypedAnswerOutsideTheOptionsIsAskedAgain` still passes (no change).
  - `ActionCommandTest.anActionsParameterIsAskedAgain`: a fixture action with a `@Parameter("count") Long count` (add `@CallbackAction("ct") record CountList(long listId)` and `BoardActions.count(CountList action, @Parameter("count") Long count)` replying `"count:<listId>:<count>"`): `/ct?7`, reply `abc` → `process` returns a prompt and the state is `progress`; reply `3` → `"count:7:3"`.
  - `BotLabelsTest.invalidAnswerIsTranslated`: en, uk, ru as in Global Constraints, with the field filled in.
- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='TelegramUpdateHandlerTest,ActionCommandTest,BotLabelsTest'` — Expected: FAIL (compilation: `invalidAnswer` does not exist).
- [ ] **Step 3: Implement.** In `rejectedAnswer`, per checked candidate: `parameterOptions.accepts(...)` false → `new RejectedAnswer(index, parameter, true)`; else `!converts(answer, parameter)` → `new RejectedAnswer(index, parameter, false)`; else not rejected. `converts` is true for an empty answer and the null marker (the invocation treats both as missing), else whether `mapper.convertValue(answer, type)` throws no `IllegalArgumentException`. `reask` uses `labels().notAnOption` when `anOption`, else `labels().invalidAnswer`.
- [ ] **Step 4: Run** `mvn -B -q clean test` — Expected: PASS.
- [ ] **Step 5: Docs** as listed.
- [ ] **Step 6: Commit** `feat: an answer that does not convert is asked again (#49)`.
