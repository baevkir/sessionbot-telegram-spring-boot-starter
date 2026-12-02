# Public TelegramHtml — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `io.github.baevkir.sessionbot.TelegramHtml.escape` is public API, and `escape(null)` returns `""`.

**Architecture:** Move `internal.TelegramHtml` (and its test) to the root package, change the `null` case, point the two internal callers at it.

**Tech Stack:** Java 25, JUnit 5, AssertJ.

**Spec:** `docs/superpowers/specs/2026-12-02-public-telegram-html-design.md`

## Global Constraints

- Escape exactly `&` → `&amp;`, `<` → `&lt;`, `>` → `&gt;`, `&` first; nothing else changes. `null` → `""`.
- Javadoc short. Owner's Java rules: no one-letter identifiers; members public-first.
- Run Maven with `clean` (`mvn -B -q clean test ...`).
- Commits carry no AI attribution trailer; never stage `target/`, `.idea/`, `.DS_Store`.

## Review Focus

- Text already containing an entity (`&amp;`) is escaped again (`&amp;amp;`): the input is plain text, never HTML.
- A `null` command description or parameter display name: `/help` and the missing-parameter prompt show empty text, not `null`.
- No other class in `src/main` or `src/test` still refers to `internal.TelegramHtml`.

---

### Task 1: `TelegramHtml` in the root package

**Files:**
- Move: `src/main/java/io/github/baevkir/sessionbot/internal/TelegramHtml.java` → `src/main/java/io/github/baevkir/sessionbot/TelegramHtml.java`
- Move: `src/test/java/io/github/baevkir/sessionbot/internal/TelegramHtmlTest.java` → `src/test/java/io/github/baevkir/sessionbot/TelegramHtmlTest.java`
- Modify: `src/main/java/io/github/baevkir/sessionbot/internal/HelpCommand.java`, `src/main/java/io/github/baevkir/sessionbot/internal/CommandsDispatcher.java` (import the public class)
- Modify: `README.md` (new subsection at the end of "Sending from your own code", before "### Messages that delete themselves"), `CHANGELOG.md` (0.3.0 → Added)

**Interfaces:**
- Produces: `public final class io.github.baevkir.sessionbot.TelegramHtml { public static String escape(String text); }`

- [ ] **Step 1: Move the class and its test, as is**

`git mv` both files, fix their `package` lines, add `import io.github.baevkir.sessionbot.TelegramHtml;` to `HelpCommand` and `CommandsDispatcher`.

- [ ] **Step 2: Change the null test**

Replace `nullStaysNull` with:

```java
@Test
void nullBecomesEmpty() {
    assertThat(TelegramHtml.escape(null)).isEmpty();
}
```

- [ ] **Step 3: Run it to see it fail**

Run: `mvn -B -q clean test -Dtest=TelegramHtmlTest`
Expected: FAIL in `nullBecomesEmpty` only (actual `null`); the other two pass.

- [ ] **Step 4: Return `""` for `null`**

Method javadoc: `/** Escapes {@code & < >}; {@code null} becomes an empty string, so the result is safe to concatenate. */`

- [ ] **Step 5: Run it**

Run: `mvn -B -q clean test -Dtest=TelegramHtmlTest`
Expected: PASS.

- [ ] **Step 6: Docs**

README subsection:

````markdown
### Text in HTML messages

Escape text interpolated into a message sent with `ParseMode.HTML` with `TelegramHtml.escape`. It
escapes `&`, `<` and `>`, and only those, since Telegram rejects the other named entities a general
HTML escaper emits; `null` becomes an empty string.

```java
SendMessage.builder().chatId(chatId).parseMode(ParseMode.HTML)
        .text("<b>" + TelegramHtml.escape(item.name()) + "</b>").build();
```
````

CHANGELOG 0.3.0 → Added, last bullet: **`TelegramHtml.escape`.** Escapes `&`, `<` and `>` in text
interpolated into an HTML parse-mode message, and only those: Telegram rejects the other named entities a
general HTML escaper emits. `null` becomes `""`. It was internal (`…internal.TelegramHtml`, where `null`
stayed `null`).

- [ ] **Step 7: Full suite and commit**

Run: `grep -rn "internal.TelegramHtml" src` → no output. Then `mvn -B -q clean test`.
Expected: PASS, 437 tests, 0 failures (the test count does not change).

```bash
git add -A src/main/java/io/github/baevkir/sessionbot src/test/java/io/github/baevkir/sessionbot README.md CHANGELOG.md
git commit -m "feat: TelegramHtml.escape is public API; null becomes an empty string"
```
