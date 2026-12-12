# Answers Addressed by Position Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** An answer goes to the position its prompt, its reply or an `#at:i` button names, so answers come in any
order and an answer once given can be changed, while the conversation keeps the others.

**Architecture:** `ConversationState` keeps its answers as a list with `null` gaps, and records each prompt with the
parameter it asked (`AskedParameter`). It offers a provisional view of where the pending answers go. At the start of
`DispatcherBotCommand.process`, `CommandsDispatcher.place` writes them for good: it resolves the prompt's parameter
by name in the method the committed answers match, ignores a stale or out-of-range position, turns an answerless tap
into a request to ask, and starts a new branch when a fork's literal changes. A step records the parameter it asks,
so the prompts it sends remember it.

**Tech Stack:** Java 25, Spring Boot 4.1, Reactor, Lombok, JUnit 5, AssertJ, Mockito, StepVerifier, Maven.

**Spec:** `docs/superpowers/specs/2026-12-11-answer-positions-design.md`

## Global Constraints

- Run the tests with `mvn -q -B test -Dtest=<Class>` per step, and `mvn -B clean verify` at the end of each task.
  The compiler fails on any warning.
- No one-letter identifiers except a classic `for` index. Order class members public-first, with nested records
  last. Javadoc and comments are one or two sentences and say what or why, never how.
- A bot that answers in order sees no change; callback data of prompts does not grow.
- Wire constant `CommandConstants.ANSWER_POSITION_DYNAMIC_PARAM = "at"`, a zero-based template index, the same index
  as `skip:<index>` and `ParameterRequest.getIndex()`.
- An ignored position (out of range or a stale prompt) is logged at DEBUG, never with a toast.
- Commits have no AI attribution trailer. Stage every new code file. Never stage `target/`, `.idea/` or `.DS_Store`.

## Review Focus

1. A group member's reply to their own older prompt should change that answer, as a private reply does (Task 3,
   `TelegramUpdateHandlerGroupTest.aReplyToAnOlderOwnPromptChangesItsAnswer`).
2. A skip button tapped on an older optional prompt should skip that parameter, not the one asked now (Task 3,
   `aSkipOnAnOlderPromptSkipsItsOwnParameter`).
3. A record component (#138) should change through its older prompt like any `@Parameter` (Task 3,
   `aRecordComponentChangesThroughItsOlderPrompt`).
4. Two ephemeral prompts in one group conversation should be told apart by their ephemeral ids (Task 2,
   `ephemeralPromptsAreToldApart`).
5. Text typed after calendar navigation on an older prompt should answer the current question (Task 2,
   `anEditedPromptDoesNotBecomeTheLatest`).

---

### Task 1: `#at:i` on the wire

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/CommandConstants.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/CommandBuilder.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/DynamicParameters.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/CommandBuilderTest.java`, `src/test/java/io/github/baevkir/sessionbot/DynamicParametersTest.java`

**Interfaces:**
- Produces: `CommandConstants.ANSWER_POSITION_DYNAMIC_PARAM = "at"`; `CommandBuilder at(int position)`;
  `OptionalInt DynamicParameters.getAnswerPosition()`.

- [ ] **Step 1: Write the failing tests**

```java
// CommandBuilderTest
@Test
void atAddressesThePosition() {
    assertThat(CommandBuilder.create().at(2).addAnswer("2026-12-24").build()).isEqualTo("2026-12-24#at:2");
    assertThat(CommandBuilder.create().at(2).build()).isEqualTo("#at:2");
}

@Test
void aNegativePositionFails() {
    assertThatThrownBy(() -> CommandBuilder.create().at(-1)).isInstanceOf(IllegalArgumentException.class);
}

