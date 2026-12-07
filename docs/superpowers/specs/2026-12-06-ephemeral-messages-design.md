# Ephemeral messages: private commands and private screens in groups (#80)

Date: 2026-12-06 · Status: approach 1 (privacy follows how the command arrived), private commands cover typed
prompts too — the owner's choices; everything else is the implementer's call · Milestone 0.6.0 · Builds on #90

## Intent and why

After #90 a group conversation belongs to the member who started it, but everyone in the chat still sees it: the
member's command, every prompt, every typed answer, the result. In a busy group that is noise for everyone else,
and some answers (a member's own list, their settings) are nobody else's business.

Telegram's ephemeral messages (Bot API 10.2–10.4) show a message to one member of a group only. The owner wants
the starter to use them in two ways:

- **A. Private screens.** App code shows a screen only to the member who acts, inside any group conversation.
- **B. Private commands.** A command a member picks from the menu runs entirely in private: the command itself,
  its prompts, the member's answers, typed or tapped, and its result are seen only by that member and the bot.

## What a real bot showed (spike, 2026-12-06)

A throwaway bot in a group with privacy mode on, the bot not an admin, a second account watching:

- A command marked `is_ephemeral` in the menu and **picked from the menu** arrives as an ephemeral message:
  `message_id` 0, an `ephemeral_message_id`, `receiver_user` = the bot. The same command **typed by hand** arrives
  as an ordinary public message.
- The bot can answer privately **without admin rights** in two ways:
  - a reply to the member's ephemeral message (`reply_parameters.ephemeral_message_id` plus
    `receiver_user_id`), within 15 seconds of that message;
  - a reply to a tap, with `callback_query_id` plus `receiver_user_id`, on a public card and on an ephemeral one.
- A standalone ephemeral message (`receiver_user_id` alone) fails with `BOT_NOT_ADMIN`: it needs admin rights.
- A member's reply to an ephemeral prompt, typed text or a command, arrives as an ephemeral message itself, with
  `reply_to_message` = the prompt (its `ephemeral_message_id` and `receiver_user`). A `ForceReply` on an ephemeral
  prompt opens the member's reply field. The second account saw none of it.
- A tap on an ephemeral message's button arrives with `message` = that message (`message_id` 0,
  `ephemeral_message_id`, `receiver_user` = the member); `TappedMessages.refOf` already makes a
  `MessageRef.Ephemeral` of it.
- `replace_callback_query_message` shows the reply in place of a **public** card, for the tapper only; on an
  ephemeral card Telegram refuses it (`EPHEMERAL_QUERY_NOT_ALLOWED`), so an ephemeral card is edited instead.
- `editEphemeralMessageText` answers `true`; `deleteEphemeralMessage` works.
- A send with `callback_query_id` and **no** receiver is delivered, but Telegram answers with a `Message`, and
  telegrambots 10.4.0 expects `true` for it and throws ("expected true"). See "Found on the way".
- A tap's id works for private sends after the tap was answered, for several sends, and 5 seconds after the tap;
  20 seconds after it Telegram refuses ("query is too old"), as it does for an answer to the tap. So a tap gives
  the same window, about 15 seconds, as a member's ephemeral message.
- A `ForceReply` on a reply to a tap works, and the member's typed reply to it arrives ephemeral.
  `replace_callback_query_message` together with `receiver_user_id` works.
- Ephemeral messages were still shown 30 minutes after they were sent.
- An `is_ephemeral` command picked from the menu of a private chat with the bot did not reach the bot at all.
  Unexplained; see "Verify with the real bot".
- With privacy mode on, a member's reply to a public prompt reaches the bot (the #90 real-bot check).

## Goals

- **Private commands (B).** `@BotCommand(ephemeral = true)` marks the command `is_ephemeral` in the menus the
  starter builds. A conversation opened privately stays private to its end: prompts, re-asks, results, the guard's
  denial, the error handlers' answer, `/help` for an unknown command, a bare update's `/help`.
- **Private screens (A).** A command or action shows a screen only to the member who acts:
  `Response.sendEphemeral(screen)` sends one to them; `Response.onCardEphemeral(screen)` shows it in place of the
  tapped card, for them only. `ScreenSender.sendEphemeral(context, screen)` does the same from app code.
- **No admin rights needed** for either, in the normal flow.
- **Never public by mistake.** When a private message cannot be delivered privately, it is not sent at all.
- **Typed and tapped answers** both work in a private conversation.

## Non-goals

