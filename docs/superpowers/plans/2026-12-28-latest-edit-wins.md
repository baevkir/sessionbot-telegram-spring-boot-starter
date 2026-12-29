# The latest edit of a message wins — Implementation Plan (#181)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The calls of `ExecutorMessageSender` that change one message run one at a time, in order, and a waiting edit
that a newer edit of the same message covers is dropped.

**Architecture:** A new internal `MessageTurns` keeps, per `MessageRef`, the call in flight and the calls waiting; one
set of turns per `MessageExecutor`. `ExecutorMessageSender` wraps its edits, single deletes and `execute` of an edit
or a single delete in a turn. `MessageScreenSender.removed` drops a replaced card's keyboard through `execute`, which is
never dropped.

**Tech Stack:** Java 25, Project Reactor (`Mono`, `Sinks`), JUnit 5, AssertJ, Mockito, Awaitility, `StepVerifier`.

**Spec:** `docs/superpowers/specs/2026-12-27-latest-edit-wins-design.md`

## Global Constraints

- The build fails on any compiler warning; use only current telegrambots API (10.4.0).
- No one-letter identifiers (only `i`/`j` in a classic `for`); public members first, nested types last; short javadoc.
- SLF4J (`@Slf4j`); never pass `ex.getMessage()` beside `ex`. The queue logs nothing above DEBUG.
- Every new code file is `git add`ed; commits carry no AI attribution; never stage `target/`.
- Each task ends with `mvn clean test` green, 0 warnings.

## Review Focus

- A burst of concurrent edits of one message from many threads, all made while the first is in flight: every `Mono`
  terminates, at most two calls reach Telegram, nothing is left queued. (Task 1, `aBurstFromManyThreads…`)
- A waiting call cancelled just as its turn comes: the message is never left blocked. (Task 1,
  `aCancelRacingItsTurnNeverBlocksTheMessage`)
- A `show` dropped by a newer one emits the card's ref, as after an edit that landed. (Task 3,
  `aShowANewerOneReplacesEmitsTheCardsRef`)
- A retried edit (`retry`) takes a new turn each time and leaves nothing queued. (Task 2, `aRetriedEditTakesANewTurn`)
- `delete(chatId, id)` and an edit built with a `Long` chat id name the same message. (Task 1,
  `aDeleteAndAnEditOfOneMessageNameTheSameRef`)

---

### Task 1: `MessageTurns`, a queue per message

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/MessageTurns.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/MessageTurnsTest.java`

**Interfaces:**
- Produces:
  - `final class MessageTurns` (package-private), with a package-private no-arg constructor for tests;
  - `static MessageTurns of(MessageExecutor executor)`: one instance per executor, held weakly
    (`Collections.synchronizedMap(new WeakHashMap<>())`), so two bots never share and a test's executor does not stay;
  - `<T> Mono<T> inTurn(MessageRef message, Change change, Mono<T> call)`: cold; `call` is subscribed only at its turn;
    a dropped call completes empty without subscribing `call`;
  - `boolean isIdle()`: no message has a call waiting or in flight;
  - `static Optional<MessageRef> messageOf(PartialBotApiMethod<?> method)`;
  - `record Change(Class<?> method, boolean keyboardOnly, boolean replaceable)` with
    `static Change replaceable(PartialBotApiMethod<?> edit)`, `static Change fixed(PartialBotApiMethod<?> method)` and
    `boolean covers(Change waiting)`.

- [ ] **Step 1: Write the failing tests** in `MessageTurnsTest`. Calls are `Mono.defer(() -> { started.add(name);
  return gates.get(name).asMono(); })` over `Sinks.Empty<Void>` gates, so no threads are needed except where named.

```java
@Test void messageOfAChatEdit() {           // and the business and inline forms
    assertThat(MessageTurns.messageOf(EditMessageText.builder().chatId("42").messageId(7).text("x").build()))
        .contains(MessageRef.chat("42", 7));
    assertThat(MessageTurns.messageOf(EditMessageText.builder().chatId("42").messageId(7).businessConnectionId("bc")
        .text("x").build())).contains(new MessageRef.Chat("42", 7, "bc"));
    assertThat(MessageTurns.messageOf(EditMessageReplyMarkup.builder().inlineMessageId("abc").build()))
        .contains(MessageRef.inline("abc"));
}
@Test void messageOfAnEphemeralEditAndDelete()   // EditEphemeralMessageReplyMarkup and DeleteEphemeralMessage,
                                                 // chat "42", receiver 5, ephemeral id 9 → MessageRef.ephemeral("42", 5, 9)
