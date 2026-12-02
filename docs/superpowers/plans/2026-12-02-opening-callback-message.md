# The Message a Command Was Opened From — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `CommandContext.getOpeningCallbackMessage()` returns the message whose inline button opened the context, so a command edits its card even after a parameter prompt.

**Architecture:** One `default` method on the public `CommandContext` interface, built on `getCommandUpdate()`; `ConversationState` inherits it. No change to `getCallbackMessage()`, dispatch or cleanup.

**Tech Stack:** Java 25, telegrambots 10.0.0 (`MaybeInaccessibleMessage`), JUnit 5, AssertJ, Reactor `StepVerifier`.

**Spec:** `docs/superpowers/specs/2026-12-02-opening-callback-message-design.md`

## Global Constraints

- Additive only: `getCallbackMessage()` behaves exactly as before; existing tests stay green unchanged.
- The new method is `default` on `CommandContext`; an application's own implementation or mock keeps compiling.
- Javadoc short: what the thing is, a sentence or two.
- Owner's Java rules: no one-letter identifiers (only `i`/`j` in a classic for loop); `getFirst()`/`getLast()`.
- Run Maven with `clean` (`mvn -B -q clean test ...`): the IDE compiles into `target/classes` without Lombok.
- Commits carry no AI attribution trailer; never stage `target/`, `.idea/`, `.DS_Store`.

## Review Focus

- A context whose `getCommandUpdate()` is `null` (`ConversationState.empty()`): empty, no NPE.
- A command opened from a card and answered by typed text: both accessors return the card.
- `refreshContext` rebuilds from the original command (`TelegramUpdateHandler:216`), so the opening message stays the card.
- An opening tap on an `InaccessibleMessage`: returned as is, its id usable.
- A Mockito mock of `CommandContext` returns `Optional.empty()` for the default method, not the derived value; acceptable, the README does not promise otherwise.

---

### Task 1: `getOpeningCallbackMessage()`

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/CommandContext.java` (after `getCallbackMessage()`)
- Modify: `src/test/java/io/github/baevkir/sessionbot/CommandContextTest.java`
- Modify: `src/test/java/io/github/baevkir/sessionbot/fixtures/EchoCommand.java`
- Modify: `src/test/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandlerTest.java`
- Modify: `README.md` (the "The conversation: `CommandContext`" section), `CHANGELOG.md` (0.3.0 → Added)

**Interfaces:**
- Produces: `default Optional<MaybeInaccessibleMessage> getOpeningCallbackMessage()` on `CommandContext`.

- [ ] **Step 1: Write the failing tests**

In `CommandContextTest` (fixtures: `Fixtures.buttonCommandWrapper` taps message 100, `Fixtures.answerWrapper(id, messageId, wire)` taps `messageId`):

```java
@Test
@DisplayName("getOpeningCallbackMessage is the opening card after a tap on a prompt")
void openingCallbackMessageIsTheCardAfterAPromptTap() {
    var context = ConversationState.forCommand(Fixtures.buttonCommandWrapper("/order"))
        .addUpdate(Fixtures.answerWrapper(2, 555, "book"));

    assertThat(context.getOpeningCallbackMessage()).get()
        .extracting(message -> message.getMessageId()).isEqualTo(100);
    assertThat(context.getCallbackMessage()).get()
        .extracting(message -> message.getMessageId()).isEqualTo(555);
}

@Test
@DisplayName("getOpeningCallbackMessage is empty for a typed command")
void noOpeningCallbackMessageForTypedCommand()  // CommandContext.of(messageUpdate(1, CHAT_ID, 100, "/order")) → isEmpty()

@Test
@DisplayName("getOpeningCallbackMessage is the tapped message of a bare tap")
void openingCallbackMessageOfABareTap()  // CommandContext.of(Fixtures.callbackUpdate(1, CHAT_ID, 300, "stray")) → id 300

