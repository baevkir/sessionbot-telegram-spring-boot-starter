# A refreshed conversation still cleans up after itself

Date: 2026-12-03
Status: approved (the owner took #42 as written; the shape of the fix is the implementer's call)
Issue: #42 (milestone 0.3.0)
Target: 0.3.0-SNAPSHOT

## Problem

A callback built with `CommandBuilder.refreshContext()` rebuilds the conversation from the opening
command: `TelegramUpdateHandler.fold` returns `ConversationState.forCommand(context.getCommandUpdate())
.addUpdate(update)`. The new state drops the old one's question messages and updates, which are exactly
what `DispatcherBotCommand` deletes when the command closes. So prompts and typed answers from before a
refresh stay in the chat (only the message the refresh button sat on is deleted).

## Fix

- `ConversationState.refresh(UpdateWrapper update)`: a fresh conversation from the opening command — its
  answers only, open again — that keeps this one's question messages and updates, then takes the refresh
  update as its latest. `getUpdates()` and `getQuestionMessages()` are read only by the close's cleanup,
  so keeping them changes nothing else; the latest update, pending answers, callback message and dynamic
  parameters all come from the refresh update, as before.
- `fold` uses it.

## Tests

- `ConversationState`: after `refresh`, the answers are the opening command's, the question messages and
  earlier updates are kept, and the refresh update is the current one.
- Through the update handler: a command asks (P1), gets a typed answer (T1), asks again (P2), is refreshed
  from a button on P2, asks (P3), gets a typed answer (T2), asks (P4) and is completed by a skip on P4 —
  at close P1, T1, P2, P3, T2 and P4 are all deleted.
