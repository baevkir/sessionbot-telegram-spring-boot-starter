# Screens for every message type (#68) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A `Screen` of any message type — single media, an album, a place, a contact, a dice, a poll — sent,
shown on a card and edited through the existing `Response` / `ScreenSender` API.

**Architecture:** `Screen` holds a `Body` (a public sealed type per kind) plus the keyboard. `ScreenRenderer`
validates and renders it into `Rendered`; a new internal `ScreenMethods` turns a `Rendered` into the telegrambots
send or edit for a chat or a `MessageRef` (the edit table of the spec). `MessageScreenSender` edits, and replaces
a card on a `MessageKindMismatchException` (sent first, then the card removed after its keyboard drop proves it
is the bot's).

**Tech Stack:** Java 25, Spring Boot 4, Reactor, telegrambots 10.4.0, JUnit 5, AssertJ, Mockito, StepVerifier.

**Spec:** `docs/superpowers/specs/2026-12-09-media-screens-design.md`

## Global Constraints

- Three PRs in milestone 0.8.0, each off `master`, each green with `mvn -B clean verify` before its PR:
  Part 1 = Tasks 1–5 (`feature/media-screens`, "Part of #68"), Part 2 = Task 6 (`feature/album-screens`,
  "Part of #68"), Part 3 = Task 7 (`feature/place-screens`, "Closes #68").
- Additive only: an existing bot compiles unchanged. A new method on a public interface is `default` and fails
  with `UnsupportedOperationException(getClass().getSimpleName() + " cannot …; the starter's X can")`.
- Current telegrambots API only (the compiler fails on any warning, deprecations included).
- Style: public members first, no one-letter identifiers, lines ≤ 120, short javadoc, `getFirst()`/`getLast()`.
- Caption limit 1024 visible characters; text limit 4096 (unchanged); album 2–10 items; live period 60 s–24 h.
- Commits: no AI attribution; stage every new file; never `target/`, `.idea/`, `.DS_Store`, `.claude/`. The spec
  and this plan go in with Part 1's first commit.
- Planner's calls beyond the spec: `Body` is a public sealed type in `screen` (the spec's "internal sealed type"),
  since the renderer in `internal` reads it and pattern matching beats a dozen flat accessors on `Screen`; an
  album goes through `send` and `sendEphemeral` like a dice (spec "Private screens"), only the card steps refuse it.

## Review Focus

