# Prompt HTML and Blank Token — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Date and time prompts render their escaped text as HTML (#41); a blank token or bot username keeps the bot offline, through one public condition (#45).

**Architecture:** Two independent fixes: the two renderers set the parse mode; a `SpringBootCondition` behind a public `@ConditionalOnSessionBot` replaces `@ConditionalOnProperty` in both auto-configurations.

**Tech Stack:** Java 25, Spring Boot 4.1 conditions, telegrambots `ParseMode`, JUnit 5, AssertJ, `ApplicationContextRunner`.

**Spec:** `docs/superpowers/specs/2026-12-03-prompt-html-and-blank-token-design.md`

## Global Constraints

- A value counts as set when it has text and is not `false` (case-insensitive), for both `sessionbot.telegram.token` and `sessionbot.telegram.bot-username`.
- Owner's Java rules: members public-first; no one-letter identifiers; short javadoc.
- Run Maven with `clean`. Commits carry no AI attribution; never stage `target/`, `.idea/`, `.DS_Store`.

## Review Focus

- A date or time prompt whose label override contains `<` or `&`: now parsed as HTML (as the text and boolean prompts already are).
- Property values with surrounding whitespace (`" token "`): set, as before.
- An app that already used `@ConditionalOnProperty` on the two properties: unchanged for non-blank values.

---

### Task 1: Date and time prompts as HTML (#41)

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/render/DateParameterRenderer.java`, `TimeParameterRenderer.java`, `ParameterRequest.java` (javadoc on `text`)
- Test: `src/test/java/io/github/baevkir/sessionbot/render/DateParameterRendererTest.java`, `TimeParameterRendererTest.java`

- [ ] **Step 1: Write the failing tests** — `DateParameterRendererTest.thePromptIsSentAsHtml` and `TimeParameterRendererTest.thePromptIsSentAsHtml`: a first render (no current update) of a request with text `Q&amp;A` → a `SendMessage` whose `getParseMode()` is `ParseMode.HTML` and whose text contains `Q&amp;A`.
- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='DateParameterRendererTest,TimeParameterRendererTest'` — Expected: FAIL, the parse mode is `null`.
- [ ] **Step 3: Implement** — `.parseMode(ParseMode.HTML)` on both prompts; `ParameterRequest.text` javadoc: `/** The prompt's text, already HTML-escaped: send it with {@code ParseMode.HTML}. */`.
- [ ] **Step 4: Run** the same — Expected: PASS.
- [ ] **Step 5: Commit** `fix: date and time prompts are sent as HTML, so an escaped name reads right (#41)`.

### Task 2: A blank token is no token (#45)

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/autoconfigure/ConditionalOnSessionBot.java` (public annotation, `@Target({TYPE, METHOD})`, `@Retention(RUNTIME)`, `@Documented`, `@Conditional(OnSessionBotCondition.class)`), `OnSessionBotCondition.java` (package-private `SpringBootCondition`; outcome messages name the two properties)
- Modify: `SessionBotAutoConfiguration.java` (`@ConditionalOnSessionBot` instead of `@ConditionalOnProperty`), `SessionBotOfflineAutoConfiguration.java` (the nested class of `TelegramNotConfigured` carries `@ConditionalOnSessionBot`)
- Test: `src/test/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotOfflineAutoConfigurationTest.java`
- Docs: `README.md` ("Without a token": a blank value counts as not set; recommend `@ConditionalOnSessionBot`), `CHANGELOG.md` (Added: the annotation; Changed: a blank token or bot username keeps the bot offline), `CLAUDE.md` (the wiring note)

- [ ] **Step 1: Write the failing tests** in `SessionBotOfflineAutoConfigurationTest` (each with the mocked `TelegramClient` and `TelegramBotsLongPollingApplication` beans, so an online context would not reach the network):
  - `aBlankTokenIsOffline` — `token=   `, `bot-username=test-bot` → `MessageSender` is `OfflineMessageSender`, no `CommandsSessionBot`.
  - `aBlankBotUsernameIsOffline` — `token=test-token`, `bot-username=` → the same.
  - `falseIsOffline` — `token=false`, `bot-username=test-bot` → the same.
  - `conditionalOnSessionBotFollowsTheBot` — a user configuration with a `@ConditionalOnSessionBot` `String` bean: present with both properties set, absent with `token=   `.
- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest=SessionBotOfflineAutoConfigurationTest` — Expected: FAIL, compilation (`ConditionalOnSessionBot`); then, with the annotation declared over a condition that still mirrors `@ConditionalOnProperty`, the two blank tests fail (online) and `falseIsOffline` passes.
- [ ] **Step 3: Implement** the condition and wire both auto-configurations.
- [ ] **Step 4: Run** `mvn -B -q clean test` — Expected: PASS.
- [ ] **Step 5: Docs, then commit** `fix: a blank token or bot username keeps the bot offline; @ConditionalOnSessionBot for app code (#45)`.
