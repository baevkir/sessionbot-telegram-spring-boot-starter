# Date and time prompts as HTML; a blank token is no token

Date: 2026-12-03
Status: approved (the owner took #41 and #45 as written; `@ConditionalOnSessionBot` is the implementer's call)
Issues: #41, #45 (milestone 0.3.0)
Target: 0.3.0-SNAPSHOT

## #41: date and time prompts show HTML entities literally

`CommandsDispatcher` HTML-escapes a parameter's display name into `ParameterRequest.getText()`, and the
text and boolean renderers send it with `ParseMode.HTML`. `DateParameterRenderer` and
`TimeParameterRenderer` send it without a parse mode, so a parameter named `Q&A` is asked for as
`Q&amp;A`.

Fix: both send their prompt with `ParseMode.HTML`; `ParameterRequest`'s `text` says it is HTML-escaped
for that parse mode, so a custom renderer neither escapes it again nor sends it as plain text.

## #45: an empty token counts as set

`@ConditionalOnProperty` matches an empty value, so `token: ${SESSIONBOT_TELEGRAM_TOKEN:}` without the
variable selects `SessionBotAutoConfiguration`: the bot long-polls Telegram with an empty token in an
error loop, and the offline beans never apply.

Fix:
- One condition decides whether the bot starts: `sessionbot.telegram.token` and `bot-username` both
  have text and neither is `false` (as `@ConditionalOnProperty` already treats `false`).
- It is a public annotation, `@ConditionalOnSessionBot` in `io.github.baevkir.sessionbot.autoconfigure`
  (implementer's call): the online auto-configuration uses it, the offline one its negation, and an
  application uses it for code that runs only with the bot. The README now recommends it instead of an
  `@ConditionalOnProperty` that would disagree about blank values.
- An application with a blank token gets an offline context with its warning instead of a bot that
  cannot work (CHANGELOG, Changed).

## Tests

- Date and time prompts are sent with `ParseMode.HTML`, their text as the request carried it.
- A blank token, a blank bot username and `false` give the offline beans and no `CommandsSessionBot`.
- A bean behind `@ConditionalOnSessionBot` exists with both properties set and not with a blank token.
