# Any Update Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every telegrambots update kind reaches the app through `UpdateHandler`, the bot's own membership changes through `BotMembershipHandler`, and the app chooses what Telegram sends.

**Architecture:** An internal `UpdateKinds` classifies an update (its Telegram name, its chat, its acting user, and whether it waits in its chat's queue). `SinkInboundUpdateBus` routes the chat-queue kinds into today's per-chat streams and the rest to a new `freeUpdates()` stream. `TelegramUpdateHandler` dispatches the new chat-queue kinds without folding them into the conversation, and free-path updates on their own path with the tap-answering of `CallbackAnswers`. `CommandsSessionBot.consume` drops what no handler wants before the bus. A `sessionbotGetUpdates` bean, built from `sessionbot.telegram.allowed-updates`, is what `BotRegistration` registers the bot with.

**Tech Stack:** Java 25, Spring Boot 4.2, Reactor, telegrambots 10.4, JUnit 5, AssertJ, Mockito, `StepVerifier`, `ApplicationContextRunner`.

**Spec:** `docs/superpowers/specs/2026-12-05-any-update-design.md`

## Global Constraints

- Chat-queue kinds: `message`, `callback_query` with its message, `edited_message`, `channel_post`, `edited_channel_post`, `business_message`, `edited_business_message`, `deleted_business_messages`, `guest_message`, `my_chat_member`, `chat_member`, `chat_join_request`, `message_reaction`, `message_reaction_count`, `chat_boost`, `removed_chat_boost`. Every other kind (an inline tap included, and any kind added later) takes the free path.
- Today's handling of messages and taps does not change, except that a bare non-text message no contact, document or photo handler takes reaches the `UpdateHandler`s before `/help`.
- Authorization: `AuthInterceptor` admits the acting user unless `UpdateHandler.requiresAuthorization(update)` is false. A refused message gets the unauthorized reply (as documents do). Any other refused kind is dropped at DEBUG, with no reply. `BotMembershipHandler`s are not gated.
- Only current API, and the build fails on any warning; owner's Java rules (members public-first, nested types last; no one-letter identifiers except `i`/`j` loop indices; short javadoc; SLF4J without `ex.getMessage()` next to `ex`).
- Run Maven with `clean`. No AI attribution in commits; never stage build output or IDE/OS files.

## Review Focus

- An existing bot with no `UpdateHandler` sits in a busy group. Its edits and channel posts never reach the bus, so they take no chat slot. `anUnwantedUpdateNeverReachesTheBus` (Task 3).
- `my_chat_member` with no `BotMembershipHandler` but an `UpdateHandler` that supports it goes to the `UpdateHandler`. `membershipFallsBackToUpdateHandlers` (Task 3).
- An inline tap whose handler fails is still answered, so the spinner stops. `aFailedInlineTapIsStillAnswered` (Task 4).
- A free-path update is not delayed by a slow dispatch in some chat. `aFreeUpdateDoesNotWaitForAChat` (Task 4).
- A typo in `allowed-updates` fails startup and names the bad value. `anUnknownUpdateNameFailsStartup` (Task 5).

---

### Task 1: Update kinds and the two paths of the bus

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/UpdateKinds.java`
- Modify: `UpdateWrapper.java` (`getChatId`, `getFrom`), `InboundUpdateBus.java` (default `freeUpdates()`), `internal/SinkInboundUpdateBus.java`
- Test: `internal/UpdateKindsTest.java`, `internal/SinkInboundUpdateBusTest.java`, `UpdateWrapperTest.java`; fixtures in `fixtures/Fixtures.java`

**Interfaces:**
- Produces:
  - `final class UpdateKinds` (internal, public):
    - `static String name(Update update)`: Telegram's name of the kind set on the update (`"edited_message"`, `"inline_query"`, …; `"unknown"` when none);
    - `static boolean inChatQueue(Update update)`;
    - `static Long chatId(Update update)`: the chat of any kind that names one, on either path, else `null`;
    - `static User from(Update update)`: the acting user where telegrambots gives one, else `null`.
  - `UpdateWrapper.getChatId()` returns `String.valueOf(UpdateKinds.chatId(update))`, or `null`, and no longer throws. `getFrom()` delegates to `UpdateKinds.from`.
  - `InboundUpdateBus`: `default Flux<UpdateWrapper> freeUpdates() { return Flux.empty(); }`.
  - `SinkInboundUpdateBus`: `emit` routes a chat-queue update to the sink behind `updates()` and any other to a second unicast sink behind `freeUpdates()`. The old "message or callback only" filter goes.
  - Fixtures (public static, in `Fixtures`): `editedMessageUpdate(int updateId, long chatId, int messageId, String text)`, `inlineQueryUpdate(int updateId, String query)`, `inlineTapUpdate(int updateId, String inlineMessageId, String data)`, `reactionUpdate(int updateId, long chatId, int messageId)`, `stoppedGenerationUpdate(int updateId, long chatId)`.

- [ ] **Step 1: Write the failing tests.**
  - `UpdateKindsTest.namesAndPaths`: `name` / `inChatQueue` are `message`/true, `callback_query`/true for a tap on a chat message, `callback_query`/false for an inline tap, `edited_message`/true, `message_reaction`/true, `inline_query`/false, `stopped_message_generation`/false.
  - `UpdateKindsTest.chatIdOnEitherPath`: an edit and a reaction give `CHAT_ID`; `stopped_message_generation` gives its chat; an inline query and an inline tap give `null`.
  - `UpdateKindsTest.actingUser`: an edit gives its `from`; an inline query gives its `from`.
  - `UpdateWrapperTest.anUpdateWithoutAChatHasNoChatId`: `wrap(inlineQueryUpdate(...)).getChatId()` is `null`, with no exception.
  - `SinkInboundUpdateBusTest.anEditJoinsItsChat`: a message, then an edit in the same chat, both arrive in that chat's stream in order.
  - `SinkInboundUpdateBusTest.anInlineQueryTakesTheFreePath`: it is on `freeUpdates()` and not in `updates()`. Same for an inline tap: `anInlineTapTakesTheFreePath`.
- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='UpdateKindsTest,SinkInboundUpdateBusTest,UpdateWrapperTest'`. Expected: FAIL (compilation: `UpdateKinds` and `freeUpdates` do not exist).
- [ ] **Step 3: Implement.** `UpdateKinds` is a chain over telegrambots' `has…`/`get…` accessors, in the order of the Global Constraints list. `name` uses telegrambots' JSON names (`AllowedUpdates` constants where they exist).
- [ ] **Step 4: Run** `mvn -B -q clean test`. Expected: PASS.
- [ ] **Step 5: Commit** `feat: update kinds, and a free path beside the chats' queues (#84)`.

### Task 2: `UpdateHandler`, `BotMembershipHandler`, `BotMembership`

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/handler/UpdateHandler.java`, `BotMembershipHandler.java`, `BotMembership.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/handler/BotMembershipTest.java`

**Interfaces:**
- Produces (the spec's signatures):
  - `UpdateHandler`: `boolean supports(Update)`, `Publisher<? extends PartialBotApiMethod<?>> handle(CommandContext, Update)`, `default boolean requiresAuthorization(Update) { return true; }`.
  - `BotMembershipHandler`: `Publisher<? extends PartialBotApiMethod<?>> changed(CommandContext, BotMembership)`.
  - `public record BotMembership(Change change, ChatMemberUpdated update)` with `enum Change { BLOCKED, UNBLOCKED, ADDED, REMOVED, OTHER }` and `static BotMembership of(ChatMemberUpdated update)`.

- [ ] **Step 1: Write the failing tests.** `BotMembershipTest.of` covers these cases (from old status to new status, using `ChatMember` subtypes built by telegrambots' builders):
  - private chat: `member` → `kicked` is BLOCKED; `kicked` → `member` is UNBLOCKED;
  - supergroup: `left` → `member` is ADDED; `left` → `administrator` is ADDED; `member` → `left` is REMOVED; `administrator` → `kicked` is REMOVED; `member` → `administrator` is OTHER;
  - channel: `left` → `administrator` is ADDED;
  - `update()` is the object passed in.
- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='BotMembershipTest'`. Expected: FAIL (compilation).
- [ ] **Step 3: Implement** the three types. Javadoc on each says what it gets, in a sentence or two.
- [ ] **Step 4: Run** `mvn -B -q clean test`. Expected: PASS.
- [ ] **Step 5: Commit** `feat: UpdateHandler and BotMembershipHandler (#84)`.

### Task 3: Dispatch in the chat's queue, and the intake filter

**Files:**
- Modify: `internal/TelegramUpdateHandler.java`, `internal/CommandsSessionBot.java` (`consume`), `autoconfigure/SessionBotAutoConfiguration.java` (the `telegramUpdateHandler` bean)
- Test: `internal/TelegramUpdateHandlerTest.java`, `CommandsSessionBotTest`, `autoconfigure/SessionBotAutoConfigurationTest`; fixtures `stickerUpdate(int, long, int)`, `myChatMemberUpdate(int updateId, long chatId, String chatType, String oldStatus, String newStatus)`, `joinRequestUpdate(int, long)`

**Interfaces:**
- Consumes: Task 1's `UpdateKinds`; Task 2's types.
- Produces:
  - `TelegramUpdateHandler`: a new full constructor taking also `List<UpdateHandler> updateHandlers` and `List<BotMembershipHandler> membershipHandlers`. The existing constructors delegate with empty lists.
  - `public boolean wants(Update update)`: true for `message` and a tap on a chat message. For any other kind: `my_chat_member` with at least one membership handler, or any `UpdateHandler` that supports it.
  - In `handleUpdates`, a chat-queue update that is neither a message nor a tap does not fold, like the close tap today. It goes to every `BotMembershipHandler` when it is `my_chat_member` and there is one (each handler's error is logged at WARN, and the next still runs). Otherwise it goes to the first supporting `UpdateHandler`, with the Global Constraints' authorization.
  - In `dispatchOutsideCommand`, a non-text bare message no contact, document or photo handler takes goes to the first supporting `UpdateHandler` before `help`.
  - An `UpdateHandler`'s error goes to the error handlers, as the other bare handlers' errors do.
  - `CommandsSessionBot.consume` emits only what `updateHandler.wants(update)` accepts; the rest is dropped at DEBUG.
  - Bean wiring: `ObjectProvider<UpdateHandler>` and `ObjectProvider<BotMembershipHandler>`, in `orderedStream()` order.

- [ ] **Step 1: Write the failing tests** (through `handleUpdates`, as the existing tests do):
  - `anEditDoesNotTouchTheConversation`:
    - updates: `/order?buy`, then an edit in the same chat, then a typed `book`;
    - an `UpdateHandler` that supports edits records them;
    - expect: the prompt, then `"buy:book"`, and the handler recorded the edit.
  - `anUnwantedEditIsIgnored`: the same updates with no handler. Expect: the prompt, then `"buy:book"`.
  - `aStickerReachesAnUpdateHandlerBeforeHelp`: a bare sticker and a supporting handler give its reply. With no handler: `/help`, as today.
  - `aRefusedStickerGetsTheUnauthorizedReply`: a `DENY` interceptor, a sticker and a supporting handler. Expect the error `"User … is unauthorized to use bot."`, as documents get.
  - `aRefusedReactionIsDroppedSilently`: `DENY`, a reaction and a supporting handler. Expect completion with nothing emitted, and the handler is not called.
  - `aHandlerCanServeStrangers`: `DENY`, a join request, and a handler whose `requiresAuthorization` is false. Expect the handler's reply.
  - `membershipGoesToEveryMembershipHandler`: a private `member` → `kicked`, a `DENY` interceptor and two membership handlers. Both get `BLOCKED`, in order.
  - `membershipFallsBackToUpdateHandlers`: no membership handler, and an `UpdateHandler` that supports `my_chat_member`. Expect it is called.
  - `wantsOnlyWhatAHandlerTakes`: a message is true; an edit with no handler is false; an edit with a supporting handler is true; `my_chat_member` with a membership handler is true.
  - `CommandsSessionBotTest.anUnwantedUpdateNeverReachesTheBus`: with the `RecordingBus`, `consume(editedMessageUpdate(...))` with no handlers records nothing; a message is recorded.
  - `SessionBotAutoConfigurationTest.anUpdateHandlerBeanIsWired`: with `activeRunner` and a supporting `UpdateHandler` bean, `TelegramUpdateHandler.wants(an edit)` is true.
- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='TelegramUpdateHandlerTest,CommandsSessionBotTest,SessionBotAutoConfigurationTest'`. Expected: FAIL (compilation: no constructor with the handler lists, no `wants`).
- [ ] **Step 3: Implement** as the Interfaces block says. The non-folding branch sits beside `isCloseTap` in `handleUpdates`, and returns a `DispatchOutcome` with the conversation unchanged.
- [ ] **Step 4: Run** `mvn -B -q clean test`. Expected: PASS.
- [ ] **Step 5: Commit** `feat: every chat's update reaches the app without touching its conversation (#84)`.

### Task 4: The free path

**Files:**
- Modify: `internal/TelegramUpdateHandler.java`, `internal/CommandsSessionBot.java` (`init`)
- Test: `internal/TelegramUpdateHandlerTest.java`, `CommandsSessionBotTest`

**Interfaces:**
- Consumes: Task 1's `freeUpdates()`; Task 3's `UpdateHandler` dispatch and authorization.
- Produces:
  - `public Flux<PartialBotApiMethod<?>> handleFree(UpdateWrapper update)`:
    - the first supporting `UpdateHandler` handles it, with the Global Constraints' authorization;
    - its results are executed;
    - an inline tap gets `callbackAnswers.arrived(update)`, and its handler's own `AnswerCallbackQuery` is claimed as in `dispatchCommand`;
    - the tap is settled when the dispatch ends, errors included;
    - an error is logged at WARN and does not end the stream.
  - `CommandsSessionBot.init` subscribes to `inboundUpdateBus.freeUpdates()` with `flatMap(update -> updateHandler.handleFree(update), maxConcurrentChats)`, each on `boundedElastic`, and adds the subscription to `subscriptions`.

- [ ] **Step 1: Write the failing tests:**
  - `anInlineQueryReachesItsHandler`: `handleFree` on an inline query, with a handler returning an `AnswerInlineQuery`. That method is executed.
  - `anInlineTapIsAnsweredAutomatically`: the handler returns nothing. The executor gets one `AnswerCallbackQuery` for the tap's id, with no text.
  - `anInlineTapsOwnAnswerClaimsIt`: the handler returns an `AnswerCallbackQuery` with text `"ok"`. Exactly one answer is executed, and it is `"ok"`.
  - `aFailedInlineTapIsStillAnswered`: the handler errors. The tap is answered, and the `Flux` completes.
  - `aRefusedInlineQueryIsDropped`: `DENY`. The handler is not called and nothing is executed.
  - `CommandsSessionBotTest.aFreeUpdateDoesNotWaitForAChat`, with the real `SinkInboundUpdateBus`:
    - a command method blocks on a latch;
    - an inline query consumed meanwhile reaches its handler before the latch is released;
    - then release the latch.
- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='TelegramUpdateHandlerTest,CommandsSessionBotTest'`. Expected: FAIL (compilation: `handleFree` does not exist).
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `mvn -B -q clean test`. Expected: PASS.
- [ ] **Step 5: Commit** `feat: updates with no chat queue take a free path (#84)`.

### Task 5: What Telegram sends, and the docs

**Files:**
- Modify: `autoconfigure/SessionBotProperties.java` (`List<String> allowedUpdates = List.of()`), `autoconfigure/SessionBotAutoConfiguration.java` (bean `sessionbotGetUpdates`; `LongPollingConfiguration.botRegistration` passes it), `internal/BotRegistration.java`
- Docs: `README.md`:
  - section `## Every other update` after `## Bare updates`: `UpdateHandler`, `requiresAuthorization`, the two paths, inline taps, `BotMembershipHandler`;
  - the configuration reference: `allowed-updates`;
  - "Overriding beans", by name: `sessionbotGetUpdates`.
- Docs: `CHANGELOG.md` (0.5.0):
  - Added: every update reachable; `BotMembershipHandler`; `allowed-updates` and `sessionbotGetUpdates`;
  - Changed: a non-text bare message reaches the `UpdateHandler`s before `/help`; unwanted updates are dropped at DEBUG; an app's own `InboundUpdateBus` must implement `freeUpdates()` to get the free path.
- Docs: `CLAUDE.md`: the two paths in "Core processing flow".
- Test: `internal/BotRegistrationTest`, `autoconfigure/SessionBotAutoConfigurationTest`

**Interfaces:**
- Produces:
  - Bean `sessionbotGetUpdates`, of type `Function<Integer, GetUpdates>`, `@ConditionalOnMissingBean(name = "sessionbotGetUpdates")`. It is `new DefaultGetUpdatesGenerator(allowedUpdates)` after validation: every name must be one of `Update`'s JSON field names except `update_id`, read from its `@JsonProperty` fields. An unknown name fails startup, naming it.
  - `BotRegistration(TelegramBotsLongPollingApplication application, String token, LongPollingUpdateConsumer bot, Function<Integer, GetUpdates> getUpdates)`. `start()` calls `registerBot(token, () -> TelegramUrl.DEFAULT_URL, getUpdates, bot)`.

- [ ] **Step 1: Write the failing tests:**
  - `BotRegistrationTest.startRegistersWithTheGetUpdates`: `registerBot("token", any(), same(generator), same(bot))` is called once. Update the existing tests to the new constructor.
  - `SessionBotAutoConfigurationTest.allowedUpdatesReachGetUpdates`: with `allowed-updates=message,callback_query,chat_member`, the bean's `apply(0).getAllowedUpdates()` is exactly that list.
  - `noAllowedUpdatesIsAnEmptyList`: unset gives an empty list, as today.
  - `anUnknownUpdateNameFailsStartup`: `allowed-updates=mesage` makes the context fail, with the root cause's message containing `"mesage"`.
  - `anAppsGetUpdatesWins`: a bean named `sessionbotGetUpdates` from the app is the one in the context.
- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='BotRegistrationTest,SessionBotAutoConfigurationTest'`. Expected: FAIL (compilation: the new constructor and the bean do not exist).
- [ ] **Step 3: Implement**, then write the docs.
- [ ] **Step 4: Run** `mvn -B -q clean test`. Expected: PASS.
- [ ] **Step 5: Commit** `feat: the app chooses what Telegram sends (#84)`.