1. `Media.bytes` sent twice (the private send's standalone retry, a replace after a refused edit) uploads the
   whole file again, not an exhausted stream — test in Task 4.
2. A wrong or stale message id given to `show(chatId, id, Screen.sticker(...))` never deletes a member's message:
   a refused keyboard drop stops the removal — test in Task 4.
3. A text bot behaves as before: a text screen edits with `editMessageText`; a gone card gets a new message and
   no delete call — test in Task 4.
4. `Screen.caption(...)` / `Screen.unchanged()` on a card that is gone fail with `MessageUnavailableException`
   and send nothing — test in Task 4.
5. `Media.bytes` on an inline-mode card fails with `IllegalArgumentException` before any call — test in Task 3.

---

## Part 1 — single media (`feature/media-screens`)

### Task 1: Classify a card of another kind

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/MessageKindMismatchException.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/TelegramCallClassifier.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/testing/TelegramResponses.java`, `TelegramFailures.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/TelegramCallClassifierTest.java`,
  `src/test/java/io/github/baevkir/sessionbot/testing/TelegramResponsesTest.java`, `TelegramFailuresTest.java`

**Interfaces:**
- Produces: `public class MessageKindMismatchException extends MessageUnavailableException` (same constructor
  as its parent); `TelegramResponses.kindMismatch()` → `TelegramApiRequestException` 400
  "Bad Request: there is no text in the message to edit"; `TelegramFailures.kindMismatch(PartialBotApiMethod<?>)`
  → `MessageKindMismatchException`.

- [ ] **Step 1: Write the failing tests**

```java
// TelegramCallClassifierTest
@ParameterizedTest
@ValueSource(strings = {"Bad Request: there is no text in the message to edit",
    "Bad Request: there is no caption in the message to edit",
    "Bad Request: there is no live location in the message to edit",
    "Bad Request: message media can't be edited", "Bad Request: can't change media type in the album"})
void aCardOfAnotherKindIsAMismatch(String description) {
    assertThat(TelegramCallClassifier.classify(edit, "42", TelegramResponses.refused(400, description)))
        .isExactlyInstanceOf(MessageKindMismatchException.class);
}
@Test void aMessageThatCannotBeEditedStaysUnavailable() // "message can't be edited" → exactly MessageUnavailableException
// TelegramResponsesTest: the sender fails an edit answered kindMismatch with MessageKindMismatchException
// TelegramFailuresTest: kindMismatch(edit) is a MessageKindMismatchException with code 400 and the method
```

- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='TelegramCallClassifierTest,TelegramResponsesTest,TelegramFailuresTest'` — FAIL (no class).
- [ ] **Step 3: Implement.** A `KIND_MISMATCH` phrase list (the five above, lower case) checked before
  `MESSAGE_UNAVAILABLE`; the exception; the two helpers through `answer(...)` / `classify(...)` as the others.
- [ ] **Step 4: Run** the same command — PASS.
- [ ] **Step 5: Commit** `feat: classify an edit of a message of another kind`.

### Task 2: `Media`, `Body` and the single-media screens

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/screen/Media.java`, `Body.java`, `MediaKind.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/screen/Screen.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/screen/ScreenTest.java`, create `MediaTest.java`

**Interfaces:**
- Produces:
  - `public sealed interface Media permits Media.Id, Media.Url, Media.Bytes` with `static Media id(String fileId)`,
    `url(String url)`, `bytes(String name, byte[] bytes)`; records `Id(String fileId)`, `Url(String url)`,
    `Bytes(String name, byte[] bytes)` — `Bytes` copies the array in and out, `equals`/`hashCode` by content,
    `toString` with name and length only.
  - `public enum MediaKind { PHOTO, DOCUMENT, VIDEO, ANIMATION, AUDIO, VOICE, VIDEO_NOTE, STICKER }`.
  - `public sealed interface Body` with records `TextBody(Text text)`, `MediaBody(MediaKind kind, Media media,
    Text caption)`, `CaptionBody(Text caption)`, `UnchangedBody()` (Parts 2–3 add more permits).
  - `Screen`: `body()`; factories `photo/document/video/animation/audio/voice(Media)` and `(Media, Text caption)`,
    `videoNote(Media)`, `sticker(Media)`, `caption(Text)`, `unchanged()`; `Screen.of(Text)` = `TextBody`.
    `text()` returns the `TextBody`'s text, else `Text.of()`. `row`, `grid`, `keyboard`, `silent` keep the body.

- [ ] **Step 1: Write the failing tests**

```java
// MediaTest
@Test void bytesAreComparedByContent() {
    assertThat(Media.bytes("a.png", new byte[] {1, 2})).isEqualTo(Media.bytes("a.png", new byte[] {1, 2}));
}
@Test void bytesAreCopied() // mutate the array passed in and the one returned: the Media is unchanged
@Test void nullsAreRefused()  // id(null), url(null), bytes(null, ...), bytes("a", null) → NullPointerException
// ScreenTest
@Test void aPhotoScreenKeepsItsMediaCaptionAndKeyboard() {
    var screen = Screen.photo(Media.id("file"), Text.of("chart")).row(Button.close()).silent();
    assertThat(screen.body()).isEqualTo(new Body.MediaBody(MediaKind.PHOTO, Media.id("file"), Text.of("chart")));
    assertThat(screen.buttons()).containsExactly(Button.close());
    assertThat(screen.isSilent()).isTrue();
    assertThat(screen.text()).isEqualTo(Text.of());
}
@Test void aStickerHasNoCaption()            // Screen.sticker(m).body() caption is Text.of()
@Test void equalScreensOfEveryKindAreEqual() // same factories, same args → equal (photo … sticker, caption, unchanged)
```

- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='MediaTest,ScreenTest'` — FAIL (no `Media`).
- [ ] **Step 3: Implement** the types and factories; `Screen` keeps one private constructor
  `(Body body, Keyboard keyboard, boolean silent)`.
- [ ] **Step 4: Run** the same command plus the whole `screen` package tests — PASS.
- [ ] **Step 5: Commit** `feat: media screens as values`.

### Task 3: Render any body, and build its send and edit

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/ScreenRenderer.java`
- Create: `src/main/java/io/github/baevkir/sessionbot/internal/ScreenMethods.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/MessageRef.java`
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/ScreenRendererTest.java`, create
  `ScreenMethodsTest.java`, `src/test/java/io/github/baevkir/sessionbot/MessageRefTest.java`

**Interfaces:**
- Consumes: Task 2's `Body`, `Media`, `MediaKind`.
- Produces:
  - `ScreenRenderer.Rendered(Body body, String html, InlineKeyboardMarkup keyboard, boolean silent)`: `html` is
    the text's or caption's HTML (`null` for `UnchangedBody` and a media body without caption).
    `boolean sendable()` (false for `CaptionBody`, `UnchangedBody`).
  - `MessageRef`: `PartialBotApiMethod<? extends Serializable> editMedia(InputMedia media, InlineKeyboardMarkup
    keyboard)` (Chat: `EditMessageMedia` with business id; Ephemeral: `EditEphemeralMessageMedia`; Inline:
    `EditMessageMedia` by inline id) and `BotApiMethod<? extends Serializable> editCaption(String caption, String
    parseMode, InlineKeyboardMarkup keyboard)` (`EditMessageCaption` / `EditEphemeralMessageCaption`).
  - `final class ScreenMethods` (package-private, static):
    - `PartialBotApiMethod<Message> send(Rendered rendered, String chatId)` — a new method each call;
      `IllegalArgumentException` when not `sendable()`.
    - `PartialBotApiMethod<Message> sendInPlaceOf(Rendered rendered, MessageRef card)` — Chat: its chat and
      business id; Ephemeral: its chat and `EphemeralMessageParameters.receiverUserId`; Inline: IAE.
    - `Optional<PartialBotApiMethod<? extends Serializable>> edit(Rendered rendered, MessageRef card)` — the
      spec's edit table; empty for voice, video note, sticker. IAE for `Media.Bytes` on an Inline card.
  - `EphemeralSends.forReceiver(PartialBotApiMethod<?> send, long receiverUserId)` (package-private, over
    `fields`), used by `sendInPlaceOf` for an Ephemeral card.

- [ ] **Step 1: Write the failing tests**

```java
// ScreenRendererTest
@Test void aCaptionOver1024VisibleCharactersFails() {
    assertThatThrownBy(() -> renderer.render(Screen.photo(Media.id("f"), Text.of("x".repeat(1025))), null))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("1024");
}
@Test void aCaptionOf1024IsKept()                 // with "<b>" markup around it: visible length counts
@Test void aCaptionIsRenderedInTheViewersLanguage() // Text.t("…") caption resolves as text does
@Test void aMediaScreenWithoutCaptionHasNoHtml()
// ScreenMethodsTest
@Test void aPhotoIsSentWithItsCaptionKeyboardAndSilence()   // SendPhoto: chat, photo, caption html, HTML, markup, disableNotification
@Test void eachMediaKindIsSentWithItsMethod()                // DOCUMENT→SendDocument … STICKER→SendSticker, VIDEO_NOTE→SendVideoNote
@Test void bytesBecomeAFreshUploadEachTime() {
    var rendered = renderer.render(Screen.photo(Media.bytes("c.png", new byte[] {1, 2, 3})), null);
    var first = (SendPhoto) ScreenMethods.send(rendered, "42");
    var second = (SendPhoto) ScreenMethods.send(rendered, "42");
    assertThat(first.getPhoto().getNewMediaStream()).isNotSameAs(second.getPhoto().getNewMediaStream());
    assertThat(second.getPhoto().getNewMediaStream().readAllBytes()).containsExactly(1, 2, 3);
}
@Test void theEditFollowsTheSpecTable()
    // TextBody→EditMessageText; MediaBody(PHOTO…AUDIO)→EditMessageMedia with InputMedia of the kind, caption and markup;
    // CaptionBody→EditMessageCaption; UnchangedBody→EditMessageReplyMarkup; VOICE/VIDEO_NOTE/STICKER→empty
@Test void anEphemeralCardIsEditedWithTheEphemeralMethods() // EditEphemeralMessageMedia / Caption
@Test void bytesOnAnInlineCardFailBeforeAnyCall()           // IAE (Review Focus 5); Media.id on it → EditMessageMedia by inline id
@Test void aCaptionOrUnchangedScreenCannotBeSent()          // send(...) → IAE
@Test void aSendInPlaceOfAnEphemeralCardGoesToItsReceiver()
// MessageRefTest: editMedia / editCaption build the method of each ref kind, business id kept
```

- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='ScreenRendererTest,ScreenMethodsTest,MessageRefTest'` — FAIL.
- [ ] **Step 3: Implement.** Renderer: one resolve-and-measure helper for text (4096, non-empty) and captions
  (1024, may be empty → `null` html). `ScreenMethods`: `InputFile` / `InputMedia` built from `Media` per call
  (`Id`/`Url` → the string; `Bytes` → a new `ByteArrayInputStream` and the name); business id and ephemeral
  parameters set through a switch over the send classes, as `EphemeralSends.fields` does. `MessageScreenSender.
  message(...)` and its callers move to `ScreenMethods.send`.
- [ ] **Step 4: Run** the same command, then `mvn -B -q clean test` — PASS.
- [ ] **Step 5: Commit** `feat: render media screens and build their sends and edits`.

### Task 4: Show, replace and privately send media screens

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/MessageScreenSender.java`,
  `TimedSelfDeletingMessages.java`, `EphemeralSends.java`, `src/main/java/io/github/baevkir/sessionbot/screen/ScreenSender.java` (javadoc of `edit` only)
- Test: `src/test/java/io/github/baevkir/sessionbot/internal/MessageScreenSenderTest.java`,
  `TimedSelfDeletingMessagesTest.java`, `ResponseExecutorTest.java`

**Interfaces:**
- Consumes: Task 1's `MessageKindMismatchException`, Task 3's `ScreenMethods`, `Rendered.sendable()`.
- Produces: `MessageScreenSender` behaviour below, used by `ResponseExecutor`, which also refuses a
  non-`sendable()` screen in a `Send` / `SendEphemeral` step when it renders (IAE, nothing sent).

Behaviour (spec "Editing", "Replacing", "Private screens"):
- `shown(card, rendered)`: `ScreenMethods.edit` empty → replace; `MessageKindMismatchException` → replace; any
  other `MessageUnavailableException` → `sendInPlaceOf` without removal (today's path); a non-`sendable()` screen
  propagates the error instead.
- Replace = `sendInPlaceOf`, then `remove(card)`: `editKeyboard(null)`, then delete; a refused drop
  (`MessageUnavailableException`) skips the delete; a refused delete is ignored; every removal failure is logged
  at DEBUG and the new message is still emitted.
- `edit(card, …)` (`ScreenSender.edit`): `ScreenMethods.edit` empty → `IllegalArgumentException` naming `show`
  and `Screen.unchanged()`, before any call; a mismatch fails as Telegram answered.
- `shownPrivately`: a mismatch on an Ephemeral card replaces it privately and removes it; on a Chat card (a
  public card from a private conversation) sends privately and keeps the card.
- `privately(...)` takes a `Supplier<PartialBotApiMethod<Message>>`; the standalone retry builds a new method.

- [ ] **Step 1: Write the failing tests** (mock `MessageSender`, as the file's other tests)

```java
@Test void aPhotoOnATextCardIsEditedInPlace()            // one EditMessageMedia, no send, emits the card
@Test void aTextOnAPhotoCardReplacesIt() {
    when(sender.edit(any())).thenReturn(Mono.error(TelegramFailures.kindMismatch(edit)), Mono.empty(), Mono.empty());
    // show(card, Screen.of(Text.of("x"))): SendMessage sent, then EditMessageReplyMarkup(null), then DeleteMessage; emits the new ref
}
@Test void aStickerReplacesTheCardWithoutTryingAnEdit()  // no edit of the content; send, drop keyboard, delete
@Test void aWrongIdNeverDeletesAMembersMessage()          // drop refused "message can't be edited" → no delete (Review Focus 2)
@Test void aCardThatCannotBeDeletedLosesOnlyItsKeyboard() // delete refused → completes, new message emitted
@Test void aFailedReplacementSendLeavesTheCard()          // send fails → no drop, no delete, error propagates
@Test void aGoneTextCardGetsANewMessageAndNoDelete()      // Review Focus 3
@Test void aCaptionOrUnchangedScreenOnAGoneCardFailsAndSendsNothing() // Review Focus 4
@Test void editOfAStickerScreenFailsBeforeAnyCall()       // ScreenSender.edit → IAE
@Test void editOfAMismatchedCardFailsWithTheMismatch()
@Test void aPrivatePhotoRetriedStandaloneUploadsTheBytesAgain() // Review Focus 1: both SendPhoto streams read 1,2,3
@Test void aPublicCardInAPrivateConversationIsKept()     // mismatch → private send, no drop/delete of the chat card
// TimedSelfDeletingMessagesTest: aPhotoScreenDeletesItself (SendPhoto, scheduled); aCaptionScreenCannotBeSent (IAE)
// ResponseExecutorTest: Response.onCard(Screen.photo(...)) on a tap edits the card with EditMessageMedia;
//   aSendOfACaptionScreenFailsBeforeAnyStep: Response.send(Screen.caption(...)).toast("x") → IAE, no call, no toast
```

- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='MessageScreenSenderTest,TimedSelfDeletingMessagesTest,ResponseExecutorTest'` — FAIL.
- [ ] **Step 3: Implement** the behaviour above in `MessageScreenSender`; `TimedSelfDeletingMessages.send(chatId,
  screen, …)` through `ScreenMethods.send`.
- [ ] **Step 4: Run** the same command, then `mvn -B clean verify` — PASS.
- [ ] **Step 5: Commit** `feat: show, replace and privately send media screens`.

### Task 5: Real-bot check, docs, PR (Part 1)

**Files:**
- Modify: `README.md` (screens section: kinds, `Media`, `caption` / `unchanged`, replacing), `CHANGELOG.md`
  (0.8.0 "Added": media screens, `MessageKindMismatchException`, `kindMismatch()`; "Changed": the two behaviours
  of the spec's "What changes for an existing bot"), `CLAUDE.md` (screens bullet: `Body`, `ScreenMethods`, the
  edit table, removal after the keyboard drop)
- Throwaway (scratchpad, not committed): a check on `@kbaev_test_bot` in the owner's private chat 563525222

- [ ] **Step 1: Real-bot check** through the starter's `MessageScreenSender` over a real client: a text card shown
  as a photo (edited in place), a photo card shown as text (replaced, old one deleted), a sticker / voice /
  video-note card edited with a photo screen (record the refusal; if it is not one of Task 1's phrases, add it
  there with a test), `Screen.caption` on a photo card, and in the test group a private photo replacing a public
  card. An inline card with `Media.bytes` rests on the Bot API's "a new file can't be uploaded" for inline
  messages; check it live only if inline mode is on for the test bot. Delete everything it sent; never print the
  token.
- [ ] **Step 2: Docs** as listed; `mvn -B clean verify` — PASS.
- [ ] **Step 3: Commit, push, PR** "feat: screens for single media (part of #68)", body "Part of #68"; wait
  for CI, merge, delete the branch.

---

## Part 2 — albums (`feature/album-screens`)

### Task 6: Album screens

**Files:**
- Modify: `screen/Body.java` (+ `AlbumBody(List<Screen> items)`), `screen/Screen.java` (`album(Screen...)`,
  `album(List<Screen>)`, `items()`), `screen/ScreenSender.java` (`default Mono<List<Message>> sendAlbum(String
  chatId, Screen album, User viewer)`), `internal/ScreenRenderer.java` (`Rendered` gains `List<Rendered> items`,
  empty unless an album),
  `internal/ScreenMethods.java` (`SendMediaGroup sendAlbum(Rendered rendered, String chatId)`),
  `internal/MessageScreenSender.java`, `internal/ResponseExecutor.java`, `internal/TimedSelfDeletingMessages.java`,
  README, CHANGELOG, CLAUDE.md
- Test: `ScreenTest`, `ScreenRendererTest`, `ScreenMethodsTest`, `MessageScreenSenderTest`, `ResponseExecutorTest`,
  `TimedSelfDeletingMessagesTest`, `SessionBotOfflineAutoConfigurationTest`

**Interfaces:**
- Consumes: Tasks 2–4.
- Produces: `Screen.album(...)`, `ScreenSender.sendAlbum(...)` (default: `UnsupportedOperationException`).

- [ ] **Step 1: Write the failing tests**

```java
// ScreenRendererTest
@Test void anAlbumOfOneOrElevenFails()
@Test void anAlbumMixesOnlyWhatTelegramAllows() // photo+video ok; document+photo fails; audio+document fails
@Test void anAlbumOrItsItemWithAKeyboardFails()
@Test void anAlbumOfStickersFails()             // only PHOTO, VIDEO, DOCUMENT, AUDIO items
// ScreenMethodsTest
@Test void anAlbumIsOneSendMediaGroupWithEachItemsCaption() // InputMediaPhoto/Video/…, caption html + HTML, silent
// MessageScreenSenderTest
@Test void sendAlbumEmitsEveryMessage()
@Test void sendOfAnAlbumEmitsTheFirstMessage()
@Test void anAlbumOnACardFails()                // onCard/show/edit/showOnCard/showOnCardEphemeral → IAE, no call
@Test void aPrivateAlbumInAGroupIsDroppedWithAWarning() // sendEphemeral, and send in a private conversation → empty
@Test void aPrivateAlbumInAPrivateChatIsSent()
// ResponseExecutorTest: Response.onCard(album) fails the response before any step; Response.send(album) and
//   Response.sendEphemeral(album) send it
// TimedSelfDeletingMessagesTest: an album fails with IAE
// SessionBotOfflineAutoConfigurationTest: offline sendAlbum completes empty
```

- [ ] **Step 2: Run** the tests above — FAIL.
- [ ] **Step 3: Implement**; album checks in `ResponseExecutor.call` for every step but `Send` and
  `SendEphemeral` (IAE at render, so a bad response sends nothing).
- [ ] **Step 4: Docs; real-bot check** (album of bytes sent; one item edited with `show(itemRef, Screen.photo(...))`
  and with `Screen.caption`); `mvn -B clean verify` — PASS.
- [ ] **Step 5: Commit, push, PR** "feat: album screens (part of #68)"; CI, merge, delete the branch.

---

## Part 3 — places, contacts, dice, polls (`feature/place-screens`)

### Task 7: The remaining kinds

**Files:**
- Modify: `screen/Body.java` (+ `LocationBody(double latitude, double longitude, Duration livePeriod)` —
  `null` period = static —, `VenueBody(double latitude, double longitude, String title, String address)`,
  `ContactBody(String phoneNumber, String firstName)`, `DiceBody(String emoji)` — `null` = Telegram's default —,
  `PollBody(String question, List<String> options, Boolean anonymous)`), `screen/Screen.java` (`location`,
  `liveLocation`, `venue`, `contact`, `dice()`, `dice(String)`, `poll`, and `Screen anonymous(boolean)`, which
  fails with `IllegalStateException` on any body but a poll), `MessageRef.java` (`Optional<BotApiMethod<?
  extends Serializable>> editLiveLocation(double latitude, double longitude, InlineKeyboardMarkup keyboard)`,
  empty for Ephemeral), `internal/ScreenRenderer.java`, `internal/ScreenMethods.java`,
  `internal/MessageScreenSender.java`, README, CHANGELOG, CLAUDE.md
- Test: `ScreenTest`, `ScreenRendererTest`, `ScreenMethodsTest`, `MessageScreenSenderTest`, `MessageRefTest`

- [ ] **Step 1: Write the failing tests**

```java
// ScreenRendererTest
@Test void aLivePeriodOutside60SecondsTo24HoursFails() // 59 s, 86401 s fail; 60 s, 86400 s pass
@Test void aPollOfOneOptionFails()
// ScreenMethodsTest
@Test void eachKindIsSentWithItsMethod()               // SendLocation (live_period), SendVenue, SendContact, SendDice, SendPoll (is_anonymous)
@Test void aLiveLocationIsEditedInPlace()              // EditMessageLiveLocation with markup
@Test void anEphemeralLiveLocationCannotBeEdited()     // edit → empty (replaced)
@Test void theOtherKindsAreNeverEdited()               // static location, venue, contact, dice, poll → empty
// MessageScreenSenderTest
@Test void aDiceOrPollSentPrivatelyInAGroupIsDroppedWithAWarning()
@Test void aDiceOrPollSentPrivatelyInAPrivateChatIsSent()
@Test void aVenueReplacesATextCard()                   // send, drop keyboard, delete
// MessageRefTest: editLiveLocation of each ref kind
```

- [ ] **Step 2: Run** the tests above — FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Docs; real-bot check** (live location edited; a contact card shown as text keeps the contact, as
  the spec accepts; a dice replaced loses its keyboard); `mvn -B clean verify` — PASS.
- [ ] **Step 5: Commit, push, PR** "feat: place, contact, dice and poll screens", body "Closes #68"; CI, merge,
  delete the branch; close milestone item.
