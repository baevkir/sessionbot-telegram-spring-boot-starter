# Template Checks Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A `@CommandMethod` template that does not fit its method, or ties with another method of the command, fails startup naming the command and the method.

**Architecture:** A package-private `TemplateChecks.check(commandId, methods)` runs over `MethodMatcher.create`'s descriptors when `CommandsDispatcher` is built for a `@BotCommand` (so at startup), before `ParameterOptions`. It uses `MethodMatcher`'s scoring rule, exposed package-private, so the check cannot drift from the matching.

**Tech Stack:** Java 25, Spring Boot 4.1, JUnit 5, AssertJ, `ApplicationContextRunner`.

**Spec:** `docs/superpowers/specs/2026-12-05-template-checks-design.md`

## Global Constraints

- Messages: `Command '<id>', method <name>: …`; a tie: `Command '<id>', methods <first> and <second>: …`, with both templates and example answers.
- Only `@BotCommand` dispatchers are checked; `CommandsDispatcher.forAction` is not.
- Owner's Java rules: members public-first, nested types last; no one-letter identifiers (`i`/`j` loop indices excepted); short javadoc.
- Run Maven with `clean`. No AI attribution in commits; never stage build output or IDE/OS files.

## Review Focus

- A command with a default method (`@CommandMethod` with no arguments) and a placeholder-only method (`{a}`): no tie, since the default wins on no answers. `aDefaultMethodBreaksTheTieOnNoAnswers`.
- Templates with equal scores tie only when one answer count fits both. `aLiteralPastTheShorterTemplateDoesNotTie`.
- The library's existing fixtures (`OrderCommand`, `EchoCommand`, …) keep starting: the whole suite.

---

### Task 1: Template checks

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/TemplateChecks.java`
- Modify: `internal/MethodMatcher.java` (package-private `static int score(List<String> template)`; `isPlaceHolder` package-private), `internal/CommandsDispatcher.java` (the `@BotCommand` constructor runs the checks)
- Docs: `README.md` (one paragraph in `## Parameters`), `CHANGELOG.md` (0.4.0 Added), `CLAUDE.md` (one line under "Command dispatch")
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/TemplateChecksTest.java`, `autoconfigure/SessionBotAutoConfigurationTest` (one test)

**Interfaces:**
- Produces: `static void check(String commandId, Collection<MethodDescriptor> methods)`, throwing `IllegalStateException`; `MethodMatcher.score(List<String>)` = 10 per literal − 1 per placeholder.

- [ ] **Step 1: Write the failing tests.** Fixture commands nested in `TemplateChecksTest`, checked through `TemplateChecks.check(id, MethodMatcher.create(command).getMethods())`:
  - `aPlaceholderWithoutAParameterFails`: `"buy&{product}"`, `buy(User from)` → message contains `"Command 'unbound', method buy"` and `"{product}"`.
  - `aParameterWithoutAPlaceholderFails`: `"buy"`, `buy(@Parameter("product") String product)` → contains `"product"`; a default method taking `@Parameter("x")` fails too.
  - `theSameShapeFails`: `"{a}&{b}"` and `"{c}&{d}"` → contains both method names and both templates.
  - `crossedLiteralsTie`: `"x&{a}"` and `"{b}&y"` → contains `"x&y"`.
  - `aDefaultMethodBreaksTheTieOnNoAnswers`: a default method plus `"{a}"` → passes; a default plus `"{a}"` plus `"{b}"` → fails.
  - `differentScoresDoNotTie`: `"buy&{p}"` and `"{q}&{r}"`; `"{a}"` and `"{a}&{b}"` → pass.
  - `aLiteralPastTheShorterTemplateDoesNotTie`: `"{a}"` (score −1) and a template of score −1 with a literal at index 1 (`"{b}&x"` plus nine more placeholders) → passes, since the literal needs two answers and `"{a}"` takes one.
  - `distinctLiteralsPass`: `"buy&{p}"` and `"sell&{p}"` → passes.
  - `SessionBotAutoConfigurationTest.aBadTemplateFailsStartup`: `activeRunner` with a `@BotCommand` bean whose placeholder has no `@Parameter` → `hasFailed()`, the root cause's message contains the command id and the method.
- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='TemplateChecksTest,SessionBotAutoConfigurationTest'` — Expected: FAIL (compilation: `TemplateChecks` does not exist).
- [ ] **Step 3: Implement** `TemplateChecks` (placeholders in template order; a tie as the spec's check 3: equal `score`, literals agree where both have one, `count = max(last literal + 1 of either, hasDefault ? 1 : 0)` not over the shorter template's size; example answers: each position's literal, else `…`), `MethodMatcher.score`, and the `CommandsDispatcher` call in the `@BotCommand` constructor's delegation.
- [ ] **Step 4: Run** `mvn -B -q clean test` — Expected: PASS.
- [ ] **Step 5: Docs** as listed; the CHANGELOG notes that a bot with such a template no longer starts.
- [ ] **Step 6: Commit** `feat: @CommandMethod templates are checked at startup (#48)`.