@Test void messageOfStopMessageLiveLocation()    // chat "42", message 7 → MessageRef.chat("42", 7)
@Test void aDeleteAndAnEditOfOneMessageNameTheSameRef() {
    assertThat(MessageTurns.messageOf(DeleteMessage.builder().chatId("42").messageId(7).build()))
        .isEqualTo(MessageTurns.messageOf(EditMessageText.builder().chatId(42L).messageId(7).text("x").build()));
}
@Test void aMethodOfNoSingleMessageHasNoRef()    // DeleteMessages, DeleteBusinessMessages, SendMessage → empty
@Test void whatCoversWhat() {
    // replaceable: text covers text and keyboard; caption covers keyboard, not text; keyboard covers keyboard only
    // fixed (a delete, or execute) covers nothing and is covered by nothing; a DeleteMessage passed to replaceable is fixed
}
@Test void callsOfOneMessageRunOneAtATimeInOrder()        // a, b subscribed; started == [a]; open a → [a, b]
@Test void callsOfTwoMessagesRunAtOnce()                  // a on 7, b on 8 → started == [a, b] with no gate open
@Test void aNewerCallDropsAWaitingOneItCovers()           // a in flight, b waits, c (same method) → b completes empty
                                                          // at once; open a, c → started == [a, c]
@Test void aKeyboardEditWaitsBehindAWaitingTextEdit()     // a text, b text, c keyboard → started [a, b, c]
@Test void aFixedCallIsNeverDroppedAndDropsNothing()      // a, fixed b, replaceable c of b's method → [a, b, c];
                                                          // a, b, fixed c → [a, b, c]
@Test void aFailedCallPassesTheTurnOn()                   // a's gate errors → a fails; b starts
@Test void aCancelledCallPassesTheTurnOn()                // dispose a in flight → b starts
@Test void aCancelledWaitingCallNeverStarts()             // dispose b while waiting; open a → started == [a]; isIdle()
@Test void nothingIsKeptOnceIdle()                        // after every call ends, isIdle() is true
@Test void oneExecutorHasOneSetOfTurns()                  // of(executor) is the same object twice; two mocks differ
@Test void aBurstFromManyThreadsEndsWithAtMostTwoCalls()  // a in flight; 100 replaceable calls of one method
                                                          // subscribed from 8 threads; open a, then the one started
                                                          // after it: all 101 terminate within 5 s, started.size() ≤ 2,
                                                          // isIdle()
@Test void aCancelRacingItsTurnNeverBlocksTheMessage()    // 200 rounds: a in flight, b waiting; on two threads open
                                                          // a's gate and dispose b; await isIdle() each round
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -q clean test -Dtest=MessageTurnsTest`
Expected: compilation failure, `MessageTurns` does not exist.

- [ ] **Step 3: Implement `MessageTurns`**

`messageOf` is an explicit `switch` over the classes (no reflection):
- `EditMessageText`, `EditMessageCaption`, `EditMessageMedia`, `EditMessageReplyMarkup`, `EditMessageLiveLocation`,
  `StopMessageLiveLocation`: an inline message id gives `MessageRef.inline`; else a chat id and a message id give
  `new MessageRef.Chat(chatId, messageId, businessConnectionId)`;
- the four `EditEphemeralMessage…` classes and `DeleteEphemeralMessage`: `MessageRef.ephemeral(chatId,
  receiverUserId, ephemeralMessageId)`;
- `DeleteMessage`: `MessageRef.chat(chatId, messageId)`;
- anything else, or a missing id: empty.

`Change`: `keyboardOnly` for `EditMessageReplyMarkup` and `EditEphemeralMessageReplyMarkup`; `replaceable(method)` is
replaceable unless the method is a `DeleteMessage` or `DeleteEphemeralMessage`; `fixed` never is.
`covers(waiting) = replaceable && waiting.replaceable && (method == waiting.method || waiting.keyboardOnly && !keyboardOnly)`.

The queue: per message a `Lane` (the running `Turn` and a `Deque<Turn>` waiting), all under one lock on the map. A
`Turn` holds its `Change` and a `Sinks.One<Boolean>` that says, once, whether it runs:

```java
<T> Mono<T> inTurn(MessageRef message, Change change, Mono<T> call) {
    return Mono.defer(() -> {
        var turn = new Turn(change);
        enter(message, turn);   // locked: a free lane runs it; else it drops the waiting turns it covers and waits.
                                // After the lock: emit true to a turn that runs, false to each dropped one (DEBUG log)
        return turn.decided().flatMap(runs -> runs ? call : Mono.<T>empty())
            .doFinally(signal -> leave(message, turn));
                                // locked: the running turn hands the lane to the next waiting one, or removes the lane;
                                // a waiting one leaves the queue; a dropped one is gone already.
                                // After the lock: emit true to the next one
    });
}
```

DEBUG line for a dropped call: `"{} of {} dropped: a newer one carries its change"` (method's simple name, message).

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -q clean test -Dtest=MessageTurnsTest`
Expected: all pass.

