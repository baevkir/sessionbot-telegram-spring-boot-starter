# Message References and Send Results Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The starter's sending path speaks `SentMessage` (what a send gave) and `MessageRef` (a chat, ephemeral or
inline message, which knows how to edit and delete itself). Every existing signature stays.

**Architecture:**
- `MessageRef` and `SentMessage` are plain values in the root package.
- The layers adopt them bottom-up:
  1. the executor and `MessageSender` (`sendOrThrow`, `sendWithResult`, `delete(MessageRef)`);
  2. `CommandContext` (the tapped message's ref);
  3. `ScreenSender` and `Response` (show and remove by ref, with a fallback per kind);
  4. the self-deleting messages, the close button and a command's clean-up.
- Old methods delegate to the new ones. New interface methods are defaults built on the old ones.

**Tech Stack:** Java 25, Spring Boot 4.2, Reactor, telegrambots 10.4.0, Lombok, JUnit 5, AssertJ, Mockito, StepVerifier.

**Spec:** `docs/superpowers/specs/2026-12-05-message-refs-design.md` (#89)

## Global Constraints

- Only current telegrambots API: the build fails on any javac warning, deprecations included.
- Additive API only. Every existing signature keeps compiling and behaves as today for chat messages, self-deleting
  messages and cards (the spec's first anti-goal).
- Content meant for one person never reaches a whole chat.
  - `MessageRef.of` fails rather than guess a `Chat` ref for a message with an `ephemeralMessageId` or a
    `receiverUser` but not both.
  - An `Ephemeral` card's fallback sends to its receiver only.
- No real-bot check in this plan; it moves to #80 (owner's decision).
- Java style:
  - members public-first, nested types and records last;
  - no one-letter identifiers except `i`/`j` loop indexes;
  - javadoc of a sentence or two;
  - SLF4J without `ex.getMessage()` next to `ex`;
  - `getFirst()`/`getLast()`.
- Lines stay within 120 characters, as in the codebase.
- Commits carry no AI attribution. Never stage `target/`, `.idea/`, `.claude/` or other IDE/OS files.
- Tests: one class is `mvn -B -q test -Dtest=<Class>`. The whole build is
  `mvn -B -q clean verify > <workspace>/verify.log 2>&1`; read the log's tail.

## Review Focus

1. **An app's own `MessageSender` or `ScreenSender` that implements only the old methods** must keep working once
   the starter calls `sendWithResult`, `delete(MessageRef)` and `show(MessageRef, …)`. The default methods carry it.
   Tests: Task 2 (`MessageSenderDefaultsTest`), Task 4 (`aCustomScreenSenderShowsOnAChatRefThroughItsOldShow`) and
   Task 6 (`aSenderWithOnlyTheOldMethodsStillDeletesAChatMessage`).
2. **A Mockito mock of `MessageSender`** in an app's tests answers `null` for the new default methods. The
   CHANGELOG says to stub `sendWithResult` and `delete(MessageRef)` (Task 2), since no code can fix this.
3. **A card the bot can no longer read** (`InaccessibleMessage`) is sent anew by `onCard` and `showOnCard`, and
   is still deleted by the close button and `deleteCard`. Tests: Task 4 (`showOnCardSendsAnewForAnInaccessibleCard`)
   and the existing `aCloseTapOnAnInaccessibleMessageStillDeletesIt`, which must stay green.
4. **A business message whose delete Telegram refuses** loses its keyboard through its own connection. Test:
   Task 5 (`aRefusedBusinessDeleteDropsTheKeyboardThroughItsConnection`).
5. **A prompt that `MessageRef.of` refuses** (an ephemeral id without a receiver) must not break the command's
   clean-up: it is skipped with a WARN, and the rest is deleted. Test: Task 6
   (`aPromptWhoseRefIsRefusedIsSkippedInTheCleanUp`).

---

### Task 1: `MessageRef` and `SentMessage`

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/MessageRef.java`, `src/main/java/io/github/baevkir/sessionbot/SentMessage.java`
- Modify: `src/test/java/io/github/baevkir/sessionbot/fixtures/Fixtures.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/MessageRefTest.java`, `src/test/java/io/github/baevkir/sessionbot/SentMessageTest.java`

**Interfaces:**
- Produces:
  ```java
  public sealed interface MessageRef permits MessageRef.Chat, MessageRef.Ephemeral, MessageRef.Inline {
      static MessageRef of(MaybeInaccessibleMessage message);
      static MessageRef chat(String chatId, int messageId);                                  // no business connection
      static MessageRef ephemeral(String chatId, long receiverUserId, int ephemeralMessageId);
      static MessageRef inline(String inlineMessageId);
      BotApiMethod<? extends Serializable> editText(String text, String parseMode, InlineKeyboardMarkup keyboard);
      BotApiMethod<? extends Serializable> editKeyboard(InlineKeyboardMarkup keyboard);    // null removes it
      Optional<BotApiMethod<Boolean>> delete();                                              // empty for Inline
      record Chat(String chatId, int messageId, String businessConnectionId) implements MessageRef { }
      record Ephemeral(String chatId, long receiverUserId, int ephemeralMessageId) implements MessageRef { }
      record Inline(String inlineMessageId) implements MessageRef { }
  }
  public final class SentMessage {          // Lombok @EqualsAndHashCode @ToString
      static SentMessage of(SendMessageResult result);   // non-null; telegrambots already enforces one variant
      static SentMessage of(Message message);            // non-null
      boolean callbackOnly();
      Optional<Message> message();
      Optional<MessageRef> ref();                        // MessageRef.of(message); empty when callback-only
  }
  ```
- Fixtures produced:
  - `Fixtures.user(long id, String username)`;
  - `Fixtures.businessMessage(long chatId, int messageId, String businessConnectionId)`, which is `message(...)` plus
    the connection;
  - `Fixtures.ephemeralMessage(long chatId, int ephemeralMessageId, User receiver)`: a supergroup chat, with
    `ephemeralMessageId` and `receiverUser` (`null` allowed). It has no `messageId`, since Telegram's value is
    unknown until #80's check.

- [ ] **Step 1: Write the failing tests.** `CHAT = "4242"` (`Fixtures.CHAT_ID`). `user("tester")` has id 7.
  Compare telegrambots methods with `usingRecursiveComparison()`.

```java
// MessageRefTest
@Test void aPlainMessageIsAChatRef()               // of(message(CHAT_ID, 5, "x")) == new Chat("4242", 5, null)
@Test void aBusinessMessageKeepsItsConnection()    // of(businessMessage(CHAT_ID, 5, "bc-1")) == new Chat("4242", 5, "bc-1")
@Test void anEphemeralMessageIsAnEphemeralRef()    // of(ephemeralMessage(CHAT_ID, 9, user(8L, "member"))) == new Ephemeral("4242", 8L, 9)
@Test void anEphemeralMessageWithoutItsReceiverIsRefused()   // of(ephemeralMessage(CHAT_ID, 9, null)) -> IllegalArgumentException
@Test void aReceiverWithoutAnEphemeralIdIsRefused()          // message(...) with receiverUser set -> IllegalArgumentException
@Test void anInaccessibleMessageIsAChatRef()       // InaccessibleMessage(chat 4242, messageId 5, date 0) -> new Chat("4242", 5, null)
@Test void aChatRefUsesTheChatMethods() {
    var ref = MessageRef.chat("4242", 5);
    assertThat(ref.editText("t", ParseMode.HTML, keyboard)).usingRecursiveComparison().isEqualTo(
        EditMessageText.builder().chatId("4242").messageId(5).text("t").parseMode(ParseMode.HTML).replyMarkup(keyboard).build());
    assertThat(ref.editKeyboard(null)).usingRecursiveComparison().isEqualTo(
        EditMessageReplyMarkup.builder().chatId("4242").messageId(5).build());
    assertThat(ref.delete()).get().usingRecursiveComparison().isEqualTo(DeleteMessage.builder().chatId("4242").messageId(5).build());
}
@Test void aBusinessRefEditsThroughItsConnectionAndDeletesAsTheBusiness()
    // edits carry businessConnectionId "bc-1"; delete() is
    // DeleteBusinessMessages.builder().businessConnectionId("bc-1").messageIds(List.of(5)).build()
@Test void anEphemeralRefUsesTheEphemeralMethods()
    // ephemeral("4242", 8L, 9): EditEphemeralMessageText(chatId, receiverUserId 8, ephemeralMessageId 9, text,
    // parseMode, replyMarkup), EditEphemeralMessageReplyMarkup(same ids, markup), DeleteEphemeralMessage(same ids)
@Test void anInlineRefEditsByItsIdAndCannotBeDeleted()
    // inline("inl-1"): EditMessageText / EditMessageReplyMarkup with inlineMessageId "inl-1" and no chatId; delete() empty
@Test void aRefNeedsItsIdentity()                  // new Chat(null, 5, null), new Ephemeral(null, 8, 9), new Inline(null) -> NullPointerException

// SentMessageTest
@Test void aSentMessageHasItsMessageAndRef()       // of(SendMessageResult.message(m)): callbackOnly false, message() contains m, ref() contains chat("4242", 5)
@Test void aCallbackOnlyReplyHasNeitherMessageNorRef()   // of(SendMessageResult.callbackSuccess()): callbackOnly true, both empty
@Test void anEphemeralMessageGivesAnEphemeralRef()       // of(ephemeralMessage(CHAT_ID, 9, user(8L, "member"))).ref() contains ephemeral("4242", 8L, 9)
@Test void resultsOfTheSameMessageAreEqual()             // of(m).equals(of(SendMessageResult.message(m)))
```

- [ ] **Step 2: Run them to see them fail.** Run
  `mvn -B -q test -Dtest='MessageRefTest,SentMessageTest'`. Expected: compilation fails (`MessageRef` and
  `SentMessage` do not exist).
- [ ] **Step 3: Implement `MessageRef` and `SentMessage`** with the signatures above.
  - `of` reads a `Message`'s `getEphemeralMessageId()`, `getReceiverUser()` and `getBusinessConnectionId()`, and an
    `InaccessibleMessage`'s chat and id. `chatId` is `String.valueOf(chat id)`.
  - Records `requireNonNull` their string identity.
  - `Ephemeral`'s javadoc says one sentence: Telegram may reuse an ephemeral id once its message is deleted or
    expires, so don't keep such a ref long.
- [ ] **Step 4: Run them to see them pass.** Run `mvn -B -q test -Dtest='MessageRefTest,SentMessageTest'`.
  Expected: PASS.
- [ ] **Step 5: Commit.**
  `git add` the two classes, the two tests and `Fixtures.java`, then
  `git commit -m "feat: MessageRef and SentMessage (#89)"`.

### Task 2: Sending with results and deleting by ref

**Files:**
- Modify:
  - `src/main/java/io/github/baevkir/sessionbot/MessageExecutor.java`
  - `src/main/java/io/github/baevkir/sessionbot/MessageSender.java`
  - `src/main/java/io/github/baevkir/sessionbot/internal/TelegramClientMessageExecutor.java`
  - `src/main/java/io/github/baevkir/sessionbot/internal/ExecutorMessageSender.java`
  - `src/main/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandler.java` (both `messageExecutor.execute`
    call sites, today lines ~406 and ~664)
  - `README.md` (section "Sending from your own code"), `CHANGELOG.md`, `CLAUDE.md` ("Sending from app code")
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/MessageExecutorTest.java`, `ExecutorMessageSenderTest.java`,
  `TelegramUpdateHandlerTest.java`; create `src/test/java/io/github/baevkir/sessionbot/MessageSenderDefaultsTest.java`

**Interfaces:**
- Consumes: `SentMessage.of(SendMessageResult)`, `SentMessage.of(Message)`, `MessageRef.delete()`, `MessageRef.Chat`
  (Task 1).
- Produces:
  ```java
  // MessageExecutor
  default SentMessage sendOrThrow(PartialBotApiMethod<Message> method) throws TelegramApiException; // SentMessage.of(executeOrThrow(method))
  // MessageSender
  default Mono<SentMessage> sendWithResult(PartialBotApiMethod<Message> method);  // send(method).map(SentMessage::of)
  default Mono<Void> delete(MessageRef ref);
  ```
  - `delete(MessageRef)` by default:
    - a `Chat` ref without a business connection goes to `delete(chatId, messageId)`;
    - any other ref with a delete goes to `execute(method).then()`;
    - an `Inline` ref completes without a call.

- [ ] **Step 1: Write the failing tests.**

```java
// MessageExecutorTest (TelegramClientMessageExecutor over the mocked TelegramClient)
@Test void aCallbackOnlySendMessageGoesThroughExecuteWithResult()
    // SendMessage with EphemeralMessageParameters(callbackQueryId "cb-1"); executeWithResult(reply) -> callbackSuccess()
    // sendOrThrow(reply).callbackOnly() is true; verify(telegramClient, never()).execute(any(BotApiMethod.class))
@Test void aCallbackOnlyPhotoGoesThroughExecuteWithResult()   // the same with SendPhoto
@Test void anOrdinarySendGivesItsMessage()   // plain SendMessage; execute -> message; sendOrThrow(...).message() contains it; executeWithResult never
@Test void aCallbackOnlySendWithoutAResultFails()   // executeWithResult -> null: TelegramApiException
@Test void executeOrThrowRefusesACallbackOnlySendMessageBeforeSendingIt()
    // assertThatThrownBy(() -> executor.executeOrThrow(reply)).isInstanceOf(TelegramApiException.class)
    //     .hasMessageContaining("sendOrThrow"); verifyNoInteractions(telegramClient)
// existing aCallbackOnlyReplyIsRefusedBeforeItIsSent: its message now also contains "sendOrThrow"
@Test void theDefaultSendOrThrowWrapsExecuteOrThrow()   // an anonymous MessageExecutor whose execute returns m: sendOrThrow(send).message() contains m

// ExecutorMessageSenderTest (mocked MessageExecutor; the existing answer(code, description) helper)
@Test void sendWithResultEmitsWhatTheExecutorSent()   // executor.sendOrThrow(card) -> callbackSuccess: emits callbackOnly true
@Test void sendWithResultClassifiesARefusal()   // sendOrThrow throws answer(403, "Forbidden: bot was blocked by the user"): ChatUnavailableException
@Test void deletingAnEphemeralRefUsesDeleteEphemeralMessage()
    // delete(MessageRef.ephemeral("42", 8L, 9)): executeOrThrow(DeleteEphemeralMessage chatId "42", receiverUserId 8, ephemeralMessageId 9)
@Test void deletingAnEphemeralMessageAlreadyGoneCompletes()   // executeOrThrow throws answer(400, "Bad Request: message to delete not found"): verifyComplete
@Test void deletingABusinessRefUsesDeleteBusinessMessages()
@Test void deletingAnInlineRefMakesNoCall()   // verifyComplete; verify(executor, never()).executeOrThrow(any())

// MessageSenderDefaultsTest: a private OldSender implements only MessageSender's abstract methods and records calls
@Test void theDefaultSendWithResultWrapsSend()   // OldSender.send -> m: sendWithResult emits SentMessage.of(m)
@Test void theDefaultDeleteOfAChatRefUsesTheOldDelete()   // delete(MessageRef.chat("4242", 5)) records delete("4242", 5)
@Test void theDefaultDeleteOfAnEphemeralRefExecutesItsMethod()   // records execute(DeleteEphemeralMessage)
@Test void theDefaultDeleteOfAnInlineRefMakesNoCall()

// TelegramUpdateHandlerTest (real TelegramClientMessageExecutor over the mocked TelegramClient)
@Test void aCallbackOnlyReplyAHandlerReturnsIsSent()
    // an UpdateHandler (as the #84 tests build one) returns a callback-only SendMessage:
    // verify(telegramClient).executeWithResult(reply); the stream completes
@Test void aFailingCallbackOnlyReplyIsLoggedAndTheChatGoesOn()
    // executeWithResult throws TelegramApiException: the next update of the same chat is still dispatched
```

- [ ] **Step 2: Run them to see them fail.** Run
  `mvn -B -q test -Dtest='MessageExecutorTest,ExecutorMessageSenderTest,MessageSenderDefaultsTest,TelegramUpdateHandlerTest'`.
  Expected: compilation fails (no `sendOrThrow`, `sendWithResult`, `delete(MessageRef)`).
- [ ] **Step 3: Implement.**
  - `TelegramClientMessageExecutor.sendOrThrow`: a `CallbackReplyMethod` whose `isCallbackOnly()` goes through
    `telegramClient.executeWithResult(reply)`.
    - `UnsupportedOperationException` and a `null` result become a `TelegramApiException`, as `sendWithResult` does
      today.
    - Anything else is `SentMessage.of(executeOrThrow(method))`.
  - `executeOrThrow`: before its `switch`, a callback-only `CallbackReplyMethod` is refused with
    `TelegramApiException("A callback-only reply (<Class>) has no message: send it with sendOrThrow")`. Note that
    `SendMessage` is a `BotApiMethod` and would otherwise reach `telegramClient.execute`.
  - `ExecutorMessageSender`:
    - `sendWithResult` runs `messageExecutor.sendOrThrow` like `call()` runs `executeOrThrow`: cold, on
      `boundedElastic`, classified, `reported`;
    - `delete(MessageRef)` runs `ref.delete()` through `reported(done(call(...), isAlreadyDeleted))`, and empty
      completes.
  - `TelegramUpdateHandler`: one private `Serializable execute(PartialBotApiMethod<?> method)` serves both call
    sites.
    - A callback-only `CallbackReplyMethod` goes through `messageExecutor.sendOrThrow`. A failure is logged at ERROR
      as `TelegramClientMessageExecutor.execute` logs it, and the method returns `null`. Nothing is recorded as a
      question.
    - Everything else goes through `messageExecutor.execute`, as today.
  - `OfflineMessageSender` keeps the defaults.
  - Docs:
    - **README:** `sendWithResult` for a send that may give no message (a reply only the tapper sees), and
      `delete(MessageRef)` with one sentence on `MessageRef`'s three kinds.
    - **CHANGELOG 0.6.0, Added:** `MessageRef`, `SentMessage`, `MessageExecutor.sendOrThrow`,
      `MessageSender.sendWithResult` and `delete(MessageRef)`.
    - **CHANGELOG 0.6.0, Changed:** a Mockito mock of `MessageSender` must stub `sendWithResult` and
      `delete(MessageRef)`, since the starter calls them.
    - **CLAUDE.md:** one sentence in "Sending from app code".
- [ ] **Step 4: Run them to see them pass.** Run the Step 2 command. Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -am "feat: send with a result and delete any message by its ref (#89)"`,
  after `git add` of `MessageSenderDefaultsTest.java`.

### Task 3: The tapped message's ref in `CommandContext`

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/TappedMessages.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/CommandContext.java`, `Fixtures.java`, `CHANGELOG.md`
- Test: `src/test/java/io/github/baevkir/sessionbot/CommandContextTest.java`

**Interfaces:**
- Consumes: `MessageRef.of`, `MessageRef.ephemeral`, `MessageRef.inline` (Task 1).
- Produces:
  ```java
  // internal
  public final class TappedMessages { public static Optional<MessageRef> refOf(UpdateWrapper update); }
  // CommandContext
  default Optional<MessageRef> getCallbackMessageRef();          // the latest update's tap, else the opening one's
  default Optional<MessageRef> getOpeningCallbackMessageRef();   // refOf(getCommandUpdate())
  ```
  - `refOf` maps each tap as follows:
    - a tap on a `Message` gives `MessageRef.of(message)`, except that an ephemeral message with no
      `receiverUser` takes the tapper (`callbackQuery.getFrom()`) as the receiver;
    - a tap on an inline message gives `inline(inlineMessageId)`;
    - no tap gives empty.
  - `getCallbackMessageRef` mirrors `ConversationState.getCallbackMessage()`.
- Fixture produced: `Fixtures.ephemeralTapUpdate(int updateId, long chatId, int ephemeralMessageId, User receiver,
  String data)`, from `user("tester")` on `ephemeralMessage(...)`.

- [ ] **Step 1: Write the failing tests.**

```java
@Test void aTapOnAChatMessageGivesItsChatRef()   // of(callbackUpdate(1, CHAT_ID, 5, "/go")).getOpeningCallbackMessageRef() contains chat("4242", 5)
@Test void aTapOnAnInlineMessageGivesItsInlineRef()   // of(inlineTapUpdate(1, "inl-1", "/go")) -> inline("inl-1")
@Test void aTapOnAnEphemeralMessageGivesItsEphemeralRef()   // ephemeralTapUpdate(1, CHAT_ID, 9, user(8L, "member"), "/go") -> ephemeral("4242", 8L, 9)
@Test void anEphemeralReplyWithoutReceiverTakesTheTapper()   // receiver null -> ephemeral("4242", 7L, 9)
@Test void withoutATapThereIsNoRef()   // messageUpdate: both accessors empty
@Test void theLatestTapWinsOverTheOpeningOne()
    // ConversationState opened by wrap(callbackUpdate(1, CHAT_ID, 5, "/order")), then addUpdate(answerWrapper(2, 6, "buy")):
    // getCallbackMessageRef contains chat("4242", 6); getOpeningCallbackMessageRef contains chat("4242", 5)
```

- [ ] **Step 2: Run them to see them fail.** Run `mvn -B -q test -Dtest=CommandContextTest`. Expected:
  compilation fails.
- [ ] **Step 3: Implement** `TappedMessages` and the two defaults. Javadoc: one sentence each. Add a CHANGELOG
  Added line for the two accessors.
- [ ] **Step 4: Run them to see them pass.** Same command. Expected: PASS.
- [ ] **Step 5: Commit.** `git add` `TappedMessages.java`, then
  `git commit -am "feat: the tapped message's ref in CommandContext (#89)"`.

### Task 4: `ScreenSender` on refs

**Files:**
- Modify:
  - `src/main/java/io/github/baevkir/sessionbot/screen/ScreenSender.java`
  - `src/main/java/io/github/baevkir/sessionbot/internal/MessageScreenSender.java`
  - `README.md` (the `ScreenSender` part of the screens section), `CHANGELOG.md`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/MessageScreenSenderTest.java`

**Interfaces:**
- Consumes:
  - from Task 1: `MessageRef.editText`, `MessageRef.of` and the three record kinds;
  - from Task 3: `CommandContext.getOpeningCallbackMessage()` and `getOpeningCallbackMessageRef()`.
- Produces:
  ```java
  // ScreenSender (defaults, so an app's own implementation keeps compiling)
  default Mono<MessageRef> show(MessageRef card, Screen screen, User viewer);
      // Chat without connection -> show(chatId, messageId, screen, viewer).map(MessageRef::of).defaultIfEmpty(card);
      // otherwise Mono.error(UnsupportedOperationException)
  default Mono<MessageRef> showOnCard(CommandContext context, Screen screen);   // onCard(context, screen).map(MessageRef::of)
  // MessageScreenSender (public, for ResponseExecutor)
  public Mono<MessageRef> show(MessageRef card, ScreenRenderer.Rendered rendered);
  public Mono<MessageRef> showOnCard(CommandContext context, ScreenRenderer.Rendered rendered);
  ```
- **Behaviour.** One private path implements both the old and the new methods: an internal
  `record Shown(MessageRef ref, Message sent)`, where `sent` is `null` after an edit.
  - **Edit:** `messageSender.edit(card.editText(html, ParseMode.HTML, keyboard))`, which emits the card.
  - **Fallback on `MessageUnavailableException`:**
    - `Chat`: a `SendMessage` to `chatId`, with its `businessConnectionId` when set;
    - `Ephemeral`: a `SendMessage` to `chatId` with `EphemeralMessageParameters.receiverUserId(receiver)`;
    - `Inline`: DEBUG, then the same error.
  - **`showOnCard`:**
    - an opening card that is not a `Message` (inaccessible) is sent anew;
    - else the opening ref (a `Message`'s, or `Inline`) is shown;
    - else a send to the chat.
  - **Old `onCard`:**
    - after an edit, emits the card `Message` the context holds, or nothing for an inline card;
    - after a fallback, emits the sent message.
  - **Old `show(chatId, messageId, …)`:** completes empty after an edit, and emits the sent message after a fallback.

- [ ] **Step 1: Write the failing tests** (mocked `MessageSender`; `MessageUnavailableException` built as the existing
  test builds it).

```java
@Test void showOnAChatRefEditsItAndEmitsIt()   // expectNext(chat(CHAT, 5)); edit is EditMessageText messageId 5; send never
@Test void showOnAnEphemeralRefEditsItWithItsOwnMethod()   // edit is EditEphemeralMessageText receiverUserId 8, ephemeralMessageId 9
@Test void aGoneEphemeralCardIsSentAnewToItsReceiverOnly()
    // edit fails; send -> ephemeralMessage(CHAT_ID, 10, user(8L, "member")); expectNext(ephemeral(CHAT, 8L, 10));
    // the SendMessage's ephemeralMessageParameters.receiverUserId is 8
@Test void aGoneInlineCardFailsWithoutSending()   // expectError(MessageUnavailableException.class); send never
@Test void aGoneBusinessCardIsSentAnewThroughItsConnection()   // the SendMessage's businessConnectionId is "bc-1"
@Test void showOnCardEditsAnInlineCard()   // context of(inlineTapUpdate(1, "inl-1", "/go")): expectNext(inline("inl-1")); edit has inlineMessageId "inl-1"
@Test void showOnCardSendsAnewForAnInaccessibleCard()   // opening tap on an InaccessibleMessage: send once, edit never; emits the sent message's ref
@Test void onCardOnAnInlineCardEmitsNothingAfterTheEdit()   // old API: verifyComplete with no element
@Test void onCardOnAGoneEphemeralCardNeverSendsPublicly()   // old API: the fallback SendMessage carries the receiver
@Test void aCustomScreenSenderShowsOnAChatRefThroughItsOldShow()
    // a minimal ScreenSender whose show(chatId, messageId, ...) completes empty: show(chat(CHAT, 5), ...) emits that ref;
    // show(inline("inl-1"), ...) fails with UnsupportedOperationException
```

- [ ] **Step 2: Run them to see them fail.** Run `mvn -B -q test -Dtest=MessageScreenSenderTest`. Expected:
  compilation fails.
- [ ] **Step 3: Implement** as above.
  - The existing `MessageScreenSenderTest` cases keep their assertions.
  - README: `show(MessageRef, …)` and `showOnCard` next to `show(chatId, messageId, …)` and `onCard`.
  - CHANGELOG Added: the two methods. CHANGELOG Changed:
    - `onCard` on an ephemeral card edits it, and its fallback reaches only the receiver;
    - on an inline card, it edits it.
- [ ] **Step 4: Run them to see them pass.** Same command. Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -am "feat: ScreenSender shows a screen on any kind of message (#89)"`.

### Task 5: `Response` steps on refs

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/screen/Response.java`, `src/main/java/io/github/baevkir/sessionbot/internal/ResponseExecutor.java`, `README.md` (the `Response` table or list), `CHANGELOG.md`
- Test: `src/test/java/io/github/baevkir/sessionbot/screen/ResponseTest.java`, `src/test/java/io/github/baevkir/sessionbot/internal/ResponseExecutorTest.java`

**Interfaces:**
- Consumes:
  - from Task 2: `MessageSender.delete(MessageRef)`;
  - from Task 3: `CommandContext.getOpeningCallbackMessageRef()`;
  - from Task 4: `MessageScreenSender.show(MessageRef, Rendered)` and `showOnCard(CommandContext, Rendered)`.
- Produces:
  ```java
  public static Response edit(MessageRef card, Screen screen);     // Show step
  public static Response delete(MessageRef... messages);           // Remove step
  public record Show(MessageRef card, Screen screen) implements Step { }   // both non-null
  public record Remove(List<MessageRef> messages) implements Step { }      // List.copyOf: a null ref is an NPE
  // Step permits OnCard, Send, Edit, DeleteCard, Delete, Show, Remove
  ```
- **`ResponseExecutor` steps:**
  - `OnCard` → `screens.showOnCard(context, rendered)`;
  - `Edit` → `screens.show(MessageRef.chat(chatId, id), rendered)`;
  - `Show` → `screens.show(card, rendered)`;
  - `DeleteCard` → `remove(getOpeningCallbackMessageRef())`, or DEBUG when there is none;
  - `Delete` → `remove(chat(chatId, id))` for each id, where a `null` id is skipped (as `delete(chatId, null)` made no
    call);
  - `Remove` → `remove(ref)` for each ref, in order.
- **`remove(ref)`:**
  - a ref with no delete (inline) → `messageSender.edit(ref.editKeyboard(null))`;
  - else `messageSender.delete(ref)`, and on `MessageUnavailableException` → `messageSender.edit(ref.editKeyboard(null))`;
  - then `failed(...)` as today.

- [ ] **Step 1: Write the failing tests.** In `ResponseExecutorTest.setUp`, also stub
  `sender.delete(any(MessageRef.class))` to `Mono.empty()`. Existing verifications of `delete(CHAT, id)` become
  `delete(MessageRef.chat(CHAT, id))`.

```java
// ResponseTest
@Test void editOfARefIsAShowStep()   // Response.edit(ref, screen).steps() containsExactly(new Response.Show(ref, screen))
@Test void deleteOfRefsIsARemoveStep()   // Response.delete(refA, refB).steps() containsExactly(new Response.Remove(List.of(refA, refB)))
@Test void aRemoveStepRefusesANullRef()   // Response.delete(refA, null) -> NullPointerException

// ResponseExecutorTest
@Test void aShowStepEditsItsRef()   // Response.edit(ephemeral(CHAT, 8L, 9), screen): edit is EditEphemeralMessageText
@Test void aRemoveStepDeletesEachRefInOrder()   // InOrder: delete(refA), delete(refB)
@Test void aRemoveTelegramRefusesLosesItsKeyboardInstead()   // delete(ref) -> MessageUnavailableException: edit(ref.editKeyboard(null))
@Test void removingAnInlineMessageOnlyDropsItsKeyboard()   // edit is EditMessageReplyMarkup inlineMessageId "inl-1"; delete never
@Test void deleteCardOfAnEphemeralCardDeletesItWithItsOwnMethod()   // context of(ephemeralTapUpdate(...)): delete(ephemeral(CHAT, 8L, 9))
@Test void aRefusedBusinessDeleteDropsTheKeyboardThroughItsConnection()   // the EditMessageReplyMarkup carries "bc-1"
```

- [ ] **Step 2: Run them to see them fail.** Run `mvn -B -q test -Dtest='ResponseTest,ResponseExecutorTest'`.
  Expected: compilation fails.
- [ ] **Step 3: Implement** as above. Javadoc on the two factories: one sentence each. README: the two new
  factories. CHANGELOG Added: `Response.edit(MessageRef, Screen)` and `Response.delete(MessageRef...)`.
- [ ] **Step 4: Run them to see them pass.** Same command. Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -am "feat: Response edits and deletes any kind of message (#89)"`.

### Task 6: Self-deleting messages, the close button and the clean-up on refs

**Files:**
- Modify:
  - `src/main/java/io/github/baevkir/sessionbot/internal/DeletionTimers.java`
  - `src/main/java/io/github/baevkir/sessionbot/internal/TimedSelfDeletingMessages.java`
  - `src/main/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandler.java` (`closeTapped`)
  - `src/main/java/io/github/baevkir/sessionbot/internal/DispatcherBotCommand.java` (the clean-up after `close()`)
  - `src/main/java/io/github/baevkir/sessionbot/SelfDeletingMessages.java` (one clause on `send`)
  - `CHANGELOG.md`, `CLAUDE.md` (the core-flow sentence about deleting prior messages)
- Test: `DeletionTimersTest.java`, `TimedSelfDeletingMessagesTest.java`, `TelegramUpdateHandlerTest.java`

**Interfaces:**
- Consumes:
  - from Task 1: `MessageRef.of` and `MessageRef.delete()`;
  - from Task 2: `MessageSender.sendWithResult` and `delete(MessageRef)`;
  - from Task 3: `TappedMessages.refOf`.
- Produces (internal, replacing the `(chatId, messageId)` versions):
  ```java
  public void schedule(MessageRef message, Duration ttl);
  public void cancel(MessageRef message);
  public Mono<Void> close(MessageRef message, InlineKeyboardMarkup keyboard);   // refused: edit(message.editKeyboard(withoutClose(keyboard)))
  ```
  - `pending` is keyed by the ref.
  - `TimedSelfDeletingMessages.send` works on `sendWithResult`. It schedules `sent.ref()` when present and emits
    `sent.message()`, so a callback-only send completes empty.
  - `SelfDeletingMessages.send`'s javadoc gains one clause saying exactly that.
  - `closeTapped` closes `TappedMessages.refOf(update)` after the same close-button check.
  - **The clean-up** emits the deletes of its refs in the same order as today, with distinct refs:
    - each question: `MessageRef.of(question)`, where an `IllegalArgumentException` is a WARN and the question is
      skipped;
    - each update's own message: `chat(chatId, id)`;
    - each update's tap: `TappedMessages.refOf(update)`.

  Each ref goes through `ref.delete()`, and an empty one is skipped.

- [ ] **Step 1: Write the failing tests.**
  - `DeletionTimersTest.setUp` stubs `sender.delete(any(MessageRef.class))` to `Mono.empty()`.
  - Existing calls move to `MessageRef.chat("42", id)`, and the existing verifications to `delete(MessageRef)`.
  - `TimedSelfDeletingMessagesTest` stubs `sendWithResult` where it stubbed `send`.
  - `TelegramUpdateHandlerTest.deletedIds()` keeps reading `DeleteMessage` ids.

```java
// DeletionTimersTest
@Test void anEphemeralMessageIsDeletedWithItsOwnRef()   // schedule(ephemeral("42", 8L, 9), TTL); advanceTimeBy(TTL): delete(ephemeral("42", 8L, 9))
@Test void aRefusedCloseOfAnEphemeralMessageDropsTheCloseButtonWithItsOwnMethod()   // the edit is EditEphemeralMessageReplyMarkup without the close row

// TimedSelfDeletingMessagesTest
@Test void aMessageForOneMemberIsDeletedAsAnEphemeralOne()   // sendWithResult -> of(ephemeralMessage(CHAT_ID, 9, user(8L, "member"))): after TTL delete(ephemeral(...))
@Test void aCallbackOnlySendCompletesEmptyAndSchedulesNothing()   // sendWithResult -> callbackSuccess: verifyComplete; after TTL no delete
@Test void aSenderWithOnlyTheOldMethodsStillDeletesAChatMessage()   // an OldSender (abstract methods only): after TTL it recorded delete("4242", 5)

// TelegramUpdateHandlerTest
@Test void aCloseTapOnAnEphemeralMessageDeletesItWithDeleteEphemeralMessage()
    // ephemeralTapUpdate(1, CHAT_ID, 9, user(8L, "member"), CLOSE_DATA) whose message's keyboard holds the close button:
    // the client executes DeleteEphemeralMessage(chatId "4242", receiverUserId 8, ephemeralMessageId 9)
@Test void anEphemeralPromptIsDeletedWithItsOwnMethodOnceTheCommandCompletes()
    // as aCommandReturningAMessageCleansUpItsPrompt, but the client answers the prompt's SendMessage with
    // ephemeralMessage(CHAT_ID, 9, user(8L, "member")): after the answer, DeleteEphemeralMessage(4242, 8, 9) is executed
@Test void aPromptWhoseRefIsRefusedIsSkippedInTheCleanUp()
    // the prompt comes back with an ephemeralMessageId and no receiver: the command still completes, and the
    // user's own messages are still deleted
```

- [ ] **Step 2: Run them to see them fail.** Run
  `mvn -B -q test -Dtest='DeletionTimersTest,TimedSelfDeletingMessagesTest,TelegramUpdateHandlerTest'`. Expected:
  compilation fails, or the new tests fail.
- [ ] **Step 3: Implement** as above.
  - CHANGELOG Changed: self-deleting messages, the close button and a command's clean-up delete a message of any
    kind with its own method.
  - CLAUDE.md: the clean-up deletes through `MessageRef`, not only `DeleteMessage`.
- [ ] **Step 4: Run them to see them pass.** Same command. Expected: PASS. Then run the whole build:
  `mvn -B -q clean verify > <workspace>/verify.log 2>&1; echo $?`. Expected: `0`, with no failures in
  `target/surefire-reports`.
- [ ] **Step 5: Commit.**
  `git commit -am "feat: self-deleting messages, the close button and the clean-up on message refs (#89)"`.
