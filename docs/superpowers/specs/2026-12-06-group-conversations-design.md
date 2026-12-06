# Group chats: a conversation belongs to the member who started it (#90)

Date: 2026-12-06 · Status: typed answers in groups are replies (approach A) — the owner's choice; everything else
is the implementer's call, handed over by the owner · Milestone 0.6.0

## Intent and why

Today a conversation belongs to the chat (README, "Group chats"):

- in a group, any member's reply or tap continues the open conversation;
- the `AuthInterceptor` and command guards judge the member who opened it;
- so another member can continue, and complete, a guarded multi-step command under the opener's permissions;
- and two members cannot run commands at the same time.

The owner wants groups to work per member: a member's conversation is theirs alone, several members can run
commands at once, and the checks judge the member who acts. Private chats behave as today.

Why now: Telegram's ephemeral messages (#80), shown to one member of a group, only pay off once groups work per
member, so #80 builds on this.

## Telegram facts this rests on

- **Privacy mode** is on by default. A bot in privacy mode receives from a group only: commands meant for it
  (`/cmd@ThisBot`, and `/cmd` when it was the last bot to write there), replies to its messages, messages sent
  via it, and service messages. A bot that is an admin, or has privacy mode off, receives every message.
- **Taps** (`callback_query`) always reach the bot, whatever the privacy mode.
- **`ForceReply` with `selective: true`** opens the reply field only for the members it targets: those
  @mentioned in the text, and the sender of the message the bot's message replies to. A message carries one
  `reply_markup`: either an inline keyboard or a `ForceReply`, never both.

## Goals

- **Per-member conversations in groups.** A member's command opens their own conversation. Their replies and
  taps continue only it. Several members' conversations live in one chat at once.
- **Checks judge whoever acts.** Since only the opener can continue a conversation, the `AuthInterceptor` and the
  guards, which judge the opener, judge the member who acts on every update.
- **Someone else's prompt.** A tap on another member's prompt changes nothing and gets a short answer: "This
  question is for another member".
- **Works in privacy mode.** A typed answer in a group is a reply to the member's prompt. The starter makes that
  the natural gesture: a prompt without a keyboard opens the reply field for its member only.
- **Quiet in groups.** Group chatter that is not addressed to the bot never reaches a conversation, a text
  handler, the text router, or `/help`.
- **Private chats** behave exactly as today.

## Non-goals

- **Per-member command menus in groups** (`BotCommandScopeChatMember`). Access never depends on the menu, since
  guards are checked on every update. A follow-up issue.
- **Forum topics.** Prompts are not placed in the member's topic. A follow-up if a consumer needs it.
- **Ephemeral prompts and replies** shown only to the member: #80.
- **Mentions** (`@ThisBot text`) as a way to address the bot.
- **Channels**, and persisting conversations across restarts.
- **The real-bot check in a group** (privacy mode on and off, `ForceReply`): done with #80, as agreed.

## Anti-goals

- A member can continue, complete or cancel another member's conversation.
- The bot answers group chatter, with `/help` or anything else.
- One member's failure throws away other members' conversations.
- Anything changes in a private chat.

## Approaches

**How a chat's updates are partitioned.**

1. **One queue per chat, a conversation per member inside it** (chosen). The chat's stream stays as it is, so
   the public `InboundUpdateBus` / `ChatUpdateStream` contract and `max-concurrent-chats` keep their meaning. The
   fold keeps a conversation per member instead of one per chat. A chat's updates are still handled one at a
   time. A dispatch is short (a conversation waits for input between updates, without holding the queue), so
   members are not kept waiting in practice.
2. **One queue per (chat, member).** True parallelism between members. Rejected: it changes the public bus
   contract an app may implement, and updates that belong to the chat, not to a member (membership changes,
   reactions, join requests), would need a queue of their own.
3. **Lock the chat's single conversation to its opener.** Rejected: it fixes safety, but members still cannot run
   commands at once.

