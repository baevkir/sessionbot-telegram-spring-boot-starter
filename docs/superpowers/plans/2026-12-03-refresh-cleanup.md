# Refresh Cleanup — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A conversation rebuilt by `refreshContext` still deletes the prompts and answers from before the refresh when it closes.

**Architecture:** `ConversationState.refresh(update)` carries the old state's question messages and updates into the fresh one; `TelegramUpdateHandler.fold` calls it.

**Tech Stack:** Java 25, Reactor, JUnit 5, AssertJ, Mockito.

**Spec:** `docs/superpowers/specs/2026-12-03-refresh-cleanup-design.md`

## Global Constraints

- After a refresh the answers are only the opening command's plus the refresh update's pending ones, as today.
- Owner's Java rules: members public-first; no one-letter identifiers; short javadoc.
- Run Maven with `clean`. Commits carry no AI attribution; never stage build output or IDE/OS files.

## Review Focus

- Two refreshes in a row: nothing is deleted twice, nothing is lost.
- A refresh button on the opening card: the card is the refresh update's callback message, so it is deleted at close — as today.
- A rejected answer (#44) after a refresh, and `getOpeningCallbackMessage()` after a refresh.

---

### Task 1: `ConversationState.refresh`

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/ConversationState.java` (after `addUpdate`), `src/main/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandler.java` (`fold`)
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/ConversationStateTest.java`, `TelegramUpdateHandlerTest.java`
- Docs: `CHANGELOG.md` (0.3.0, Changed: a refreshed command now deletes the prompts and answers from before the refresh when it closes)

**Interfaces:**
- Produces: `public ConversationState refresh(UpdateWrapper update)` — `forCommand(getCommandUpdate())`, then the old question messages and updates added in order, then `addUpdate(update)`.

- [ ] **Step 1: Write the failing tests**
  - `ConversationStateTest.refreshKeepsWhatTheCloseCleansUp` — from `commandWrapper("/order?size&xl")` with `addUpdate(answerWrapper(2, 101, "a"))` and `addQuestionMessage(message(CHAT_ID, 1001, "ask"))`, `refresh(answerWrapper(3, 1001, "#refreshContext"))` → `getAnswers()` is `["size", "xl"]`, `getQuestionMessages()` holds 1001, `getUpdates()` holds update 2 then update 3, `getCurrentUpdate()` is update 3.
  - `TelegramUpdateHandlerTest.aRefreshedCommandDeletesWhatCameBeforeTheRefresh` — the mocked client answers each call with a new message id (1001, 1002, …); updates: typed `/order?note` (100), typed `first` (101), a callback on 1002 with `CommandBuilder.create().refreshContext().build()`, typed `second` (102), a callback on 1004 with `CommandBuilder.create().skipAnswer(2).build()` → completes with `note:second/null`, and the deleted ids include 1001, 101, 1002, 1003, 102, 1004.
- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='ConversationStateTest,TelegramUpdateHandlerTest'` — Expected: FAIL, compilation (`refresh`); then, with `refresh` declared as today's rebuild, the two tests fail on what is kept or deleted.
- [ ] **Step 3: Implement** `refresh` and use it in `fold`.
- [ ] **Step 4: Run** `mvn -B -q clean test` — Expected: PASS.
- [ ] **Step 5: CHANGELOG, then commit** `fix: a refreshed command deletes the prompts and answers from before the refresh (#42)`.
