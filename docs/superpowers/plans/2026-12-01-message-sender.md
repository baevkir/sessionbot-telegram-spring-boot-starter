# MessageSender Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A public `MessageSender` bean that sends, edits and deletes reactively and fails with typed exceptions saying why; command methods may return its `Mono`s.

**Architecture:** Three public exception types and an internal classifier turn any failure of a Telegram call into the right type. `MessageExecutor` gains a default `executeOrThrow` that keeps the reason; an internal `ExecutorMessageSender` calls it on `boundedElastic`, classifies failures and remaps the two "really a success" answers. `InvocationResultResolver` skips command results that are not Telegram methods.

**Tech Stack:** Java 25, Spring Boot 4.1 auto-configuration, Project Reactor, telegrambots 10.0.0, JUnit 5 + AssertJ + Mockito + reactor-test.

**Spec:** `docs/superpowers/specs/2026-12-01-message-sender-design.md` (issue #24)

## Global Constraints

- Additive only: existing `MessageExecutor` implementations compile and behave unchanged; `MessageExecutor.execute`'s behaviour and log output stay as they are; `OutboundMessageBus` is untouched.
- Public types live in `io.github.baevkir.sessionbot`; implementations in `io.github.baevkir.sessionbot.internal`.
- No Reactor `timeout` anywhere in `MessageSender`.
- Every `MessageSender` `Mono` is cold; each call runs on `Schedulers.boundedElastic()`.
- Classification matches Telegram's description case-insensitively as a substring.
- Java style (owner's rules): class members public-first (fields, constructor, public methods, private helpers, nested types last); no one-letter identifiers except `i`/`j` in a classic `for`; SLF4J via Lombok `@Slf4j`, never pass `ex.getMessage()` alongside `ex`; short javadoc that says what a thing is, not its history; `getFirst()`/`getLast()` over `get(0)`/`get(size() - 1)`.
- Commits: conventional prefixes as in `git log` (`feat:`, `test:`, `docs:`), no AI attribution trailers, never stage `target/`, `.idea/`, `.DS_Store`.
- Run one class with `mvn -B -q test -Dtest=<Class>`; the whole build with `mvn -B verify` (353 tests pass on `master` before this work).

## Review Focus

1. A `TelegramApiException` that is not a request exception, or a `TelegramApiRequestException` whose `errorCode` is the field default `0` (network errors are built that way): the failure must report `errorCode` and `description` as `null`, not `0` — test in Task 1.
2. A `MessageExecutor` whose `executeOrThrow` returns `null` (a Mockito mock of `MessageExecutor` does, since it does not run default methods): `send`, `edit` and `delete` must fail with `TelegramCallException`, never complete as a success — test in Task 3.
3. A method that has no `getChatId()` (e.g. `GetMe`): the failure's `chatId` is `null` and no reflection exception escapes — test in Task 1.
4. An executor that throws something other than `TelegramApiException` (`IllegalStateException`, the `UnsupportedOperationException` of Task 2): it arrives as `Mono.error(TelegramCallException)` with that cause, never thrown from the `MessageSender` method itself — test in Task 3.
5. `delete(chatId, ids)` with `null`s and repeated ids: `null`s are dropped and each id is sent once, in first-seen order — test in Task 3.

---

### Task 1: Failure types and the classifier

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/TelegramCallException.java`
- Create: `src/main/java/io/github/baevkir/sessionbot/MessageUnavailableException.java`
- Create: `src/main/java/io/github/baevkir/sessionbot/ChatUnavailableException.java`
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/TelegramCallClassifier.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/TelegramCallClassifierTest.java`

**Interfaces:**
- Produces:
  - `public class TelegramCallException extends RuntimeException` with `public TelegramCallException(PartialBotApiMethod<?> method, String chatId, Integer errorCode, String description, Duration retryAfter, Throwable cause)` and getters `getMethod()`, `getChatId()`, `getErrorCode()`, `getDescription()`, `getRetryAfter()`.
  - `MessageUnavailableException` and `ChatUnavailableException`, both `extends TelegramCallException`, each with the same six-argument public constructor and nothing else.
  - `final class TelegramCallClassifier` (package-private, static only):
    - `static TelegramCallException classify(PartialBotApiMethod<?> method, String chatId, Throwable error)`
    - `static String chatIdOf(PartialBotApiMethod<?> method)`
    - `static boolean isNotModified(TelegramCallException failure)`
    - `static boolean isAlreadyDeleted(TelegramCallException failure)`

- [ ] **Step 1: Write the failing tests**

A helper builds Telegram's answer:

```java
private static TelegramApiRequestException answer(int code, String description, Integer retryAfter) {
    var response = ApiResponse.builder().ok(false).errorCode(code).errorDescription(description)
        .parameters(retryAfter == null ? null : new ResponseParameters(null, retryAfter)).build();
    return new TelegramApiRequestException("Error executing", response);
}
```

Tests (`edit` = `EditMessageText.builder().chatId("42").messageId(7).text("x").build()`):

- `classifiesEachTelegramAnswer` — `@ParameterizedTest` over (code, description, expected class), each asserting `classify(edit, "42", answer(code, description, null))` is **exactly** that class:
  - 400 `Bad Request: message to edit not found` → `MessageUnavailableException`
  - 400 `Bad Request: message can't be edited` → `MessageUnavailableException`
  - 400 `Bad Request: message can't be deleted for everyone` → `MessageUnavailableException`
  - 400 `Bad Request: MESSAGE_ID_INVALID` → `MessageUnavailableException`
  - 400 `bad request: MESSAGE TO EDIT NOT FOUND` → `MessageUnavailableException`
  - 403 `Forbidden: bot was blocked by the user` → `ChatUnavailableException`
  - 403 `Forbidden: bot can't initiate conversation with a user` → `ChatUnavailableException`
  - 400 `Bad Request: chat not found` → `ChatUnavailableException`
  - 400 `Bad Request: message is not modified: specified new message content and reply markup are exactly the same` → `TelegramCallException`
  - 400 `Bad Request: message to delete not found` → `TelegramCallException`
  - 500 `Internal Server Error` → `TelegramCallException`
- `carriesTheAnswer` — `classify(edit, "42", answer(429, "Too Many Requests: retry after 7", 7))`: `getErrorCode()` 429, `getDescription()` the text, `getRetryAfter()` `Duration.ofSeconds(7)`, `getMethod()` same instance as `edit`, `getChatId()` `"42"`, `getCause()` the request exception, `getMessage()` `"editMessageText failed in chat 42: Too Many Requests: retry after 7"`.
- `noAnswerHasNoCodeOrDescription` — for `new TelegramApiException("connect timed out", new IOException())` and for `new TelegramApiRequestException("Unable to execute", new IOException())`: exact type `TelegramCallException`, `getErrorCode()` null, `getDescription()` null, `getRetryAfter()` null.
- `anyOtherThrowableIsWrapped` — `classify(edit, "42", new IllegalStateException("boom"))`: exact type `TelegramCallException`, cause is that exception.
- `aClassifiedFailurePassesThrough` — classifying a `ChatUnavailableException` returns the same instance.
- `chatIdIsReadFromTheMethod` — `chatIdOf(SendMessage.builder().chatId("42").text("x").build())` is `"42"`; `chatIdOf` of a `GetMe` (a method with no chat id) is `null`.
- `recognisesTheTwoSuccessAnswers` — `isNotModified` true for the not-modified failure and false for the not-found one; `isAlreadyDeleted` true for `message to delete not found` and false for the not-modified one.

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -B -q test -Dtest=TelegramCallClassifierTest`
Expected: compilation failure (the types do not exist).

- [ ] **Step 3: Implement the four types**

- `TelegramCallException`: message is `<method.getMethod() or "Telegram call"> failed`, then ` in chat <chatId>` when `chatId` is not null, then `: <description>` when `description` is not null. Javadoc: the failed call, Telegram's answer when there was one.
- The two subtypes: constructor delegating to `super`; one-line javadoc each (what Telegram said).
- `TelegramCallClassifier.classify`: a `TelegramCallException` is returned as is. Otherwise read code, description and `retryAfter` (seconds → `Duration`) only from a `TelegramApiRequestException` whose `getErrorCode()` is non-null and non-zero; everything else has no answer. Then, on the lower-cased description: any of `message to edit not found`, `message can't be edited`, `message can't be deleted`, `message_id_invalid` → `MessageUnavailableException`; code 403 or `chat not found` → `ChatUnavailableException`; otherwise `TelegramCallException`.
- `chatIdOf`: the method's public no-argument `getChatId()` found reflectively, `String.valueOf` of a non-null result; no such method, a `null`, or any reflective failure → `null`.
- `isNotModified` / `isAlreadyDeleted`: the lower-cased description contains `message is not modified` / `message to delete not found`.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -B -q test -Dtest=TelegramCallClassifierTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/TelegramCallException.java \
  src/main/java/io/github/baevkir/sessionbot/MessageUnavailableException.java \
  src/main/java/io/github/baevkir/sessionbot/ChatUnavailableException.java \
  src/main/java/io/github/baevkir/sessionbot/internal/TelegramCallClassifier.java \
  src/test/java/io/github/baevkir/sessionbot/internal/TelegramCallClassifierTest.java
git commit -m "feat: typed failures of a Telegram call and their classifier"
```

---

### Task 2: `MessageExecutor.executeOrThrow`

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/MessageExecutor.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/TelegramClientMessageExecutor.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/MessageExecutorTest.java`

**Interfaces:**
- Produces: `default <T extends Serializable> T executeOrThrow(PartialBotApiMethod<T> method) throws TelegramApiException` on `MessageExecutor` — never returns `null`. `TelegramClientMessageExecutor.executeOrThrow` throws the client's `TelegramApiException` unlogged and `UnsupportedOperationException` for a method type its switch does not support.

- [ ] **Step 1: Write the failing tests** (in `MessageExecutorTest`)

- `defaultExecuteOrThrowFailsOnANullResult` — an anonymous `MessageExecutor` whose `execute` returns `null`: `executeOrThrow(sendMessage)` throws `TelegramApiException` with a message containing `sendMessage`.
- `defaultExecuteOrThrowReturnsTheResult` — an anonymous `MessageExecutor` returning a fixture `Message`: `executeOrThrow` returns that same instance.
- `executeOrThrowRethrowsTheClientsFailure` — `telegramClient.execute(any(BotApiMethod.class))` throws a `TelegramApiRequestException`; `executeOrThrow(sendMessage)` throws that same instance.
- `executeStillReturnsNullOnAFailure` — same stub; `execute(sendMessage)` returns `null` and does not throw.
- `executeOrThrowRejectsAnUnsupportedMethodType` — an anonymous `PartialBotApiMethod<Boolean>` (`getMethod()` → `"custom"`): `executeOrThrow` throws `UnsupportedOperationException`.

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -B -q test -Dtest=MessageExecutorTest`
Expected: compilation failure (`executeOrThrow` does not exist).

- [ ] **Step 3: Implement**

- `MessageExecutor`: the default method exactly as in the spec ("Getting the reason out of `MessageExecutor`"); one-line javadoc: like `execute`, but a failure is thrown, so its reason reaches the caller. Update the interface javadoc's contract sentence to name both methods.
- `TelegramClientMessageExecutor`: move the type switch into `executeOrThrow` (declared `throws TelegramApiException`); its `default` branch throws `UnsupportedOperationException("Message type <simple name> is not supported")`. `execute` calls `executeOrThrow`; on `UnsupportedOperationException` it logs the existing `WARN` and routes the exception through `errorHandler` exactly as today; on `TelegramApiException` it logs the existing `ERROR` line; both return `null`.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -B -q test -Dtest=MessageExecutorTest`
Expected: PASS, including the four existing tests.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/MessageExecutor.java \
  src/main/java/io/github/baevkir/sessionbot/internal/TelegramClientMessageExecutor.java \
  src/test/java/io/github/baevkir/sessionbot/internal/MessageExecutorTest.java
git commit -m "feat: MessageExecutor.executeOrThrow keeps the reason a call failed"
```

---

### Task 3: `MessageSender` and its bean

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/MessageSender.java`
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/ExecutorMessageSender.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotAutoConfiguration.java` (next to the `messageExecutor` bean, ~line 98)
- Modify: `README.md` (new section before "Configuration reference"; "Overriding beans" by-type list), `CHANGELOG.md` (0.3.0 "Added"), `CLAUDE.md` (a new two-line section `## Sending from app code` after "Parameter renderers")
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/ExecutorMessageSenderTest.java`, `src/test/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotAutoConfigurationTest.java`

**Interfaces:**
- Consumes: Task 1's types and classifier; Task 2's `executeOrThrow`.
- Produces: `MessageSender` exactly as the spec's API block (`send`, `sendMediaGroup`, `edit`, `delete(String, Integer)`, `delete(String, Collection<Integer>)`, `execute`); `public ExecutorMessageSender(MessageExecutor messageExecutor)`; bean `messageSender` (`@Bean @ConditionalOnMissingBean`).

- [ ] **Step 1: Write the failing tests**

`ExecutorMessageSenderTest` over `executor = Mockito.mock(MessageExecutor.class)`, stubbing `executeOrThrow`; `answer(...)` as in Task 1:

- `sendYieldsTheMessage` — stub returns a fixture `Message`; `StepVerifier` emits it and completes.
- `sendMediaGroupYieldsEveryMessageInOrder` — stub returns `ArrayList` of two messages; emits that list.
- `editCompletesWhenNothingChanged` — stub throws `answer(400, "Bad Request: message is not modified: ...", null)`; `edit(...)` completes empty.
- `editFailsWhenTheMessageIsGone` — `message to edit not found` → error of type `MessageUnavailableException` with `getChatId()` `"42"`.
- `deleteCompletesWhenAlreadyGone` — `message to delete not found` → completes.
- `deleteOfANullIdMakesNoCall` — `delete("42", (Integer) null)` completes; `verifyNoInteractions(executor)`.
- `deleteOfNoIdsMakesNoCall` — empty list, and a list of only `null`s: complete, no interaction.
- `deleteSendsChunksOfAHundredInOrder` — ids 1..250: three `DeleteMessages` calls captured in order with sizes 100, 100, 50; the first holds 1..100; each has chat id `"42"`.
- `deleteDropsNullsAndRepeats` — `[5, null, 5, 6]` → one `DeleteMessages` with `[5, 6]`.
- `deleteStopsAtTheFirstFailingChunk` — 250 ids, second call throws `new TelegramApiException("timeout")`: error of exact type `TelegramCallException`, exactly two calls.
- `executeDoesNotRemapNothingChanged` — `execute(edit)` with the not-modified answer fails with exact type `TelegramCallException`.
- `aNullResultIsAFailure` — stub returns `null` (the unstubbed mock): `send`, `edit` and `delete("42", 7)` each fail with `TelegramCallException`.
- `aForeignExceptionArrivesAsAnError` — stub throws `new IllegalStateException("boom")`: `send(...)` returns a `Mono` without throwing, and it fails with `TelegramCallException` whose cause is that exception.
- `nothingIsCalledBeforeSubscription` — call `send`, `edit`, `delete` without subscribing; `verifyNoInteractions(executor)`.

`SessionBotAutoConfigurationTest`:
- `registersAMessageSender` — `activeRunner`: context has a `MessageSender` that is an `ExecutorMessageSender`.
- `aMessageSenderOfTheAppWins` — `activeRunner.withBean(MessageSender.class, () -> appSender)`: the context's `MessageSender` is `appSender`.

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -B -q test -Dtest='ExecutorMessageSenderTest,SessionBotAutoConfigurationTest'`
Expected: compilation failure.

- [ ] **Step 3: Implement**

- `MessageSender`: the spec's interface with its javadoc lines; interface javadoc: each `Mono` is cold, runs on `boundedElastic`, completes on success and fails with `TelegramCallException` or a subtype.
- `ExecutorMessageSender` (`@Slf4j`): one private `<T> Mono<T> call(PartialBotApiMethod<T> method, String chatId)` = `Mono.fromCallable(() -> executor.executeOrThrow(method))` on `boundedElastic`, a `null` result turned into a failure, any `Throwable` mapped through `TelegramCallClassifier.classify`. `chatId` comes from `TelegramCallClassifier.chatIdOf(method)` except in `delete`, which passes its argument. `edit` resumes `isNotModified` failures to empty, `delete` resumes `isAlreadyDeleted` ones; a resumed failure is logged at `DEBUG`. Every failure that reaches the caller is logged once at `WARN` with method name, chat id, simple class name and description; the stack trace only when `getErrorCode()` is `null`. `delete(chatId, ids)`: drop `null`s, distinct in first-seen order, chunks of 100, `concatMap` over `DeleteMessages`.
- Auto-configuration: `@Bean @ConditionalOnMissingBean public MessageSender messageSender(MessageExecutor messageExecutor)` returning `new ExecutorMessageSender(messageExecutor)`.
- README, new section `## Sending from your own code`: what `MessageSender` is for (code outside a command's reply: schedulers, notifiers, cards), the four examples from the spec's "What a bot does with it", the three failure types and what each means, that every `Mono` is cold and that there is no timeout of its own. Add `MessageSender` to the by-type list in "Overriding beans".
- CHANGELOG, under `## 0.3.0 — unreleased`, `### Added`: one entry for `MessageSender` (methods, cold `Mono`s, success remapping, no timeout) and the three exceptions; one for `MessageExecutor.executeOrThrow` (default method, existing implementations unchanged).
- CLAUDE.md, the new section: `MessageSender` is the reactive way for app code to send/edit/delete, failing with the classified `TelegramCallException` types, built over `MessageExecutor.executeOrThrow`.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -B -q test -Dtest='ExecutorMessageSenderTest,SessionBotAutoConfigurationTest'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/MessageSender.java \
  src/main/java/io/github/baevkir/sessionbot/internal/ExecutorMessageSender.java \
  src/main/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotAutoConfiguration.java \
  src/test/java/io/github/baevkir/sessionbot/internal/ExecutorMessageSenderTest.java \
  src/test/java/io/github/baevkir/sessionbot/autoconfigure/SessionBotAutoConfigurationTest.java \
  README.md CHANGELOG.md CLAUDE.md
git commit -m "feat: MessageSender sends, edits and deletes and says why a call failed"
```

---

### Task 4: Commands may return a `MessageSender` `Mono`

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/InvocationResultResolver.java`
- Modify: `src/test/java/io/github/baevkir/sessionbot/fixtures/EchoCommand.java`
- Create: `src/test/java/io/github/baevkir/sessionbot/internal/InvocationResultResolverTest.java`
- Modify: `src/test/java/io/github/baevkir/sessionbot/internal/CommandsDispatcherTest.java`, `src/test/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandlerTest.java`
- Modify: `README.md` (the new section), `CHANGELOG.md` (0.3.0 "Changed"), `CLAUDE.md` (the `InvocationResultResolver` line under "Command dispatch")

**Interfaces:**
- Consumes: nothing from earlier tasks (a fixture returns a plain `Message`, which is what `send` emits).
- Produces: `InvocationResultResolver.resolve()` keeps its signature and skips non-method elements.

- [ ] **Step 1: Write the failing tests**

Fixture methods added to `EchoCommand`:

```java
@CommandMethod(arguments = "sent")
public Mono<Message> sent() {
    return Mono.just(Fixtures.message(Fixtures.CHAT_ID, 500, "sent"));
}

@CommandMethod(arguments = "sentAfter&{word}")
public Mono<Message> sentAfter(@Parameter("word") String word) {
    return Mono.just(Fixtures.message(Fixtures.CHAT_ID, 501, word));
}
```

- `InvocationResultResolverTest` (`before`/`after` are `SendMessage`s, `message` a fixture `Message`):
  - `skipsElementsThatAreNotTelegramMethods` — `of(Flux.just(before, message, Boolean.TRUE, List.of(message), after)).resolve()` emits `before`, `after`, completes.
  - `aCollectionKeepsItsMethodsInOrder` — `of(List.of(before, message, after))` emits `before`, `after`.
  - `aSingleValueThatIsNotAMethodResolvesToNothing` — `of(message)` completes empty.
- `CommandsDispatcherTest`, nested class "results that are not Telegram methods": `invoke(ctx("/echo?sent"))` has no errors and its invocation completes empty under `StepVerifier`.
- `TelegramUpdateHandlerTest`:
  - `aCommandReturningAMessageSendsNoErrorReply` — updates `/echo?sent`: `handleUpdates` emits no `SendMessage` and completes.
  - `aCommandReturningAMessageCleansUpItsPrompt` — updates `/echo?sentAfter` (message 100), then `callbackUpdate(2, CHAT_ID, 101, "hi")`: collected output has exactly one `SendMessage` (the prompt, no error reply) and at least one `DeleteMessage`, and completes.

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -B -q test -Dtest='InvocationResultResolverTest,CommandsDispatcherTest,TelegramUpdateHandlerTest'`
Expected: FAIL — `ClassCastException` (`Message` cannot be cast to `PartialBotApiMethod`) in the resolver and dispatcher tests; the handler tests see the generic error `SendMessage`.

- [ ] **Step 3: Implement**

`InvocationResultResolver.resolve()`: replace the cast with a filter. A private `isMethod(Object value)` returns `value instanceof PartialBotApiMethod`, logging a skipped value's class at `DEBUG`; publisher and collection elements are filtered with it, and a single non-method value resolves to `Mono.empty()`. Remove `resolveFlatType`.

Docs: README's "Sending from your own code" gains one paragraph — a command method may return any `MessageSender` `Mono` (`return sender.send(card)`); values that are not Telegram methods are skipped. CHANGELOG `### Changed` under 0.3.0: a value a command returns that is not a Telegram method is skipped instead of failing the command with `ClassCastException`. CLAUDE.md: extend the `InvocationResultResolver` line with "elements that are not a `PartialBotApiMethod` (e.g. the `Message` a `MessageSender.send` emits) are skipped".

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -B -q test -Dtest='InvocationResultResolverTest,CommandsDispatcherTest,TelegramUpdateHandlerTest'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/InvocationResultResolver.java \
  src/test/java/io/github/baevkir/sessionbot/fixtures/EchoCommand.java \
  src/test/java/io/github/baevkir/sessionbot/internal/InvocationResultResolverTest.java \
  src/test/java/io/github/baevkir/sessionbot/internal/CommandsDispatcherTest.java \
  src/test/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandlerTest.java \
  README.md CHANGELOG.md CLAUDE.md
git commit -m "feat: a command may return what MessageSender emits"
```

---

### Task 5: Whole build and pull request

- [ ] **Step 1: Run the whole build**

Run: `mvn -B clean verify`
Expected: `BUILD SUCCESS`, `Tests run:` above 353 with 0 failures and 0 errors.

- [ ] **Step 2: Check nothing new is untracked**

Run: `git status --short`
Expected: only `?? .claude/` and `?? target/`.

- [ ] **Step 3: Push and open the pull request**

Push over SSH (`git push git@github.com:baevkir/sessionbot-telegram-spring-boot-starter.git feature/message-sender`), set the upstream, open a PR to `master` titled `feat: MessageSender, send/edit/delete with typed failures` whose body says `Closes #24`, lists the four commits' effects, and names the rollout checks on a real bot from the spec.

- [ ] **Step 4: Merge after green CI**

Wait for the `build` check; merge with `gh pr merge --merge`; delete the branch; fast-forward local `master`.