**What a typed answer is in a group** (the owner's choice: A).

- **A. Only a reply to the member's prompt** (chosen). It works in privacy mode, and chatter never becomes an
  answer.
- B. Any next message of the member. Rejected: it needs privacy mode off and takes a passing remark for an answer.

## Design

### Which conversation an update belongs to

The handler's fold keeps, per chat, a map of conversations keyed by the acting member's user id
(`UpdateWrapper.getFrom()`). A private chat has one member, so its map holds at most one conversation and
behaves as today. A chat is a group when its type is `group` or `supergroup`; only groups follow the rules
below.

Steps that stay as they are, in this order:
1. the `@OtherBot` filter;
2. the close button (anyone may close a self-deleting message, as today);
3. updates that are neither a message nor a tap go to the membership and update handlers, outside every
   conversation.

Then, in a group:

**A tap**
1. On a prompt of *another* member's open conversation: answered with the new toast `conversation.notYours`.
   Nothing else happens, whatever the button's data, a command included.
2. Data that is a command (`/cmd…`, a card's button, a typed `@CallbackAction`): opens a new conversation for the
   tapper, replacing the tapper's own open one, as a command does today.
3. On a prompt of the tapper's own open conversation: continues it, including `refreshContext` and `skip`.
4. Anything else, i.e. an answer tap on a message that is no open conversation's prompt (a conversation that closed,
   expired, or was lost in a restart): answered with the existing `action.stale` toast ("This button is out of
   date"). No `/help` in the group.

**A message**
1. A command addressed to this bot or to no bot: opens a new conversation for the sender, replacing their own
   open one. A command that names no bot may be meant for another bot, so in a group the starter stays quiet
   when it would otherwise answer for itself:
   - an **unknown** command without `@ThisBot` is ignored (DEBUG), instead of `/help`;
   - the default `HelpGuardDeniedHandler` likewise sends nothing for a **denied** command without
     `@ThisBot`, so a denial never reveals that the command exists. An app's own `GuardDeniedHandler` is
     called as today.

   `/cmd@ThisBot` gets the same `/help` as today. *(implementer's call)*
2. A reply to a prompt of the sender's own open conversation: continues it. The content is taken as it is in a
   private chat: text, a document, a contact.
3. A reply to a prompt of another member's open conversation: ignored (DEBUG). It is most likely one member
   talking to another.
4. A reply to any other message of this bot: a bare update, as today. It goes to the contact, document and photo
   handlers, the reply handlers, the text handlers and the router, and finally `/help`. The sender's open
   conversation, if any, stays as it was. *(implementer's call)*
5. Anything else is not addressed to the bot, service messages included (a member joined, left, the title
   changed). It never becomes a bare update: it goes only to the `UpdateHandler`s, like an edit or a reaction.
   Without a handler that supports it, it is dropped at intake (`wants`), so chatter is not even queued.

**Telling prompts and replies apart**
- "A prompt of a conversation" is a message in its `questionMessages`. A tap is matched against them by
  `MessageRef`: `TappedMessages.refOf(tap)` against `MessageRef.of(question)`.
- "A reply to the bot" is a message whose `reply_to_message` comes from a bot whose username equals
  `bot-username` (case-insensitive). A reply to a prompt is matched by that replied-to message's id against the
  prompts' ids, in the same chat.

### Prompts in a group

When the starter sends a prompt in a group (a `SendMessage` a command emits while its conversation waits for
input, so `ContextState.progress`, re-asks included), it adds two things the prompt does not set itself:

- `reply_markup`: a `ForceReply` with `selective: true`, only when the prompt has no markup of its own. A prompt
  with an inline keyboard keeps it, and its member types an answer, if one is allowed, by replying to it by hand.
- `reply_parameters`: a reply to the member's latest message in this conversation (the command they typed or
  their last typed answer), with `allow_sending_without_reply: true`. When the member has no message in the
  conversation (it was opened from a card and answered by taps), the prompt is not a reply. Its `ForceReply`
  then targets nobody, and the member replies by hand.

Prompts that are not a `SendMessage` (a photo, a document) are sent as returned. A prompt that already sets
either field keeps its own value.

### Lifetime of a group's conversations

- **Closing.** A conversation's close no longer ends a group's chat stream, as it does in a private chat. Ending
  it would cancel the chat's group and drop updates of other members already queued behind it. A group's stream
  ends after `chat-idle-ttl` of silence in the whole chat, as an idle private chat's does. Cost: an active group
  holds a `max-concurrent-chats` slot until it goes quiet.
- **Expiry.** A member's open conversation with no update from that member for `chat-idle-ttl` is dropped. This
  is checked when the chat's next update is folded, so no timer is needed. An idle private chat already loses
  its conversation the same way, with its stream.
- **Failures.** In a group, a failed dispatch closes only that member's conversation. The error handlers answer
  it as they do today, and the chat's stream and the other members' conversations go on. A private chat behaves
  as today: the failure ends the chat's stream.

### Clean-up in a group

However a member's conversation ends, its prompts (`questionMessages`) are deleted, and nothing else:

- it completed;
- the member's new command replaced it;
- a guard denied it;
- its dispatch failed;
- it expired: at the chat's next update, or when the group's stream ends after `chat-idle-ttl` of silence.

In a shared chat, a prompt left behind is noise for everyone, and its buttons would only answer "out of date".
A delete that fails is logged and affects no other conversation. *(implementer's call)*

A private chat cleans up as today: only on completion.

Only the prompts are deleted. Members' own messages stay: a bot is usually no admin in a group, and deleting people's messages
in a shared chat is intrusive. Tapped messages that are not prompts (a shared card) are never deleted. A private
chat cleans up as today.

### Labels

A new key, `conversation.notYours`:

| Language | Text |
|----------|------|
| en | This question is for another member |
| uk | Це питання для іншого учасника |
| ru | Этот вопрос для другого участника |

Answer taps that are out of date reuse `action.stale`.

## Compatibility

- **Private chats:** no change.
- **Groups:** a behaviour change, in the CHANGELOG under Changed. Typed answers must be replies. The prompt's
  `ForceReply` makes this automatic, and in privacy mode nothing else ever arrived anyway. Group text not
  addressed to the bot no longer reaches the text handlers, the router or `/help`; with privacy mode off it used
  to trigger them.
- **`InboundUpdateBus` javadoc:** it says the handler ends a chat's stream once its conversation closes. That
  stays true for private chats only: a group's stream ends at a failure that is not a member's dispatch, or when
  the bus times it out. A bus already SHOULD time out idle streams. The javadoc says so.
- **Public API:** unchanged. No new properties. `CommandContext.getUser()` stays "the sender of the opening
  update", now always the member who acts. `InboundUpdateBus` and `ChatUpdateStream` keep their contract.
- **README:** "Group chats" is rewritten to cover:
  - per-member conversations;
  - privacy mode working, and answers as replies;
  - what the bot ignores;
  - the clean-up;
  - the limits: forum topics; anonymous admins, who all send as one `GroupAnonymousBot` user and so share one
    conversation; menus per chat; the close button open to anyone; one chat's updates handled one at a time.

## Left to the builder

- Where the per-member map lives: a new internal type in the handler's fold, or inside `ConversationState`.
- How the group's lifetime and failure rules plug into `handleUpdates`, i.e. its `takeUntil` and the error path.
  The error handlers are reached today only in `CommandsSessionBot.handleChat`.
- The clock for expiry. Tests must be able to control it.
- How a refused or stale tap's toast claims the tap's pending answer (`CallbackAnswers.Pending`).
- Whether the handler also ends an idle group stream itself, for an app's bus that never times streams out.
- Prompts that are ephemeral or callback-only (#80) get no `ForceReply` or reply target.
- Test fixtures for a supergroup with two members, and replies to a prompt.