@Test
@DisplayName("getOpeningCallbackMessage is empty before any update")
void noOpeningCallbackMessageBeforeAnyUpdate()  // ConversationState.empty() → isEmpty()
```

In `EchoCommand`, a method that reports the opening message it sees (import `MaybeInaccessibleMessage`):

```java
@CommandMethod(arguments = "card&{word}")
public SendMessage card(@Parameter("word") String word, CommandContext context) {
    var card = context.getOpeningCallbackMessage().map(MaybeInaccessibleMessage::getMessageId).orElse(null);
    return SendMessage.builder().chatId(Fixtures.CHAT_ID + "").text("card:" + card).build();
}
```

In `TelegramUpdateHandlerTest`, after `aCommandReturningAMessageCleansUpItsPrompt`. The mocked client answers every call with message 999, so the prompt is 999:

```java
@DisplayName("a command opened from a card sees that card after a prompt, and the card is not deleted")
@Test
void aCommandOpenedFromACardSeesItAfterAPrompt() throws Exception {
    var handler = handler(ALLOW);
    var updates = Flux.just(
        Fixtures.wrap(Fixtures.callbackUpdate(1, Fixtures.CHAT_ID, 100, "/echo?card")),
        Fixtures.wrap(Fixtures.callbackUpdate(2, Fixtures.CHAT_ID, 999, "hi")));

    StepVerifier.create(handler.handleUpdates(updates).filter(SendMessage.class::isInstance)
            .map(sent -> ((SendMessage) sent).getText()))
        .expectNextMatches(text -> text.contains("word"))
        .expectNext("card:100")
        .verifyComplete();

    assertThat(deletedIds()).contains(999).doesNotContain(100);
}
```

- [ ] **Step 2: Declare the method so the tests compile, and watch them fail on behaviour**

Add `default Optional<MaybeInaccessibleMessage> getOpeningCallbackMessage() { return Optional.empty(); }` to `CommandContext`.

Run: `mvn -B -q clean test -Dtest='CommandContextTest,TelegramUpdateHandlerTest'`
Expected: FAIL — `openingCallbackMessageIsTheCardAfterAPromptTap`, `openingCallbackMessageOfABareTap` and `aCommandOpenedFromACardSeesItAfterAPrompt` (`card:null`); the two empty-case tests pass.

- [ ] **Step 3: Implement**

Body: `Optional.ofNullable(getCommandUpdate()).flatMap(UpdateWrapper::getCallbackMessage)`.
Javadoc: `/** The message whose inline button opened the context; empty when it was opened by typing. */`
Append one sentence to `getCallbackMessage()`'s javadoc: after a parameter prompt it is the prompt, which the library deletes once the command has run; the card a command was opened from is `getOpeningCallbackMessage()`.

- [ ] **Step 4: Run the tests**

Run: `mvn -B -q clean test -Dtest='CommandContextTest,TelegramUpdateHandlerTest'`
Expected: PASS.

- [ ] **Step 5: Docs**

- README, the `CommandContext` paragraph: after `getCallbackMessage()` (the message whose button was tapped) add `getOpeningCallbackMessage()` (the message whose button opened the command), then a sentence: to edit the card a command was started from, use `getOpeningCallbackMessage()` — after a parameter prompt `getCallbackMessage()` is the prompt, which the library deletes once the command has run.
- CHANGELOG 0.3.0 → Added, a last bullet: **`CommandContext.getOpeningCallbackMessage()`.** The message whose inline button opened the context, so a command edits its card even after a parameter prompt, where `getCallbackMessage()` is the prompt the library deletes. A default method; empty for a typed command.

- [ ] **Step 6: Full suite and commit**

Run: `mvn -B -q clean test`
Expected: PASS, 437 tests (432 + 5), 0 failures.

```bash
git add src/main/java/io/github/baevkir/sessionbot/CommandContext.java src/test/java/io/github/baevkir/sessionbot/CommandContextTest.java src/test/java/io/github/baevkir/sessionbot/fixtures/EchoCommand.java src/test/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandlerTest.java README.md CHANGELOG.md
git commit -m "feat: CommandContext.getOpeningCallbackMessage(), the card a command was opened from"
```
