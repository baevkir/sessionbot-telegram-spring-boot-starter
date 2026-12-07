# Ephemeral Messages Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Private commands (a conversation opened by an ephemeral message stays private) and private screens
(`Response.sendEphemeral` / `onCardEphemeral`) in group chats, on Telegram's ephemeral messages (#80).

**Architecture:** An update says whether it is ephemeral (`UpdateWrapper.isEphemeral`), a group conversation opened
by one is ephemeral (`CommandContext.isEphemeral`). One internal helper, `EphemeralSends`, turns a send into a
reply only the acting member sees (to their tap, else to their ephemeral message) or a standalone ephemeral message.
`TelegramUpdateHandler` delivers every send of an ephemeral conversation through it, falling back from the reply
form to the standalone one and dropping what Telegram still refuses; `MessageScreenSender` does the same for
screens. The menu marks `@BotCommand(ephemeral = true)` commands `is_ephemeral`. The spec's 15-second window is
judged by trying (the builder's call it leaves open): the reply form first, the standalone form when Telegram
refuses it, so no clock is involved; every form carries `receiver_user_id`, so none can come out public.

**Tech Stack:** Java 25, Spring Boot 4, Project Reactor, telegrambots 10.4.0, JUnit 5, AssertJ, Mockito,
StepVerifier.

**Spec:** `docs/superpowers/specs/2026-12-06-ephemeral-messages-design.md`

## Global Constraints

- Nothing of an ephemeral conversation, and no `...Ephemeral` screen, is ever sent publicly: a send that cannot be
  delivered privately is dropped with a WARN.
- Every ephemeral send the starter makes carries `receiver_user_id`; never `callback_query_id` alone (#99).
- No behaviour change for a bot that does not opt in: `ephemeral` defaults to `false`, new API is additive,
  `ScreenSender` gains a default method.
- Only current telegrambots API: no deprecated setter such as `SendMessage.setCallbackQueryId`; build
  `EphemeralMessageParameters` and `ReplyParameters` with their builders.
- The build fails on any javac warning; lines ≤ 120 characters.
- Java style: members public-first, private helpers after, nested types last; no one-letter identifiers; short
  javadoc; SLF4J without `ex.getMessage()` beside `ex`; `getFirst()` / `getLast()`.
- Run tests with `mvn -B -q test -Dtest=...`; the gate is `mvn -B -q clean verify`.

## Review Focus

1. **A re-ask in an ephemeral conversation** (an answer outside `onlyOptions`): the `param.notAnOption` prompt goes
   privately and is recorded, so its answer continues the conversation. Test in Task 4.
2. **`refreshContext` in an ephemeral conversation:** the refreshed state is still ephemeral. Test in Task 1.
3. **A send that sets its own `ephemeral_message_parameters`** in an ephemeral conversation is executed as the
   command built it. Test in Task 4.
4. **A reply whose replied-to message has an ephemeral id but no receiver** (its `MessageRef` cannot be built): no
   prompt matches, nothing throws. Test in Task 3.
5. **An ephemeral message in a private chat:** the conversation is not ephemeral and its clean-up never deletes
   message 0. Test in Task 1.

---

### Task 1: Ephemeral facts on updates and conversations

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/UpdateWrapper.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/CommandContext.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/ConversationState.java`
- Modify: `src/test/java/io/github/baevkir/sessionbot/fixtures/Fixtures.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/UpdateWrapperTest.java`,
  `src/test/java/io/github/baevkir/sessionbot/internal/ConversationStateTest.java`,
  `src/test/java/io/github/baevkir/sessionbot/internal/GroupChatsTest.java`,
  `src/test/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandlerTest.java`

**Interfaces:**
- Produces:
  - `public boolean UpdateWrapper.isEphemeral()`: a message with an `ephemeral_message_id`, or a tap whose message
    (a `Message`) has one.
  - `UpdateWrapper.getMessageId()` is empty for an ephemeral message (its `message_id` is 0, no id).
  - `default boolean CommandContext.isEphemeral()` returning `false`, javadoc "Whether the conversation is private
    to its member: a group conversation opened by an ephemeral message, or by a tap on one".
  - `ConversationState.isEphemeral()` overrides it: `inGroup() && openingUpdate.isEphemeral()`.
  - Fixtures (supergroup `GROUP_ID`, `message_id` 0):
    - `Message groupEphemeralMessage(int ephemeralMessageId, User from, User receiver, String text)`;
    - `Update groupEphemeralCommandUpdate(int updateId, int ephemeralMessageId, User from, String text)`
      (receiver `bot()`);
    - `Update groupEphemeralReplyUpdate(int updateId, int ephemeralMessageId, User from, String text,
      int promptEphemeralId)` (sent to `bot()`, replying to `groupEphemeralMessage(promptEphemeralId, bot(), from,
      "prompt")`);
    - `Update groupEphemeralTapUpdate(int updateId, int tappedEphemeralId, User from, String data)` (tap id
      `"cb-" + updateId`, message `groupEphemeralMessage(tappedEphemeralId, bot(), from, "prompt")`);
    - `Update privateEphemeralMessageUpdate(int updateId, int ephemeralMessageId, String text)` (chat `CHAT_ID`,
      type `private`, receiver `bot()`).
  - No behaviour change elsewhere: `GroupChats.latestMessageId` (the public prompt's reply target) and
    `DispatcherBotCommand.conversationMessages` read `getMessageId()`, so they skip ephemeral messages from now on.

- [ ] **Step 1: Write the failing tests**

`UpdateWrapperTest`:
```java
@Test
void anEphemeralMessageHasNoMessageId() {
    var update = wrap(groupEphemeralCommandUpdate(1, 7001, alice(), "/order"));
    assertThat(update.isEphemeral()).isTrue();
    assertThat(update.getMessageId()).isEmpty();
}

@Test
void aTapOnAnEphemeralMessageIsEphemeral() {
    assertThat(wrap(groupEphemeralTapUpdate(1, 900, alice(), "book")).isEphemeral()).isTrue();
    assertThat(wrap(groupTapUpdate(1, 500, alice(), "book")).isEphemeral()).isFalse();
    assertThat(wrap(groupMessageUpdate(1, 100, alice(), "/order")).isEphemeral()).isFalse();
}
```
`ConversationStateTest`, nested `Ephemeral`:
```java
@Test void aGroupConversationOpenedByAnEphemeralCommandIsEphemeral()   // forCommand(...) .isEphemeral() true
@Test void aGroupConversationOpenedByATapOnAnEphemeralMessageIsEphemeral() // tap with data "/order?buy" → true
@Test void aConversationOpenedByAPublicCommandIsNot()                 // groupMessageUpdate → false
@Test void aRefreshedEphemeralConversationStaysEphemeral()            // .refresh(groupEphemeralTapUpdate(...)) → true
@Test void anEphemeralMessageInAPrivateChatOpensNoEphemeralConversation()
    // forCommand(wrap(privateEphemeralMessageUpdate(1, 7001, "/order?buy"))).isEphemeral() is false
```
`GroupChatsTest`: `aGroupPromptNeverRepliesToAnEphemeralMessage`: a public conversation
(`groupMessageUpdate(1, 100, alice(), "/order?buy")`) with `groupEphemeralReplyUpdate(2, 7002, alice(), "x", 950)`
added; `asGroupPrompt` sets `replyParameters.messageId` 100.

`TelegramUpdateHandlerTest` (Review Focus 5): `anEphemeralMessageInAPrivateChatIsNeverDeletedAsMessageZero`:
`privateEphemeralMessageUpdate(1, 7001, "/order?buy&book")` completes and no `DeleteMessage` with `messageId` 0 is
executed.

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -B -q test -Dtest='UpdateWrapperTest,ConversationStateTest,GroupChatsTest,TelegramUpdateHandlerTest'`
Expected: compilation fails (`isEphemeral`, the fixtures), then, with stubs, the assertions fail (the reply
target is 0, a `DeleteMessage` for 0 is executed).

- [ ] **Step 3: Implement** the members listed under Interfaces, and the fixtures.

- [ ] **Step 4: Run them to see them pass, then the suite**

Run: `mvn -B -q test -Dtest='UpdateWrapperTest,ConversationStateTest,GroupChatsTest,TelegramUpdateHandlerTest'`
then `mvn -B -q test`
Expected: PASS; the suite stays green.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/UpdateWrapper.java \
  src/main/java/io/github/baevkir/sessionbot/CommandContext.java \
  src/main/java/io/github/baevkir/sessionbot/internal/ConversationState.java \
  src/test/java/io/github/baevkir/sessionbot/fixtures/Fixtures.java \
  src/test/java/io/github/baevkir/sessionbot/UpdateWrapperTest.java \
  src/test/java/io/github/baevkir/sessionbot/internal/ConversationStateTest.java \
  src/test/java/io/github/baevkir/sessionbot/internal/GroupChatsTest.java \
  src/test/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandlerTest.java
git commit -m "feat: an update and a group conversation tell whether they are ephemeral (#80)"
```

### Task 2: `EphemeralSends`, the delivery forms

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/EphemeralSends.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/GroupChats.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/EphemeralSendsTest.java`,
  `src/test/java/io/github/baevkir/sessionbot/internal/GroupChatsTest.java`

**Interfaces:**
- Consumes: `UpdateWrapper.isEphemeral()` (Task 1).
- Produces, in `final class EphemeralSends` (package-private, static):
  - `boolean postsPublicly(PartialBotApiMethod<?> method)`: a method that posts in the chat and cannot be
    ephemeral: not a `CallbackReplyMethod`, and either a `BotApiMethodMessage` other than `EditMessageChecklist`
    (so `SendPoll`, `SendDice`, `SendInvoice`, `SendGame`, `SendChecklist`, `SendWidget`, `SendSharedWidget`,
    `ForwardMessage`, and sends a later telegrambots adds there) or one of `SendMediaGroup`, `SendPaidMedia`,
    `CopyMessage`, `CopyMessages`, `ForwardMessages`.
  - `boolean deliverable(PartialBotApiMethod<?> method)`: a `CallbackReplyMethod` whose
    `getEphemeralMessageParameters()` is `null`.
  - `boolean asReply(PartialBotApiMethod<?> send, CommandContext context)`: the acting update is
    `context.getCurrentUpdate().orElse(context.getCommandUpdate())`, its member `getFrom()`. Returns whether the
    send now replies to the member's tap or ephemeral message, so that a refusal is worth retrying standalone.
    - a tap → parameters `receiverUserId` = member, `callbackQueryId` = the tap's id; `true`;
    - an ephemeral message, the send without reply parameters of its own → parameters `receiverUserId` = member,
      `ReplyParameters` with `ephemeralMessageId` = that message's; `true`;
    - otherwise → as `asStandalone`; `false`.
  - `void asStandalone(PartialBotApiMethod<?> send, CommandContext context)`: parameters with `receiverUserId`
    alone; clears reply parameters that point to an ephemeral message.
  - `void asReplacement(PartialBotApiMethod<?> send, UpdateWrapper tap)`: `receiverUserId` = tapper,
    `callbackQueryId`, `replaceCallbackQueryMessage(true)`.
  - Setting the fields: a pattern switch over the 14 telegrambots sends that implement `CallbackReplyMethod`
    (`SendMessage`, `SendPhoto`, `SendDocument`, `SendAnimation`, `SendAudio`, `SendVideo`, `SendVideoNote`,
    `SendVoice`, `SendSticker`, `SendContact`, `SendLocation`, `SendVenue`, `SendLivePhoto`, `SendRichMessage`),
    each through its `setEphemeralMessageParameters` / `setReplyParameters`.
- Produces, in `GroupChats`: `static void asEphemeralPrompt(SendMessage prompt)`: a `ForceReplyKeyboard`
  (`selective(true)`) when the prompt has no markup; nothing else.

- [ ] **Step 1: Write the failing tests** (`EphemeralSendsTest`, contexts from Task 1's fixtures)

```java
@Test void aSendForATapRepliesToTheTap()
    // context: forCommand(groupEphemeralCommandUpdate(1, 7001, alice(), "/order?buy"))
    //          .addUpdate(wrap(groupEphemeralTapUpdate(2, 900, alice(), "book")))
    // asReply → true; parameters receiverUserId 7, callbackQueryId "cb-2"; replyParameters null
@Test void aSendForAnEphemeralMessageRepliesToIt()
    // forCommand(groupEphemeralCommandUpdate(1, 7001, alice(), "/order?buy"))
    // asReply → true; receiverUserId 7; replyParameters.ephemeralMessageId 7001; callbackQueryId null
@Test void aSendForAPublicMessageIsStandalone()
    // forCommand(wrap(groupMessageUpdate(1, 100, alice(), "/order?buy"))) → false; receiverUserId 7 alone
@Test void standaloneDropsTheEphemeralReply()
    // asReply on the ephemeral command, then asStandalone → replyParameters null, callbackQueryId null
@Test void aPhotoCanBeEphemeral()        // SendPhoto: deliverable, asReply sets its parameters
@Test void aSendWithItsOwnParametersIsNotDeliverable()
@Test void aSendWithItsOwnReplyIsStandalone()
    // ephemeral command context, the send replying to message 42 → false; receiverUserId 7, reply to 42 kept
@Test void whatCannotBeEphemeralPostsPublicly()
    // true: SendMediaGroup, SendPoll, SendDice, CopyMessage; false: SendMessage, EditMessageText,
    // EditMessageChecklist, DeleteMessage, AnswerCallbackQuery
@Test void aReplacementShowsInPlaceOfTheTappedCard()
    // replaceCallbackQueryMessage true, receiverUserId 7, callbackQueryId "cb-2"
```
`GroupChatsTest`: `anEphemeralPromptOpensTheReplyField` (no markup → `ForceReplyKeyboard`, `selective` true) and
`anEphemeralPromptKeepsItsKeyboard`.

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -B -q test -Dtest='EphemeralSendsTest,GroupChatsTest'`
Expected: compilation fails, then assertion failures against stubs.

- [ ] **Step 3: Implement** `EphemeralSends` and `GroupChats.asEphemeralPrompt` as listed.

- [ ] **Step 4: Run them to see them pass**

Run: `mvn -B -q test -Dtest='EphemeralSendsTest,GroupChatsTest'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/EphemeralSends.java \
  src/main/java/io/github/baevkir/sessionbot/internal/GroupChats.java \
  src/test/java/io/github/baevkir/sessionbot/internal/EphemeralSendsTest.java \
  src/test/java/io/github/baevkir/sessionbot/internal/GroupChatsTest.java
git commit -m "feat: the forms of a send only one member sees (#80)"
```

### Task 3: Ephemeral messages known by ref, not by `message_id` 0

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/GroupChats.java` (`route`)
- Modify: `src/main/java/io/github/baevkir/sessionbot/render/DateParameterRenderer.java`,
  `src/main/java/io/github/baevkir/sessionbot/render/TimeParameterRenderer.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/GroupChatsTest.java`,
  `src/test/java/io/github/baevkir/sessionbot/render/DateParameterRendererTest.java`,
  `src/test/java/io/github/baevkir/sessionbot/render/TimeParameterRendererTest.java`

**Interfaces:**
- Consumes: Task 1's fixtures.
- Produces:
  - `route` matches a reply's `reply_to_message` by `MessageRef.of(repliedTo)` (an `IllegalArgumentException`
    means no prompt), not by `MessageRef.chat(chatId, repliedTo.getMessageId())`.
  - The calendar and the clock turn their page (`CONTINUE_CHOOSE`) with
    `TappedMessages.refOf(currentUpdate)` → `MessageRef.editKeyboard(keyboard)`, so an ephemeral prompt gets an
    `EditEphemeralMessageReplyMarkup`; a chat message still gets the `EditMessageReplyMarkup` it gets today.
- The audit found no other identity built from a message id: `CommandContext.getCallbackMessageId()` /
  `getOpeningCallbackMessageId()` stay as they are (0 for an ephemeral card; the README points to the ref
  methods), and the close button already closes by ref.

- [ ] **Step 1: Write the failing tests** (`GroupChatsTest`; conversations: alice waits on ephemeral prompt 900,
  bob on ephemeral prompt 901, both `message_id` 0)

```java
@Test void aReplyToTheMembersEphemeralPromptContinuesIt()
    // groupEphemeralReplyUpdate(3, 7003, alice(), "book", 900) → Route.CONTINUE
@Test void aReplyToAnotherMembersEphemeralPromptIsNoAnswer()
    // bob's reply to 900 → Route.IGNORE (prompts share message id 0, refs tell them apart)
@Test void aReplyToAnEphemeralMessageWithoutReceiverMatchesNoPrompt()
    // replied-to message: ephemeral id 900, receiver null → not Route.CONTINUE, nothing thrown
```
`DateParameterRendererTest.turningThePageOfAnEphemeralCalendarEditsItAsEphemeral` and
`TimeParameterRendererTest.choosingTheHourOnAnEphemeralClockEditsItAsEphemeral`: the current update is
`groupEphemeralTapUpdate(2, 900, alice(), …)` with `CONTINUE_CHOOSE` → an `EditEphemeralMessageReplyMarkup` with
`ephemeralMessageId` 900, `receiverUserId` 7.

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -B -q test -Dtest='GroupChatsTest,DateParameterRendererTest,TimeParameterRendererTest'`
Expected: the first two route tests fail (both replies look like a reply to chat message 0), the renderer tests
fail on an `EditMessageReplyMarkup` for message 0; the third route test may already pass.

- [ ] **Step 3: Implement** the ref match in `route` and the renderers' edit by ref; keep the existing tests green.

- [ ] **Step 4: Run them to see them pass**

Run: `mvn -B -q test -Dtest='GroupChatsTest,TelegramUpdateHandlerGroupTest,DateParameterRendererTest,TimeParameterRendererTest'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/GroupChats.java \
  src/main/java/io/github/baevkir/sessionbot/render/DateParameterRenderer.java \
  src/main/java/io/github/baevkir/sessionbot/render/TimeParameterRenderer.java \
  src/test/java/io/github/baevkir/sessionbot/internal/GroupChatsTest.java \
  src/test/java/io/github/baevkir/sessionbot/render/DateParameterRendererTest.java \
  src/test/java/io/github/baevkir/sessionbot/render/TimeParameterRendererTest.java
git commit -m "feat: ephemeral prompts are known by ref, never by message id 0 (#80)"
```

### Task 4: Private conversations in the handler

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandler.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandlerEphemeralTest.java` (new)

**Interfaces:**
- Consumes: `ConversationState.isEphemeral()` (Task 1), `EphemeralSends` and `GroupChats.asEphemeralPrompt`
  (Task 2), the ref match (Task 3).
- Produces:
  - `executeResult(PartialBotApiMethod<?> method, ConversationState context)` (context `null` outside a
    conversation) and `executed(Publisher<…> messages, ConversationState context)`; every caller that has a
    conversation (command dispatch, bare handlers, `/help`, `memberFailed`) passes it.
  - In an ephemeral conversation, `executeResult`:
    - `postsPublicly` → WARN "… cannot be sent only to its member in chat {}, so it is not sent", returns `null`;
    - `deliverable` → `asReply`, `executeOrThrow`; on a `TelegramApiException` and `asReply` was `true` →
      `asStandalone`, `executeOrThrow` again; a refusal there → WARN, `null`;
    - anything else → executed as today.
  - `dispatchCommand`: in an ephemeral conversation an asking `SendMessage` goes through
    `GroupChats.asEphemeralPrompt` instead of `asGroupPrompt`; the delivered `Message` is recorded as before.
- Test fixture: the new test class stubs `telegramClient.execute(any(BotApiMethod.class))`: a `SendMessage` with
  ephemeral parameters answers `groupEphemeralMessage(nextEphemeralId++, bot(), user(receiverUserId, …), text)`
  (ids from 900), unless a test's `refused` predicate matches, which throws a 400 `TelegramApiRequestException`
  (as `ExecutorMessageSenderTest.answer`); any other `SendMessage` answers `groupMessage(nextMessageId++ …)` (from
  500); anything else `Boolean.TRUE`. The handler is built as in `TelegramUpdateHandlerGroupTest.handler`.

- [ ] **Step 1: Write the failing tests** (`TelegramUpdateHandlerEphemeralTest`)

```java
@Test void aPrivateCommandAsksPrivately()
    // groupEphemeralCommandUpdate(1, 7001, alice(), "/order?buy") → the prompt SendMessage:
    // ephemeralMessageParameters.receiverUserId 7, replyParameters.ephemeralMessageId 7001,
    // replyMarkup instanceof ForceReplyKeyboard
@Test void aTypedAnswerCompletesItPrivatelyAndDeletesThePrompt()
    // + groupEphemeralReplyUpdate(2, 7002, alice(), "book", 900) → "buy:book" with receiver 7 and
    // replyParameters.ephemeralMessageId 7002; a DeleteEphemeralMessage(ephemeralMessageId 900, receiverUserId 7)
@Test void aTapOnAPrivatePromptIsAnsweredThroughTheTap()
    // + groupEphemeralTapUpdate(2, 900, alice(), "book") → "buy:book" with callbackQueryId "cb-2", receiver 7
@Test void aPublicCommandStaysPublic()
    // groupMessageUpdate(1, 100, alice(), "/order?buy") → prompt with null ephemeralMessageParameters
@Test void aRefusedPrivateReplyIsSentStandalone()
    // refused = send with replyParameters → the second call has receiver 7, no replyParameters; the prompt it
    // sent (ephemeral 900) is recorded: a tap on 900 then completes "buy:book"
@Test void aPrivateMessageNobodyCanDeliverIsDropped()
    // refused = every ephemeral send → no SendMessage without ephemeralMessageParameters is ever executed; the
    // stream completes
@Test void anAlbumInAPrivateConversationIsNotSent()
    // bare: groupEphemeralReplyUpdate(1, 7001, alice(), "hi", 950) (950 asked nothing) to a TextHandler that
    // returns a SendMediaGroup → verify(telegramClient, never()).execute(any(SendMediaGroup.class))
@Test void aFailureInAPrivateConversationIsAnsweredPrivately()
    // the throwing-interceptor shape of TelegramUpdateHandlerGroupTest.aCheckThatThrowsEndsOnlyThatMembersConversation,
    // with alice private: the memberFailed SendMessage carries receiver 7
@Test void anUnknownPrivateCommandGetsPrivateHelp()
    // groupEphemeralCommandUpdate(1, 7001, alice(), "/nope@" + BOT_USERNAME) → the help SendMessage carries
    // receiver 7 and replyParameters.ephemeralMessageId 7001
@Test void aReAskInAPrivateConversationIsPrivateAndRecorded()          // Review Focus 1
    // "/order?size" private; typed reply "xl" to its prompt (900) → the param.notAnOption prompt is ephemeral
    // (receiver 7, replying to 7002, its options keyboard kept); typed reply "s" to that re-ask (901) → "size:s"
@Test void aSendWithItsOwnEphemeralParametersIsSentAsBuilt()           // Review Focus 3
    // a TextHandler in a private bare context returns a SendMessage with receiverUserId 8 → executed unchanged
```

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -B -q test -Dtest=TelegramUpdateHandlerEphemeralTest`
Expected: failures on missing ephemeral parameters (prompts and results go public today).

- [ ] **Step 3: Implement** the Interfaces above.

- [ ] **Step 4: Run them to see them pass, then the suite**

Run: `mvn -B -q test -Dtest=TelegramUpdateHandlerEphemeralTest` then `mvn -B -q test`
Expected: PASS; all existing tests stay green (a public conversation takes exactly today's path).

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandler.java \
  src/test/java/io/github/baevkir/sessionbot/internal/TelegramUpdateHandlerEphemeralTest.java
git commit -m "feat: a conversation opened privately stays private (#80)"
```

### Task 5: `@BotCommand(ephemeral = true)` in the menus

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/annotation/BotCommand.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/RegisteredCommand.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/CommandsDispatcher.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/DispatcherBotCommand.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/CommandMenus.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/CommandMenusTest.java`

**Interfaces:**
- Produces:
  - `boolean ephemeral() default false` on `@BotCommand`, javadoc "Marked ephemeral in the menu: picked from it, the
    command reaches the bot as an ephemeral message and its conversation stays private to its member".
  - `default boolean ephemeral()` (`false`) on `RegisteredCommand`; `DispatcherBotCommand` returns
    `commandsDispatcher.isEphemeral()`; `CommandsDispatcher` keeps it like `hidden` (`false` for actions).
  - `CommandMenus.toBotCommands` sets `isEphemeral(true)` only for an ephemeral command; others send no flag.

- [ ] **Step 1: Write the failing tests** (`CommandMenusTest`, with a fixture `@BotCommand(value = "secret",
  ephemeral = true)` bean, or a `RegisteredCommand` stub whose `ephemeral()` is `true`)

```java
@Test void anEphemeralCommandIsMarkedInTheMenu()  // getIsEphemeral() == TRUE
@Test void anOrdinaryCommandCarriesNoFlag()       // getIsEphemeral() is null
```

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -B -q test -Dtest=CommandMenusTest`
Expected: compilation fails on `ephemeral`, then the first test fails.

- [ ] **Step 3: Implement** the Interfaces above.

- [ ] **Step 4: Run them to see them pass**

Run: `mvn -B -q test -Dtest='CommandMenusTest,CommandsDispatcherTest'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/annotation/BotCommand.java \
  src/main/java/io/github/baevkir/sessionbot/internal/RegisteredCommand.java \
  src/main/java/io/github/baevkir/sessionbot/internal/CommandsDispatcher.java \
  src/main/java/io/github/baevkir/sessionbot/internal/DispatcherBotCommand.java \
  src/main/java/io/github/baevkir/sessionbot/internal/CommandMenus.java \
  src/test/java/io/github/baevkir/sessionbot/internal/CommandMenusTest.java
git commit -m "feat: @BotCommand(ephemeral = true) marks the command ephemeral in the menu (#80)"
```

### Task 6: Private screens

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/screen/Response.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/screen/ScreenSender.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/MessageScreenSender.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/ResponseExecutor.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/screen/ResponseTest.java`,
  `src/test/java/io/github/baevkir/sessionbot/internal/MessageScreenSenderTest.java`,
  `src/test/java/io/github/baevkir/sessionbot/internal/ResponseExecutorTest.java`

**Interfaces:**
- Consumes: `CommandContext.isEphemeral()` (Task 1), `EphemeralSends` (Task 2).
- Produces:
  - `Response.sendEphemeral(Screen screen)` and `Response.onCardEphemeral(Screen screen)`, with steps
    `record SendEphemeral(Screen screen)` and `record OnCardEphemeral(Screen screen)` added to `Step`'s `permits`.
  - `ScreenSender`: `default Mono<MessageRef> sendEphemeral(CommandContext context, Screen screen)` failing with
    `UnsupportedOperationException` ("needs the starter's ScreenSender"), overridden by `MessageScreenSender`.
  - `MessageScreenSender` ("in a group": `GroupChats.isGroup(context.getCommandUpdate().getChatType())`):
    - `Mono<MessageRef> sendEphemeral(CommandContext context, ScreenRenderer.Rendered rendered)`: not in a group →
      as `send(chatId, rendered)`; else `asReply` → `messageSender.send`; on a `TelegramCallException` and
      `asReply` was `true` → `asStandalone` → send; a `TelegramCallException` there → WARN, completes empty.
    - `Mono<MessageRef> showOnCardEphemeral(CommandContext context, ScreenRenderer.Rendered rendered)`: not in a
      group → `showOnCard`; the current update a tap on the opening card
      (`context.getCurrentUpdate().flatMap(TappedMessages::refOf)` equals `getOpeningCallbackMessageRef()`) → a
      `MessageRef.Ephemeral` card is edited (`shown`), a public one replaced (`asReplacement` → send); otherwise
      `sendEphemeral`.
    - In an ephemeral conversation, `shownOnCard` (behind `onCard` and `showOnCard`) sends through `sendEphemeral`
      wherever it sends a new message today: no card, an inaccessible card, a card that cannot be edited.
  - `ResponseExecutor.call`: `SendEphemeral` → `screens.sendEphemeral(context, rendered)`; `OnCardEphemeral` →
    `screens.showOnCardEphemeral(context, rendered)`; `Send` in an ephemeral conversation →
    `screens.sendEphemeral(context, rendered)`.

- [ ] **Step 1: Write the failing tests**

`ResponseTest`: `ephemeralStepsCompareByScreen` (`Response.sendEphemeral(screen)` equals another built alike;
its step is `new Response.SendEphemeral(screen)`).

`MessageScreenSenderTest` (mocked `MessageSender`; capture the `SendMessage`):
```java
@Test void sendEphemeralAnswersThroughTheTap()          // receiver 7, callbackQueryId "cb-2"
@Test void sendEphemeralRepliesToTheMembersEphemeralMessage() // receiver 7, replyParameters.ephemeralMessageId 7001
@Test void sendEphemeralFallsBackToAStandaloneMessage()  // first send fails 400 → second: receiver 7 alone
@Test void sendEphemeralNobodyCanDeliverSendsNothingPublic() // both fail → completes empty; no send without params
@Test void sendEphemeralInAPrivateChatIsAPlainSend()     // private-chat context → no ephemeralMessageParameters
@Test void onCardEphemeralReplacesAPublicCardForTheTapper()  // tap on the opening public card → replace true
@Test void onCardEphemeralEditsAnEphemeralCard()         // tap on opening ephemeral card → EditEphemeralMessageText
@Test void onCardEphemeralOnALaterTapSendsPrivately()    // current tap ≠ opening card → sendEphemeral form
@Test void onCardInAnEphemeralConversationWithoutACardSendsPrivately()
@Test void anEphemeralCardThatCannotBeEditedIsSentAnewPrivately()  // edit fails gone → callbackQueryId "cb-2"
```
`ResponseExecutorTest`: `aSendInAnEphemeralConversationIsPrivate`, `aSendEphemeralStepIsPrivate`.

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -B -q test -Dtest='ResponseTest,MessageScreenSenderTest,ResponseExecutorTest'`
Expected: compilation fails, then assertion failures.

- [ ] **Step 3: Implement** the Interfaces above.

- [ ] **Step 4: Run them to see them pass, then the suite**

Run: `mvn -B -q test -Dtest='ResponseTest,MessageScreenSenderTest,ResponseExecutorTest'` then `mvn -B -q test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/io/github/baevkir/sessionbot/screen/Response.java \
  src/main/java/io/github/baevkir/sessionbot/screen/ScreenSender.java \
  src/main/java/io/github/baevkir/sessionbot/internal/MessageScreenSender.java \
  src/main/java/io/github/baevkir/sessionbot/internal/ResponseExecutor.java \
  src/test/java/io/github/baevkir/sessionbot/screen/ResponseTest.java \
  src/test/java/io/github/baevkir/sessionbot/internal/MessageScreenSenderTest.java \
  src/test/java/io/github/baevkir/sessionbot/internal/ResponseExecutorTest.java
git commit -m "feat: screens only the member who acts sees (#80)"
```

### Task 7: Docs

**Files:**
- Modify: `README.md` (a "Private commands and screens" section after "Group chats"), `CHANGELOG.md` (0.6.0),
  `CLAUDE.md` (core flow step 3 and "Sending from app code")

- [ ] **Step 1: README.** Cover: `@BotCommand(ephemeral = true)` and what picking it from the menu does; a command
  typed by hand runs publicly; what the member and the others see; `Response.sendEphemeral` / `onCardEphemeral`
  and `ScreenSender.sendEphemeral`; `CommandContext.isEphemeral()`; the 15-second window and when admin rights are
  needed; that a message that cannot be private (an album, a poll) is not sent; private chats unchanged; that
  `getCallbackMessageId()` is 0 for an ephemeral card, so code that edits or deletes a card uses
  `getCallbackMessageRef()`.
- [ ] **Step 2: CHANGELOG 0.6.0.** Added: private commands and private screens (#80). Changed: a tap on an
  ephemeral card the app sent itself opens a private conversation; `UpdateWrapper.getMessageId()` is empty for an
  ephemeral message.
- [ ] **Step 3: CLAUDE.md.** Step 3 of the core flow: an ephemeral conversation and its delivery
  (`EphemeralSends`, fallback, drop); "Sending from app code": the `...Ephemeral` screens.
- [ ] **Step 4: Verify**

Run: `mvn -B -q clean verify`
Expected: BUILD SUCCESS, no javac warning.

- [ ] **Step 5: Commit**

```bash
git add README.md CHANGELOG.md CLAUDE.md
git commit -m "docs: private commands and private screens (#80)"
```

### Task 8: Real-bot check (with the owner)

**Files:** none in the repo; a throwaway app in the session scratchpad over the installed snapshot
(`mvn -B -q install -DskipTests`), token from `~/.sessionbot-spike.env`, never printed.

- [ ] **Step 1:** Build a minimal app with one `@BotCommand(value = "eph", ephemeral = true)` that asks a typed
  parameter and a tapped one, ends with `Response.onCard(...)`, and one public command whose action answers with
  `Response.sendEphemeral` and `onCardEphemeral`.
- [ ] **Step 2:** With the owner in the test group (bot not admin, second account watching), run through the spec's
  "Verify with the real bot" list and record what arrives and what each account sees.
- [ ] **Step 3:** An `is_ephemeral` command in a private chat with the bot: record what arrives.
- [ ] **Step 4:** Report the results; any difference from the spec is a finding for the final review.