- `/help` itself in the menu as an ephemeral command, and per-member menus (#95).
- Ephemeral media groups, polls and other sends Telegram does not offer as ephemeral.
- Private chats with the bot: every message there is private already, so nothing changes in them.
- Making a command typed by hand private (that needs admin rights; see Approaches).

## Anti-goals

- Anything of a private conversation, or an `...Ephemeral` screen, reaching the group publicly.
- A bot that does not opt in behaves differently.
- The main flow depends on the bot being an admin.

## Approaches

**What makes a conversation private** (the owner's choice: 1).

1. **How the command arrived** (chosen). A conversation is private when it was opened by an ephemeral message (a
   command picked from the menu, or a member's reply to an ephemeral message) or by a tap on an ephemeral message
   (a button of a private card). Everything the bot then sends is a reply to the member's latest ephemeral message
   or to their tap, which Telegram allows without admin rights. The same command typed by hand runs publicly, as
   after #90.
2. **The command, always.** Private even when typed by hand. Rejected: a public command leaves the bot nothing to
   reply to privately, so every message would need admin rights, which bots in groups rarely have.

**Private commands and typed prompts** (the owner's choice: covered). The spike showed a member's typed reply to
an ephemeral prompt is itself ephemeral, so a private conversation asks for typed answers as well as taps.

## Design

### Which conversation is private

`ConversationState` (and `CommandContext`, read-only: `isEphemeral()`) is ephemeral when the chat is a group and
its opening update is

- a message with an `ephemeral_message_id`, or
- a tap whose message has an `ephemeral_message_id`.

Its prompts are then ephemeral, so the member's answers to them are ephemeral too, and a tap on its prompt or
card opens or continues a private conversation. A private chat (not a group) never has an ephemeral conversation.

### Delivering privately

A message "delivered privately" to the member who acts, given the update being handled (the "current update"):

1. **The current update is a tap, received less than 15 seconds ago:** the send gets
   `ephemeral_message_parameters` with `receiver_user_id` = the tapper and `callback_query_id` = the tap. Never
   without the receiver (see "Found on the way"). It works whether or not the tap was already answered, and for
   several sends.
2. **Else, the current update is the member's ephemeral message, received less than 15 seconds ago:** the send
   gets `ephemeral_message_parameters.receiver_user_id` = the member and `reply_parameters.ephemeral_message_id`
   = that message.
3. **Else** (the window passed, or the member's message is public): the send gets `receiver_user_id` alone, which
   works only when the bot is an admin. When Telegram refuses it, the message is logged at WARN and dropped.

The window counts from when the update reached the bot, so an update that waits in its chat's queue behind other
members' dispatches uses part of it; one that waits past it falls to rule 3. A dispatch takes far less, so this is
rare. *(implementer's call)*

A message that cannot be ephemeral (a `SendMediaGroup`, a poll, anything that is not a `CallbackReplyMethod`) in a
private conversation is dropped with a WARN, never sent publicly. *(implementer's call)*

### Private commands (B)

- **The menu.** `@BotCommand(ephemeral = true)` (default `false`) sets `BotCommand.isEphemeral(true)` in
  `CommandMenus` (the default menu and `CommandMenuService`'s chat menus); a command that is not ephemeral sends no
  flag, so its menu entry is unchanged. On a `hidden` command it changes nothing, since that has no menu entry.
- **What a private conversation sends.** Every `CallbackReplyMethod` the dispatch of a private conversation emits,
  a command's results and prompts, the guard-denied answer, `/help`, and the `memberFailed` answer, is delivered
  privately before it is executed. A method that already sets `ephemeral_message_parameters` keeps them.
  Edits, deletes and answers to the tap are executed as returned: they target a message the command chose.
- **Prompts.** A private prompt with no markup of its own gets a `ForceReply` (`selective` is harmless; only the
  member sees the prompt), so the member's reply field opens. It replies to the member's latest ephemeral message
  as delivery rule 2 says; #90's public reply target (`GroupChats.asGroupPrompt`) is not used for it.
- **Recording prompts.** A privately delivered prompt answers with a `Message` (`message_id` 0,
  `ephemeral_message_id`, `receiver_user`), recorded in `questionMessages` like any prompt. Its `MessageRef` is a
  `MessageRef.Ephemeral`, so a tap on it matches by ref and its clean-up uses `deleteEphemeralMessage`.
- **Answers.** A member's typed reply to a private prompt is matched by the replied-to message's `MessageRef`
  (`MessageRef.of(reply_to_message)`), not by its `message_id`, which is 0 for every ephemeral message. A
  replied-to message whose ref cannot be built is no prompt.
- **Clean-up.** As in #90: the conversation's prompts are deleted however it ends, now through
  `deleteEphemeralMessage`; the member's own ephemeral messages stay.

### Private screens (A)

- `Response.sendEphemeral(screen)`: the screen, delivered privately to the member who acts.
- `Response.onCardEphemeral(screen)`: when the current update is a tap on the conversation's card (the message
  whose button opened it), the screen in place of that card for the tapper only, if it is **public**
  (`replace_callback_query_message`, with the receiver and the tap's id), or the card edited, if it is
  **ephemeral**, as `onCard` does. Otherwise (no tap, or a tap on a later prompt), as `sendEphemeral`.
  *(implementer's call)*
- `ScreenSender.sendEphemeral(CommandContext context, Screen screen)`: `sendEphemeral` from app code; emits the
  `MessageRef` of the sent message. A private message to any member outside a command needs admin rights and is
  sent through `MessageSender` with `EphemeralMessageParameters`, as today.
- In a private chat, `sendEphemeral` and `onCardEphemeral` behave as `send` and `onCard`.
- In a private conversation, `Response.send` and `ScreenSender.onCard(context, …)` deliver privately too, so a
  command written for public use stays private when it runs privately. `edit`, `show`, `delete` and `deleteCard`
  act on the message they name.

### Fixes the design needs in #90's group code

Every ephemeral message has `message_id` 0:

- a typed reply is matched to a prompt by `MessageRef` (above);
- a public prompt's reply target (`GroupChats.asGroupPrompt`) skips the member's ephemeral messages;
- a private chat's clean-up (`DispatcherBotCommand.conversationMessages`) never deletes by `message_id` 0: should an
  ephemeral message ever arrive in a private chat, its ref is a `MessageRef.Ephemeral`;
- nothing else may take `message_id` 0 for an identity. *(the builder checks every use)*

### Lifetime

A private conversation lives as a public one does (`chat-idle-ttl`, 30 minutes by default). Telegram may reuse an
ephemeral id once its message is deleted or expires, and the spike saw ephemeral messages still shown after 30
minutes, so a conversation's refs stay valid while it lives. *(implementer's call: no shorter lifetime and no extra
guard; cost if wrong: a stale prompt ref could match, or delete, a later private message of the same member)*

## Found on the way

**Callback-only sends fail in telegrambots 10.4.0.** A send with `callback_query_id` and no receiver (#89's
`callbackOnly()`, `SentMessage`) is delivered by Telegram, which answers with a `Message`; telegrambots expects
`true` for it and throws "Unable to deserialize response: expected true". `MessageSender.sendWithResult` therefore
fails for a reply that was in fact sent, and `TelegramUpdateHandler.executeResult` logs an error for it. #80's own
sends always carry the receiver, so they are not affected. The fix for #89's path (and a report to telegrambots)
is a separate issue, filed with this design.

## Compatibility

- **No change without opt-in.** `ephemeral` defaults to `false`; the new `Response` and `ScreenSender` methods
  are additions. `ScreenSender` gets its method in a way that does not break an app's own implementation.
  *(implementer's call how)*
- **`CommandContext.isEphemeral()`** is new and read-only.
- **The #90 fixes** change behaviour only for ephemeral messages, which no bot receives unless it marks a command
  `is_ephemeral` in its menu, or sends ephemeral cards with buttons itself.
- **A tap on an ephemeral card the app sent itself** (possible since #89, through `MessageSender`) now opens a
  private conversation, so what it sends back stays private. #89 is not released yet, so no released bot changes;
  the CHANGELOG says so under Changed. *(implementer's call)*
- **README:** a section on private commands and private screens: how to opt in, what the member and the others
  see, that a command typed by hand stays public, the 15-second window and when admin rights are needed.
  **CHANGELOG** 0.6.0, Added.

## Verify with the real bot (part of done)

With the test bot and group (privacy mode on, not an admin):

- a private command end to end: typed and tapped prompts, a re-ask, the result, the clean-up;
- a private screen (`sendEphemeral`, `onCardEphemeral`) from a public conversation;
- an `is_ephemeral` command in a private chat with the bot: what arrives, if anything, and that the conversation
  works there as before;
- the second account sees none of it.

## Left to the builder

- Where delivery lives: one internal type used by the handler's dispatch and by `ResponseExecutor` /
  `MessageScreenSender`.
- How the 15-second window is judged (the clock against the message's `date`, or try and fall back) and its
  margin; the clock must be controllable in tests.
- How `ScreenSender` grows without breaking implementors.
- Test fixtures for ephemeral messages, replies and taps.
