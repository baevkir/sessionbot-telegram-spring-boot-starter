# Screens for every message type (#68)

Date: 2026-12-09 · Status: draft, builder-checked · Milestone 0.8.0 · Part 4 of `2026-12-04-screens-design.md`
Owner's choices: completeness of the library is the goal, family-iot's health-digest charts the first consumer;
approach A (the new screen picks the edit, Telegram's refusal of a card of another kind means "replace"); the
kind mismatch classified for every `MessageSender` call, not only for screens.
Everything else is the implementer's call, marked as such where it matters.

## Intent and why

A `Screen` is text plus a keyboard. A bot that sends a photo, a document or an album leaves screens for raw
telegrambots methods: `SendPhoto`, `SendMediaGroup`, `EditMessageMedia`, `EditMessageCaption`, each with its chat
id, parse mode and keyboard written by hand, and its own send-or-edit logic. family-iot's `HealthDigestPresenter`
does exactly that for its charts: a PNG photo or an album of PNGs, one chart replaced in place, a caption marking
a chart stale.

The owner wants every message type behind the same `Screen`, `Response` and `ScreenSender` API, so a screen of
any kind is described once from its data and the library decides how it reaches the chat, as text screens do.

## What a real bot showed (spike, 2026-12-09)

`@kbaev_test_bot`, a private chat, telegrambots 10.4.0. Each message sent with an inline keyboard, then edited
with a method for another kind:

| card \ edit        | `editMessageText`        | `editMessageCaption`        | `editMessageMedia` (photo)        | `editMessageLiveLocation`        | `editMessageReplyMarkup` |
|--------------------|--------------------------|-----------------------------|-----------------------------------|----------------------------------|--------------------------|
| text               | (works)                  | —                           | **works: the text becomes a photo** | there is no live location …    | (works)                  |
| photo              | there is no text …       | (works)                     | works, also into a document       | there is no live location …      | (works)                  |
| dice               | message can't be edited  | message can't be edited     | message media can't be edited     | message can't be edited          | works                    |
| contact            | message can't be edited  | message can't be edited     | message media can't be edited     | message can't be edited          | works                    |
| static location    | message can't be edited  | message can't be edited     | message media can't be edited     | message can't be edited          | works                    |
| live location      | there is no text …       | there is no caption …       | message media can't be edited     | works                            | works                    |
| poll               | there is no text …       | there is no caption …       | message media can't be edited     | there is no live location …      | works                    |
| album item (photo) | —                        | works                       | photo works; a document: can't change media type in the album | — | "not modified": an album item takes no keyboard |

(Each refusal is `400 Bad Request: <text>`; "…" stands for "in the message to edit".)

Also:

- `editMessageMedia` with the card's own `file_id` and a new caption works; with the same caption and keyboard it
  answers "message is not modified", as `editMessageCaption` does. The classifier already reads that as success.
- **A text card becomes a photo in place**, so the 2026-12-04 direction's "text into a photo is replaced" is wrong:
  it is an edit. The other way, a photo card into text, is refused.
- **A dice message cannot be deleted** for a while: "message can't be deleted for everyone".
- telegrambots 10.4.0: every single-message send except `SendDice` and `SendPoll` is a `CallbackReplyMethod` with
  `ephemeral_message_parameters`, so it can be sent privately; `SendMediaGroup` cannot. Ephemeral edits exist for
  text, caption, media and keyboard (`EditEphemeralMessage*`), not for a live location.

## Goals

- `Screen` covers every message type a bot sends in a chat: photo, document, video, animation, audio, voice,
  video note, sticker, location (static and live), venue, contact, dice, poll, and an album.
- The same `Response` steps (`onCard`, `send`, `edit`, `show`, `sendEphemeral`, `onCardEphemeral`) and the same
  `ScreenSender` methods take a screen of any kind. An existing bot upgrades without code changes and keeps its
  behaviour (see "What changes for an existing bot").
- An edit is in place whenever Telegram can make it, and replaced otherwise: `onCard` / `show` always end with
  the card showing the screen. No state is kept.
- The digest charts can move to screens: a photo or an album of PNG bytes, one album item replaced, a caption
  changed without re-uploading the chart.

## Non-goals

- Kinds outside the issue's list: live photos, paid media, rich messages, widgets, games, invoices, checklists,
  stories. A raw `PartialBotApiMethod` result keeps covering them.
- Optional fields of each kind beyond the essentials: thumbnails, durations, performer and title of an audio,
  spoilers, caption above media, quizzes and every poll setting but anonymity. They can be added to the screen
  later without breaking it. A raw result covers them today.
- Remembering what a card shows. The library learns it only from Telegram's answer.
- Telling the app which method an edit used.

## Anti-goals

- A text bot that behaves differently after the upgrade, beyond the fix in "What changes for an existing bot".
- Deleting a message the app did not ask to replace (see "Replacing").
- A chart uploaded twice when only its caption changed, because the API gave no way to say so.

## Approaches

- **A. The new screen picks the method; Telegram's refusal of a card of another kind means "replace"**
  (chosen by the owner). One path for a tap and for `show(chatId, messageId)` with no state; one refused call
  when the card's kind changes, which is rare.
- **B. A, plus reading the tapped card first.** The opening message says whether the card is text or a photo, so
  a tap needs no refused call. Two ways to decide instead of one, for a rare saving; outside a tap A is needed
  anyway. Rejected.
- **C. The kind kept in `MessageRef`.** Apps keep message ids, not refs (family-iot stores card ids in its
  database), so A is still needed. State without a gain. Rejected.

## Design

### The screen

`Screen` stays one immutable value, now of a content and a keyboard. `Screen.of(Text)` is unchanged; new
factories, each a content (internal sealed type) with the keyboard methods and `silent()` as today:

- `photo / document / video / animation / audio / voice(Media)` and the same with `(Media, Text caption)`;
- `videoNote(Media)`, `sticker(Media)`;
- `location(double latitude, double longitude)`, `liveLocation(latitude, longitude, Duration period)`;
- `venue(latitude, longitude, String title, String address)`, `contact(String phoneNumber, String firstName)`;
- `dice()` and `dice(String emoji)`;
- `poll(String question, List<String> options)` and `.anonymous(boolean)` on it (Telegram's default otherwise);
- `album(Screen... items)` and `album(List<Screen> items)`: each item a photo, video, document or audio screen
  without a keyboard, its caption its own (Telegram shows the first item's as the album's).
- **Caption or keyboard only** (implementer's call, for the "stale chart" case): `Screen.caption(Text)` keeps the
  card's media and changes its caption (and keyboard); `Screen.unchanged()` keeps the card's content and changes
  only its keyboard. They describe a change, not a message: they are never sent, and an edit of a card that is
  gone fails with `MessageUnavailableException` instead of sending one in its place.

For tests, as `text()` today: `kind()` (an enum of the kinds), `media()`, `caption()`, `items()` for an album;
`text()` stays and is empty for a screen without text. Exact accessor names are the implementer's.

`Media` (package `screen`): `Media.id(fileId)`, `Media.url(url)`, `Media.bytes(String name, byte[] bytes)`, an
immutable value with `equals` (bytes compared by content). A `Media.id` equal to the card's own file id edits the
caption through `editMessageMedia` without an upload, as the spike showed; `Screen.caption` needs no id at all.

### Rendering

`ScreenRenderer` renders any screen: labels in the viewer's locale, text and captions as Telegram HTML, the
keyboard. When a screen is rendered it fails with `IllegalArgumentException`:

- text empty or over 4096 visible characters (as today); a caption over 1024;
- a keyboard on an album, or on an album item; an album of fewer than 2 or more than 10 items, or mixing what
  Telegram does not allow (photos and videos mix; documents only with documents; audio only with audio);
- a live period outside Telegram's range; a poll with fewer than 2 options; an action no `@OnCallback` handles
  (as today).

`Rendered` becomes the rendered content plus keyboard and `silent`, able to build the method for each use: a send
for a chat, an edit for a `MessageRef` (or none when the kind cannot be edited), the ephemeral variants. A
`Media.bytes` becomes a new `InputFile` over a new stream each time a method is built, since a stream is read
once: a retried send (the private send's standalone retry) builds its method again.

### Editing (approach A)

The new screen picks the method; the card's kind is never looked up:

| screen                                        | edit                                                    |
|-----------------------------------------------|---------------------------------------------------------|
| text                                          | `editMessageText`                                       |
| photo, video, document, animation, audio      | `editMessageMedia`: media, caption and keyboard at once |
| `caption(Text)`                               | `editMessageCaption`                                    |
| `unchanged()`                                 | `editMessageReplyMarkup`                                |
| live location                                 | `editMessageLiveLocation`                               |
| voice, video note, sticker, static location, venue, contact, dice, poll | none: replaced at once        |
| album                                         | not shown on a card (below)                             |

Each through the `MessageRef`'s own method: a chat message, a business one (its connection id), an ephemeral
one (`EditEphemeralMessage*`; a live location has none, so it is replaced), an inline-mode one (no new upload:
`Media.bytes` on an inline card fails with `IllegalArgumentException`). `MessageRef` gains the public edit
builders next to `editText` and `editKeyboard`.

`TelegramCallClassifier` reads the refusals that mean "the card is of another kind" as a new public
`MessageKindMismatchException extends MessageUnavailableException` (name: implementer's call): "there is no text
in the message to edit", "there is no caption in the message to edit", "there is no live location in the message
to edit", "message media can't be edited", "can't change media type in the album". Being a
`MessageUnavailableException`, it keeps `ScreenSender.edit`'s contract (edit only, fails so) and every existing
`catch`.

The classification is the shared classifier's, so it holds for **every** `MessageSender` call, a raw
`MessageSender.edit` too (owner's choice over classifying only inside `MessageScreenSender`): Telegram's answer
reads the same whoever made the call. `TelegramResponses` and `TelegramFailures` gain `kindMismatch()` (built
through the classifier, as the others), so an app's tests cannot drift from it.

### Replacing

`onCard`, `show`, `edit` (the `Response` step) and the private variants replace a card they cannot edit: the new
message is sent first, then the card is removed as `Response.deleteCard` removes it (deleted; when Telegram
refuses, as for a dice message or one over 48 hours old, its keyboard is dropped). A failed send leaves the card.
`onCard` / `show` emit the new message, as today when a card is gone.

The card is removed only after a `MessageKindMismatchException`, or for a screen that cannot be edited in place
(no call was made, so nothing is known of the card). A card that is gone, or that Telegram "can't edit" (the
phrase it also uses for a message the bot may not touch), gets a new message as today and is not removed. A
dice, contact or static-location card edited with a text or media screen answers "message can't be edited" and so
keeps its old message next to the new one; an accepted cost, since telling it apart from "not yours" needs the
card's kind.

**Removal proves the card is the bot's own first** (implementer's call, from the builder check): its keyboard is
dropped (`editMessageReplyMarkup` with none, which the spike showed works on every kind of the bot's own
messages, and which Telegram refuses for a message the bot did not send), then it is deleted. A refused drop
leaves the card alone; a refused delete (a dice message) leaves it without its keyboard. So a wrong or stale
message id given to `show(chatId, messageId, Screen.sticker(...))` never deletes a member's message. Checked live
on the owner's own photo and text in a private chat (2026-12-09): every edit, keyboard included, is refused with
"message can't be edited", except `editMessageMedia`, refused with "message media can't be edited", a kind
mismatch, so a photo screen takes the replacing path too and only the refused drop keeps the message. A channel is
the exception, found in the final review: a bot admin allowed to edit other admins' posts can drop their keyboard,
so a wrong id there can delete one; accepted, since ids never repeat in a chat and only an id the app got wrong
reaches another admin's post. A failure while removing is logged and the new message is still emitted.

`ScreenSender.edit` never replaces: on a card of another kind it fails with the `MessageKindMismatchException`
Telegram's answer became. A screen that has no edit method at all (a sticker, a dice, ...) fails it with
`IllegalArgumentException` before any call, naming `show` (replace) and `Screen.unchanged()` (keyboard only)
(implementer's call: no exception is made up as if Telegram had answered). `Screen.caption` and
`Screen.unchanged()` on any path that would have to send fail the same way.

### Albums

An album is several messages, so it is only sent: `Response.send(album)`, `ScreenSender.send(chatId, album,
viewer)` (emits the first message) and a new `ScreenSender.sendAlbum(chatId, album, viewer)` emitting every
message, for an app that edits items later (family-iot replaces one chart by its message id). A default method
failing with `UnsupportedOperationException`, as the other additions. `onCard`, `show`, `edit` and
`onCardEphemeral` fail with `IllegalArgumentException` for an album; a private send of one follows "Private
screens" (Telegram has no private album). One item is edited as a
screen of its own: `show(itemRef, Screen.photo(Media.bytes(...)))` or `Screen.caption(...)`, keyboard-less.

### Private screens

`sendEphemeral` / `onCardEphemeral` take every single-message kind. Telegram cannot send a dice, a poll or an
album privately (implementer's calls, from the builder check):

- in a private chat, where a private step is a plain send anyway, they are sent;
- in a group, from a private step or a private conversation (`CommandContext.isEphemeral()`, where `send` and
  `onCard` are private too), they are dropped with a WARN, as `TelegramUpdateHandler` drops a raw result that
  would post publicly: a private conversation never posts in the group.

A public card edited from a private conversation (`Response.edit(ref, ...)` on a chat message) that has to be
replaced is not removed: the screen is sent privately, as when that card is gone today, and the group's message
stays. `EphemeralSends` already works on any `PartialBotApiMethod`; the private send's retries build a new method
each time (see "Rendering").

### `SelfDeletingMessages`

`send(chatId, screen, viewer, ttl)` (#111) takes any single-message kind; an album fails with
`IllegalArgumentException`.

### What changes for an existing bot

Nothing it compiles against changes. Two behaviours do, both listed under "Changed" in the CHANGELOG:

- a text screen shown on a card that is a photo (or any media) used to fail with a plain `TelegramCallException`,
  logged, leaving the photo; now the photo is replaced by the text message;
- a raw `MessageSender` edit Telegram refuses because the message is of another kind fails with
  `MessageKindMismatchException`, a `MessageUnavailableException`, instead of a plain `TelegramCallException`, so
  an app's `catch (MessageUnavailableException)` now takes it (family-iot's `DigestMessenger.editChart` would
  replace such a chart, which is what it wants).

## Delivery

Three pull requests in 0.8.0, each usable alone (implementer's call):

1. The model, `Media`, single media kinds (photo, document, video, animation, audio, voice, video note, sticker),
   captions, `caption` / `unchanged`, the edit table, replacing, the classifier and `kindMismatch()` in
   `testing`, private media screens.
2. Albums: `album`, `sendAlbum`, the album checks.
3. Location, live location, venue, contact, dice, poll.

Each ends with a short real-bot check on the test bot of what it relies on and the spike did not cover:
sticker / voice / video note refusals (assumed "message media can't be edited"), an inline card with
`Media.bytes`, a private photo replacing a public card.

## What success looks like

- family-iot's digest presenter can drop `SendPhoto`, `SendMediaGroup`, `EditMessageMedia` and
  `EditMessageCaption` for screens (that migration is family-iot's own issue).
- A handler shows a photo on a text card, and a text on a photo card, with `Response.onCard`, and the chat ends
  with one card showing the screen.

## Left to the implementer

Internal names and types, the exact factory overloads, test accessor names, the split of `ScreenRenderer`, the
README's structure, and anything the spike did not settle, verified on the test bot.