// DynamicParametersTest
@Test
void theAnswerPositionIsReadFromAt() {
    assertThat(DynamicParameters.create(Map.of("at", "2")).getAnswerPosition()).hasValue(2);
    assertThat(DynamicParameters.empty().getAnswerPosition()).isEmpty();
    assertThat(DynamicParameters.create(Map.of("at", "x")).getAnswerPosition()).isEmpty();
    assertThat(DynamicParameters.create(Map.of("at", "-1")).getAnswerPosition()).isEmpty();
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -q -B test -Dtest='CommandBuilderTest,DynamicParametersTest'`
Expected: compilation fails, because `at` and `getAnswerPosition` do not exist.

- [ ] **Step 3: Implement**

`at(int position)` adds the `at` param with the decimal position and throws `IllegalArgumentException` below 0.
`getAnswerPosition()` is empty when the param is missing, is not an integer, or is negative. Javadoc on both in one
line each: the position the button's answers start at, or without answers the position to ask again.

- [ ] **Step 4: Run them to see them pass**

Run: `mvn -q -B test -Dtest='CommandBuilderTest,DynamicParametersTest'`
Expected: BUILD SUCCESS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/CommandConstants.java src/main/java/io/github/baevkir/sessionbot/CommandBuilder.java src/main/java/io/github/baevkir/sessionbot/DynamicParameters.java src/test/java/io/github/baevkir/sessionbot/CommandBuilderTest.java src/test/java/io/github/baevkir/sessionbot/DynamicParametersTest.java
git commit -m "feat: an #at:i dynamic parameter addresses an answer's position (#139)"
```

---

### Task 2: The conversation keeps answers by position and prompts by parameter

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/AskedParameter.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/ConversationState.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/GroupChats.java` (make `tappedPrompt(UpdateWrapper)` and `repliedToRef(Message)` package-private, unchanged otherwise)
- Modify: `src/main/java/io/github/baevkir/sessionbot/CommandContext.java` (javadoc of `getAnswers()` only)
- Modify: `src/test/java/io/github/baevkir/sessionbot/fixtures/Fixtures.java` (add `replyUpdate`)
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/ConversationStateTest.java`

**Interfaces:**
- Consumes: `DynamicParameters.getAnswerPosition()` (Task 1).
- Produces:
  - `public record AskedParameter(String name, int position)`: the parameter a prompt asks, by name and by
    template position.
  - In `ConversationState`:
    - `public record Prompt(MessageRef ref, AskedParameter asked)`, nested and last in the class; `asked` is
      `null` for a prompt that asks no parameter.
    - `List<String> getAnswers()`: the committed answers, with the pending ones at their provisional position.
    - `List<String> getCommittedAnswers()`. Both lists are unmodifiable, may hold `null` for a gap, and have
      trailing gaps trimmed.
    - `Optional<Prompt> answeredPrompt()`: the prompt the current update taps or replies to.
    - `Optional<Prompt> latestPrompt()`: the prompt sent last as a new message.
    - `ConversationState asking(AskedParameter asked)`: the parameter the current step asks; `null` for none.
    - `ConversationState write(int position, List<String> values)`: puts `values` from `position` on, replacing
      what is there, and consumes the pending answers.
    - `ConversationState replaceAnswers(List<String> answers)` consumes the pending answers too.
    - `ConversationState dropPending()`.
    - `ConversationState clearAnswer(int position)`.
    - `ConversationState clearAnswers()`.
    - `ConversationState requestAsk(int position)`.
    - `OptionalInt getRequestedPosition()`, reset by `addUpdate`.
    - `fillAnswers(int count, String filler)` now fills each gap below `count`.
    - `commitPendingAnswers(boolean)` and `dropAnswersFrom(int)` keep working on the new storage until Task 3
      removes them. Commit writes at the provisional position, and a skip writes `""` there.
  - `Fixtures.replyUpdate(int updateId, long chatId, int messageId, String text, int repliedToMessageId)`: a
    private-chat message replying to the bot's message `repliedToMessageId`.

- [ ] **Step 1: Write the failing tests** (new nested class `Positions` in `ConversationStateTest`)

Each test builds the same conversation with a helper `noteConversation()`:
- `ConversationState.forCommand(Fixtures.commandWrapper("/order?note"))`;
- `asking(new AskedParameter("required", 1))`, then `addQuestionMessage(Fixtures.message(CHAT_ID, 1001, "q"))`;
- `addUpdate(Fixtures.wrap(Fixtures.messageUpdate(2, CHAT_ID, 101, "first")))`, then `write(1, getPendingArguments())`;
- `asking(new AskedParameter("optional", 2))`, then `addQuestionMessage(Fixtures.message(CHAT_ID, 1002, "q"))`.

| Test | Then | Expect `getAnswers()` |
|---|---|---|
| `aTapOnAnOlderPromptAnswersItsPosition` | `addUpdate(answerWrapper(3, 1001, "changed"))` | `["note", "changed"]` |
| `aReplyToAnOlderPromptAnswersItsPosition` | `addUpdate(wrap(replyUpdate(3, CHAT_ID, 102, "changed", 1001)))` | `["note", "changed"]` |
| `typedTextAnswersTheLatestPrompt` | `addUpdate(wrap(messageUpdate(3, CHAT_ID, 102, "second")))` | `["note", "first", "second"]` |
| `aTapOnAMessageThatIsNoPromptAnswersTheLatestPrompt` | `addUpdate(answerWrapper(3, 555, "second"))` | `["note", "first", "second"]` |
| `anAtComesBeforeThePrompt` | `addUpdate(answerWrapper(3, 1001, "v#at:2"))` | `["note", "first", "v"]` |
| `anEditedPromptDoesNotBecomeTheLatest` | `asking(new AskedParameter("required", 1))`, `addQuestionMessage(message(CHAT_ID, 1001, "edited"))`, then typed `"second"`; also `latestPrompt().map(Prompt::asked)` | `["note", "first", "second"]`; `latestPrompt()` holds `new AskedParameter("optional", 2)` |

Further tests:

- `gapsAreNullAndTrailingGapsTrimmed`: `noteConversation().write(4, List.of("x"))` gives
  `Arrays.asList("note", "first", null, null, "x")`. Then `clearAnswer(4)` gives `["note", "first"]`.
- `anOpeningTapsPositionShiftsItsAnswers`: `forCommand(Fixtures.buttonCommandWrapper("/order?pen#at:1"))` gives
  `Arrays.asList(null, "pen")`.
- `withoutAPositionedPromptAnswersFillTheFirstGap`: on that conversation, a typed `"buy"` gives `["buy", "pen"]`.
- `fillAnswersFillsGapsBelowTheCount`: `forCommand(buttonCommandWrapper("/mv?7#at:1")).fillAnswers(2, "null")`
  gives `["null", "7"]`.
- `aRefreshKeepsThePrompts`: `noteConversation().refresh(answerWrapper(3, 1001, "#refreshContext"))`, then
  `answeredPrompt()` holds `new AskedParameter("required", 1)`.
- `ephemeralPromptsAreToldApart`: a group ephemeral conversation records `Fixtures.ephemeralMessage(<group chat id>, 7, alice())`
  as `("a", 0)` and `ephemeralMessage(CHAT, 8, alice())` as `("b", 1)`. A `groupEphemeralTapUpdate` on 7 gives
  `answeredPrompt()` holding `("a", 0)`.

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -q -B test -Dtest=ConversationStateTest`
Expected: compilation fails, because `AskedParameter`, `asking`, `write` and `Fixtures.replyUpdate` do not exist.

- [ ] **Step 3: Implement**

Answers are an `ArrayList<String>` with `null` gaps. Prompts are a `List<Prompt>` next to `questionMessages`:
- `addQuestionMessage` still appends to `questionMessages` (deletion is unchanged);
- it adds a `Prompt(ref, asking)` only when no prompt has that ref yet;
- a message whose ref cannot be made is no prompt.

`answeredPrompt()` takes the ref of the current update's tap (`GroupChats.tappedPrompt`) or of its reply
(`repliedToRef`), and looks it up among the prompts.

The provisional position of the pending answers is the first of these that applies:
1. the current update's `at`;
2. the answered prompt's `asked.position()`;
3. the first gap, if the answered prompt asks nothing;
4. the latest prompt's `asked.position()`;
5. the first gap.

`forCommand` places the opening answers from its `at`, else 0. `refresh` copies the prompts. Update the javadoc of
`CommandContext.getAnswers()` to say that a position not answered yet is `null`.

- [ ] **Step 4: Run the class, then the suite**

Run: `mvn -q -B test -Dtest=ConversationStateTest`, then `mvn -q -B test`
Expected: BUILD SUCCESS both times. No other test changes: until Task 3 no step records an asked parameter, so every
prompt asks nothing and pending answers land at the end, as before.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/AskedParameter.java src/main/java/io/github/baevkir/sessionbot/internal/ConversationState.java src/main/java/io/github/baevkir/sessionbot/internal/GroupChats.java src/main/java/io/github/baevkir/sessionbot/CommandContext.java src/test/java/io/github/baevkir/sessionbot/fixtures/Fixtures.java src/test/java/io/github/baevkir/sessionbot/internal/ConversationStateTest.java
git commit -m "feat: a conversation keeps its answers by position and its prompts by parameter (#139)"
```

---

### Task 3: The dispatcher places each answer and the step records what it asks

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/MethodMatcher.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/CommandsDispatcher.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/DispatcherBotCommand.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/MethodCommand.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/ActionCommand.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/ConversationState.java` (remove `commitPendingAnswers`, `dropAnswersFrom`)
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandlerTest.java`, `TelegramUpdateHandlerGroupTest.java`, `ActionCommandTest.java`, `MethodMatcherTest.java`

**Interfaces:**
- Consumes: everything Task 2 produces.
- Produces:
  - In `MethodMatcher`:
    - `Optional<MethodDescriptor> matching(List<String> answers)`: the best template match, the default method
      for no answers, never the fallback.
    - `getMatchingMethod(CommandContext)` becomes `matching(context.getAnswers()).or(this::getFallback)`.
    - `int longestTemplate()`.
  - In `CommandsDispatcher`:
    - `void place(ConversationState conversation)`.
    - `InvocationResult invoke(CommandContext context, OptionalInt requestedPosition)`;
      `invoke(CommandContext)` delegates with `OptionalInt.empty()`.
    - `AskedParameter InvocationResult.getAskedParameter()`: `null` for the "no method matches" prompt.

- [ ] **Step 1: Write the failing tests**

All end-to-end tests in `TelegramUpdateHandlerTest` stub sends the way `aRefreshedCommandDeletesWhatCameBeforeTheRefresh`
does, so prompts get ids 1001, 1002, … in order. `texts(...)` collects the sent texts. "Asks X" means
`expectNextMatches(text -> text.contains("'X'"))`.

| Test | Updates | Expected texts |
|---|---|---|
| `aTapOnAnOlderPromptChangesItsAnswer` | `/order?note`; typed `first`; tap 1001 `changed`; typed `second` | asks required, asks optional, asks optional, `note:changed/second` |
| `aReplyToAnOlderPromptChangesItsAnswer` | `/order?note`; typed `first`; `replyUpdate(…, "changed", 1001)`; typed `second` | as above |
| `anAtButtonAnswersItsPosition` | `/order?note`; tap 555 `CommandBuilder.create().at(2).addAnswer("later").build()`; typed `first` | asks required, asks required, `note:first/later` |
| `anAtButtonWithoutAnAnswerAsksItsPositionAgain` | `/order?note&first`; tap 555 `create().at(1).build()`; typed `changed`; typed `second` | asks optional, asks required, asks optional, `note:changed/second` |
| `aTapWithoutAnswersOnAnOlderPromptAsksItsParameter` | `/order?note`; typed `first`; tap 1001 `create().addParam("page", "2").build()`; typed `changed`; typed `second` | asks required, asks optional, asks required, asks optional, `note:changed/second` |
| `aRejectedAnswerIsAskedAloneKeepingTheOthers` | `/order?book&nope&3`; typed `p1` | asks plan (the `param.notAnOption` text), `book:p1/3` |
| `anAtBeyondTheTemplatesIsIgnored` | `/order?note`; tap 555 `create().at(9).addAnswer("x").build()`; typed `first`; typed `second` | asks required, asks required, asks optional, `note:first/second` |
| `anOpeningTapsPositionLeavesAGapTheNextAnswerFills` | `callbackUpdate(1, CHAT_ID, 555, "/order?pen#at:1")`; typed `buy` | the `command.unsupportedOptions` text, `buy:pen` |
| `aSkipOnAnOlderPromptSkipsItsOwnParameter` | `/order?pack`; typed `box`; tap 1001 `create().skipAnswer(1).build()`; typed `5` | asks label, asks weight, asks weight, `pack:-/5` |
| `aRecordComponentChangesThroughItsOlderPrompt` | `/order?deliver`; typed `Main`; tap 1001 `Elm`; typed `12` | asks street, asks house, asks house, `deliver:Elm/12` |

Group, action and matcher tests:

- `TelegramUpdateHandlerGroupTest.aReplyToAnOlderOwnPromptChangesItsAnswer`:
  - updates: `groupMessageUpdate(1, 100, alice(), "/order?note")`; `groupReplyUpdate(2, 101, alice(), "first", 500)`;
    `groupReplyUpdate(3, 102, alice(), "changed", 500)`; `groupReplyUpdate(4, 103, alice(), "second", 502)`;
  - expect: the last sent text is `note:changed/second`. The prompts are 500 (required), 501 (optional) and 502
    (optional again).
- `ActionCommandTest.anOpeningTapWithAPositionIsStale`: a tap of `/mv?7#at:1` gets the `action.stale` toast and
  runs nothing.
- `MethodMatcherTest`:
  - `matchingNeverGivesTheFallback`: a command with a `@CommandFallback` and answers no template matches gives an
    empty `matching(...)`;
  - `theLongestTemplateCountsItsParts`: OrderCommand gives 5 (`send&{carrier}&{name}&{street}&{house}`).

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -q -B test -Dtest='TelegramUpdateHandlerTest,TelegramUpdateHandlerGroupTest,ActionCommandTest,MethodMatcherTest'`
Expected: compilation fails on `matching` and `longestTemplate`. Once those are stubbed, the new end-to-end tests
fail with today's in-order behaviour. For example, `aTapOnAnOlderPromptChangesItsAnswer` ends with
`note:first/changed`.

- [ ] **Step 3: Implement**

`place(conversation)`, with `current = methodMatcher.matching(conversation.getCommittedAnswers())`:

```
if the conversation has no update after its command: return      (forCommand placed the opening answers)
pending = conversation.getPendingArguments(); dyn = the current update's dynamic params
target  = position by the spec's rules, where a prompt's (or the latest prompt's) asked parameter resolves to
          current's placeholder index of its name (current absent: its recorded position; current present but
          without the name: stale → none); an at ≥ longestTemplate() → none; nothing positioned → the first gap
if pending is empty:
    refreshContext → dropPending()                                 (a refresh asks as a fresh command does)
    else skip index (parsed from skip:<i>) below longestTemplate() → write(i, [""])
    else if the update has an at or answers a prompt, and target is present → requestAsk(target)
    else dropPending()
else if target is none → dropPending(), DEBUG "ignored"
else write(target, pending)
```

Other changes:
- **`invoke(context, requested)`.** When `requested` is an answer parameter's placeholder index in the matched
  method, ask that parameter even if it is answered. Otherwise run `unanswered` as today. Set
  `InvocationResult.askedParameter` to the asked parameter's name and placeholder index.
- **`DispatcherBotCommand.process`.**
  - Call `place` first, before `rejectedAnswer`.
  - `dispatch` passes `conversation.getRequestedPosition()` to `invoke`, drops the `commitPendingAnswers` call,
    and on a prompt calls `asking(invocationResult.getAskedParameter()).startProgress()`.
  - `reask` calls `clearAnswer(rejected.index()).asking(new AskedParameter(rejected.parameter().getName(), rejected.index())).startProgress()`.
- **`MethodCommand`** checks `getCommittedAnswers().size() > mostParameters` and calls `clearAnswers()`.
- **`ActionCommand`** is stale when its opening update has an answer position.
- **`ConversationState`**: remove `commitPendingAnswers` and `dropAnswersFrom`.

- [ ] **Step 4: Run the classes, then the suite**

Run: `mvn -q -B test -Dtest='TelegramUpdateHandlerTest,TelegramUpdateHandlerGroupTest,ActionCommandTest,MethodMatcherTest'`, then `mvn -B clean verify`
Expected: BUILD SUCCESS. A suite test that expected a rejected answer to drop the answers after it now fails. Rule on
each one against the spec (a rejected answer is asked again alone), update its expectation, and ledger it.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/MethodMatcher.java src/main/java/io/github/baevkir/sessionbot/internal/CommandsDispatcher.java src/main/java/io/github/baevkir/sessionbot/internal/DispatcherBotCommand.java src/main/java/io/github/baevkir/sessionbot/internal/MethodCommand.java src/main/java/io/github/baevkir/sessionbot/internal/ActionCommand.java src/main/java/io/github/baevkir/sessionbot/internal/ConversationState.java src/test/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandlerTest.java src/test/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandlerGroupTest.java src/test/java/io/github/baevkir/sessionbot/internal/ActionCommandTest.java src/test/java/io/github/baevkir/sessionbot/internal/MethodMatcherTest.java
git commit -m "feat: an answer goes to its prompt's position, and a tap on an older prompt changes it (#139)"
```

---

### Task 4: Changing a fork starts a new branch

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/CommandsDispatcher.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/CommandsDispatcherTest.java`, `TelegramUpdateHandlerTest.java`

**Interfaces:**
- Consumes: `place`, `matching`, `ConversationState.replaceAnswers` (Tasks 2–3).
- Produces: none for later tasks.

- [ ] **Step 1: Write the failing tests**

In `CommandsDispatcherTest`, a nested class `Forks`. Each test builds `conversation = Fixtures.contextFor(<opening>)`,
adds a tap on card 555 (`addUpdate(Fixtures.answerWrapper(2, 555, <wire>))`), calls `orderDispatcher.place(conversation)`
and asserts `conversation.getAnswers()`:

| Test | Opening | Wire | Expected |
|---|---|---|---|
| `aForkCarriesAnswersByName` | `/order?book&p1&3` | `create().at(0).addAnswer("plan").build()` | `["plan", "p1"]` |
| `aForkDropsWhatTheNewBranchHasNot` | `/order?note&first` | `create().at(0).addAnswer("buy").build()` | `["buy"]` |
| `aForkWithoutAMatchingMethodKeepsOnlyThePrefix` | `/order?note&first` | `create().at(0).addAnswer("nothing").build()` | `["nothing"]` |
| `theSameLiteralIsNoFork` | `/order?note&first` | `create().at(0).addAnswer("note").build()` | `["note", "first"]` |

End to end, in `TelegramUpdateHandlerTest`:
- `aPromptOfTheOldBranchIsStale`:
  - updates: `/order?note&first` (asks optional, 1001); tap 555 `create().at(0).addAnswer("buy").build()` (asks
    product, 1002); tap 1001 `x` (stale, so it asks product again, 1003); typed `pen`;
  - expect: asks optional, asks product, asks product, `buy:pen`.

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -q -B test -Dtest='CommandsDispatcherTest,TelegramUpdateHandlerTest'`
Expected:
- `aForkCarriesAnswersByName` gives `["plan", "p1", "3"]`;
- `aForkDropsWhatTheNewBranchHasNot` gives `["buy", "first"]`;
- `aPromptOfTheOldBranchIsStale` fails at its second text, which is `buy:first`.

- [ ] **Step 3: Implement the fork in `place`**

Insert the fork check before `write(target, pending)`. It applies when `current` is present, `target` is below
`current`'s template size, the template part at `target` is a literal, and `pending.getFirst()` differs from the
committed answer there:

```
written  = committed with pending written from target on
literals = written up to and including target (and the rest of pending); after that, keep only the positions
           current's template has as literals, every other position null; trailing nulls trimmed
next     = methodMatcher.matching(literals)
if next is absent: replaceAnswers(written up to and including the pending answers); return
result   = literals up to and including the pending answers; positions after that which next has as literals keep
           literals' values; each placeholder of current after target with a committed answer moves that answer to
           next's placeholder of the same name, when that index is after the pending answers
replaceAnswers(result), DEBUG "new branch <current.arguments> → <next.arguments>"
```

- [ ] **Step 4: Run the classes, then the suite**

Run: `mvn -q -B test -Dtest='CommandsDispatcherTest,TelegramUpdateHandlerTest'`, then `mvn -B clean verify`
Expected: BUILD SUCCESS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/CommandsDispatcher.java src/test/java/io/github/baevkir/sessionbot/internal/CommandsDispatcherTest.java src/test/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandlerTest.java
git commit -m "feat: changing a fork's literal starts a new branch, carrying answers by name (#139)"
```

---

### Task 5: Docs

**Files:**
- Modify: `README.md`, `CHANGELOG.md`, `CLAUDE.md`

**Interfaces:**
- Consumes: the behaviour of Tasks 1–4.

- [ ] **Step 1: README.** Add a section "### Answers by position" right after "### Parameter records". It covers:
  - changing an answer through its older prompt, by a tap or a reply; the current question is sent again;
  - `CommandBuilder.at(i)` with an answer, and without one to ask position `i` again;
  - a rejected answer asked alone;
  - a fork's change carrying answers by name;
  - `null` gaps in `getAnswers()`;
  - in the wire-format part of the README, `#at:<position>` next to `skip:<index>`.
- [ ] **Step 2: CHANGELOG.** In the topmost unreleased section:
  - under Added: "Answers addressed by position (#139)";
  - under Changed: the four compatibility items of the spec.
- [ ] **Step 3: CLAUDE.md.**
  - The wire-format section lists `at:<position>` among the built-in dynamic params.
  - The `ConversationState` paragraph says answers are kept by position with `null` gaps, each prompt records its
    `AskedParameter`, and `CommandsDispatcher.place` writes an update's answers at the start of
    `DispatcherBotCommand.process`.
- [ ] **Step 4: Verify.** Run `mvn -B clean verify` and expect BUILD SUCCESS. Then
  `grep -n "at:<position>" README.md CLAUDE.md` should list both files.
- [ ] **Step 5: Commit**

```bash
git add README.md CHANGELOG.md CLAUDE.md
git commit -m "docs: answers addressed by position in the README, CHANGELOG and CLAUDE.md"
```
