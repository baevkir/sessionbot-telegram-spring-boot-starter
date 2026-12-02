# Public escaping for Telegram HTML text

Date: 2026-12-02
Status: approved
Issue: #27 (milestone 0.3.0)
Target: 0.3.0-SNAPSHOT (additive; the internal class moves)

## Problem

Text interpolated into an `HTML` parse-mode message must escape `&`, `<` and `>`, and only those:
Telegram decodes no other named entity, so one a general HTML escaper emits (`&eacute;`,
`&middot;`) shows as literal text. The
starter has exactly this in `internal.TelegramHtml`, which carries no compatibility guarantee, so apps
copy it. family-iot has six copies (`Html.esc` / `Html.escape` in three bots, and private helpers in
three bot-admin presenters). Every copy turns `null` into `""`; the starter's returns `null`.

## Goal

A public `TelegramHtml.escape` an app can use instead of its own copy.

## Non-goals

- No escaping of `"` (`&quot;`): it matters only inside an attribute such as a link's `href`.
- No builder or formatting helpers for tags.

## Approaches

What `escape(null)` returns:

- **A. `""`, as every app copy does** (chosen). Safe to concatenate: `"<b>" + escape(name) + "</b>"`
  never shows the word `null`. A `null` and an empty text can no longer be told apart.
- **B. `null`, as the internal class does.** The same behaviour, but every caller that concatenates
  must guard `null` itself, or `null` reaches the message as text.

## Design

- `io.github.baevkir.sessionbot.TelegramHtml`, a final class with a private constructor and
  `public static String escape(String text)`: `&` → `&amp;`, `<` → `&lt;`, `>` → `&gt;`, everything
  else unchanged; `null` → `""`.
- `internal.TelegramHtml` is removed; `HelpCommand` and `CommandsDispatcher` use the public class. A
  `null` command description or parameter name now renders as empty text instead of `null`.
- README: a short "Text in HTML messages" subsection under "Sending from your own code".
- CHANGELOG 0.3.0, Added.

## Tests

The existing `TelegramHtmlTest` moves with the class: exactly `& < >` escaped; accents, Cyrillic and
quotes left alone; `null` becomes `""` (was: stays `null`).