- [ ] **Step 5: Run the suite and commit**

Run: `mvn clean test` — expected: all green, 0 warnings.

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/MessageTurns.java src/test/java/io/github/baevkir/sessionbot/internal/MessageTurnsTest.java
git commit -m "feat: a queue per message in which a newer edit drops the one waiting (#181)"
```

### Task 2: `ExecutorMessageSender` runs the calls of one message in turn

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/ExecutorMessageSender.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/MessageSender.java` (class javadoc)
- Modify: `README.md` ("Sending from your own code"), `CHANGELOG.md` (0.11.0, Changed), `CLAUDE.md` ("Sending from app
  code")
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/ExecutorMessageSenderTurnsTest.java`

**Interfaces:**
- Consumes: `MessageTurns.of`, `inTurn`, `isIdle`, `messageOf`, `Change.replaceable`, `Change.fixed` (Task 1).
- Produces: no new API; `ExecutorMessageSender` gains `private final MessageTurns turns = MessageTurns.of(executor)`.

- [ ] **Step 1: Write the failing tests** in `ExecutorMessageSenderTurnsTest`. The executor is a Mockito mock whose
  `executeOrThrow` records each method with a `CompletableFuture<Serializable>` and returns `future.get()`, so a test
  answers each call (`complete(true)`, or `completeExceptionally(new TelegramApiRequestException(...))`) and a cancel
  interrupts it. `text(n)` is an `EditMessageText` of chat "42", message 7, text n; `keyboard(n)` its
  `EditMessageReplyMarkup`.

```java
@Test void anEditWaitsForTheEditOfTheSameMessageInFlight()  // edit(text 1), edit(text 2): during 200 ms one call;
                                                            // answer it → the second call is text 2
@Test void aNewerEditDropsTheOneWaiting()                   // 1 in flight, 2 waits, 3: 2 completes empty while 1 is
                                                            // held; answer all → calls are texts [1, 3]
@Test void editsOfDifferentMessagesRunAtOnce()              // messages 7 and 8: two calls held at once
@Test void aDeleteWaitsForTheEditBeforeIt()                 // text 1 in flight, text 2 waits, delete("42", 7):
                                                            // calls [text 1, text 2, DeleteMessage]
@Test void aBusinessDeleteByRefWaitsItsTurn()               // business text edit ("bc") in flight;
                                                            // delete(new MessageRef.Chat("42", 7, "bc")) starts only after
@Test void executeWaitsItsTurnAndIsNeverDropped()           // text 1 in flight, execute(keyboard 2), edit(keyboard 3):
                                                            // calls [text 1, keyboard 2, keyboard 3]
@Test void theSendersOverOneExecutorShareTheQueue()         // 1 via sender in flight, 2 via sender.quiet() waits,
                                                            // 3 via new ExecutorMessageSender(executor, false) drops 2
@Test void twoExecutorsNeverShareAQueue()                   // same message on two executors: both calls held at once
@Test void aWaitingEditThatTimesOutMakesNoCall()            // 1 in flight; sender.withTimeout(100 ms).edit(2) fails with
                                                            // a TelegramCallException; answer 1 → one call; isIdle()
@Test void aFailedEditPassesTheTurnOn()                     // 1 refused "Bad Request: message to edit not found" fails
                                                            // with MessageUnavailableException; 2 then runs
@Test void sendsAndBatchDeletesTakeNoTurn()                 // text 1 held; send(SendMessage) and delete("42", List.of(7))
                                                            // are called at once
@Test void aRetriedEditTakesANewTurn()                      // edit(text 1).retry(1), first call refused (no answer),
                                                            // second answered: two calls, then isIdle()
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -q clean test -Dtest=ExecutorMessageSenderTurnsTest`
Expected: failures in the ordering tests (calls run at once, nothing is dropped); `sendsAndBatchDeletesTakeNoTurn`
and `twoExecutorsNeverShareAQueue` may pass already.

- [ ] **Step 3: Take the turns in `ExecutorMessageSender`**

A private helper `<T> Mono<T> inTurn(PartialBotApiMethod<?> method, Optional<MessageRef> message, Change change,
Mono<T> call)` returns `call` itself when `message` is empty. Inside `reported(...)`, around the classified call and its
`done(...)` mapping:
- `edit(method)`: `messageOf(method)`, `Change.replaceable(method)`;
- `delete(chatId, messageId)`: `MessageRef.chat(chatId, messageId)`, `Change.fixed`;
- `delete(MessageRef ref)`: `ref` itself (a business ref too), `Change.fixed`;
- `execute(method)`: `messageOf(method)`, `Change.fixed`;
- `send`, `sendWithResult`, `sendMediaGroup`, `delete(chatId, Collection)`: unchanged.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -q clean test -Dtest='ExecutorMessageSenderTurnsTest,ExecutorMessageSenderTest,TimedMessageSenderTest'`
Expected: all pass.

- [ ] **Step 5: Docs**
- `MessageSender` class javadoc, one sentence: the calls that change one message (an edit, a delete of it, an edit or
  delete passed to `execute`) run one at a time in the order they are subscribed, and a waiting edit that a newer edit
  of that message replaces completes empty without a call.
- README, after the paragraph on `sendWithResult` and `MessageRef`: calls on one message wait for each other, so the
  last change made is the one that shows; a waiting edit a newer one replaces completes at once without a call (a
  keyboard-only edit replaces only a keyboard-only one; a delete and `execute` replace nothing and always run); calls
  on different messages, sends and the batch `delete` run at once; `withTimeout` counts the wait.
- CHANGELOG 0.11.0 "Changed": the calls that change one message run in turn (#181): an edit or delete through
  `MessageSender`, `ScreenSender` or a `Response` waits for the call on that message before it, and an edit still
  waiting when a newer one replaces it completes without reaching Telegram, so an older edit no longer lands after a
  newer one.
- CLAUDE.md "Sending from app code": `ExecutorMessageSender` runs the calls on one message in turn through
  `MessageTurns` (one per `MessageExecutor`); an `edit` drops a waiting edit it covers (`MessageTurns.Change`), a
  delete and `execute` wait and are never dropped.

- [ ] **Step 6: Run the suite and commit**

Run: `mvn clean test` — expected: all green, 0 warnings.

```bash
git add src/main/java/io/github/baevkir/sessionbot src/test/java/io/github/baevkir/sessionbot/internal/ExecutorMessageSenderTurnsTest.java README.md CHANGELOG.md CLAUDE.md
git commit -m "feat: MessageSender runs the calls that change one message in turn (#181)"
```

### Task 3: A replaced card's keyboard drop is never dropped

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/MessageScreenSender.java` (`removed`, ~line 400)
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/MessageScreenSenderTest.java`

**Interfaces:**
- Consumes: `MessageSender.execute`; `TelegramCallClassifier.isNotModified`; Task 2's ordering.

- [ ] **Step 1: Write the failing tests** in `MessageScreenSenderTest`. Its `editsAnswer` helper also stubs
  `sender.execute(any())` with the same answer and records into `edits`, so the existing tests keep their meaning.

```java
@Test void aReplacedCardsKeyboardIsDroppedThroughExecute() {   // the sticker-replaces-card setup:
    verify(sender).execute(any(EditMessageReplyMarkup.class));
    verify(sender, never()).edit(any(EditMessageReplyMarkup.class));
}
@Test void aReplacedCardWithoutAKeyboardIsStillDeleted()        // execute of the drop fails with
                                                                // TelegramFailures.notModified(drop) → verify(sender).delete(CHAT, 5)
@Test void aShowANewerOneReplacesEmitsTheCardsRef()             // over new ExecutorMessageSender(executor) with held calls:
                                                                // show 1 in flight, show 2 waits, show 3 → show 2 emits
                                                                // the card's ref with no call of its own
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -q clean test -Dtest=MessageScreenSenderTest`
Expected: the first two fail (`removed` calls `edit`); the third may pass after Task 2 — it pins the behaviour.

- [ ] **Step 3: In `removed(MessageRef card)`, drop the keyboard with `messageSender.execute(card.editKeyboard(null))`**,
  treating a `TelegramCallException` that `TelegramCallClassifier.isNotModified` accepts as done, as `edit` does; the
  rest of `removed` is unchanged.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -q clean test -Dtest=MessageScreenSenderTest`
Expected: all pass.

- [ ] **Step 5: Run the suite and commit**

Run: `mvn clean test` — expected: all green, 0 warnings.

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/MessageScreenSender.java src/test/java/io/github/baevkir/sessionbot/internal/MessageScreenSenderTest.java
git commit -m "fix: a replaced card's keyboard drop always reaches Telegram (#181)"
```
