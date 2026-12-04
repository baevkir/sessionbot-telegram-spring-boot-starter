# Text Components Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Message text composed from small components (`Text`) instead of `StringBuilder` and hand escaping, rendered to Telegram HTML, with labels from the app's bundles.

**Architecture:** One public sealed interface `io.github.baevkir.sessionbot.text.Text` whose static factories are the whole API; its node types are package-private records, so equality is structural. A label node `t(key, args)` stays unresolved until `Text.resolve(messages)` replaces it; `BotLabels` supplies the messages in the viewer's locale.

**Tech Stack:** Java 25, Spring `MessageSource`, JUnit 5, AssertJ.

**Spec:** `docs/superpowers/specs/2026-12-04-screens-design.md` — Part 1 only.

## Global Constraints

- Additive: no existing public API changes; `BotLabels` gains two methods. No new dependencies.
- Escaping by construction: a `String` part is always escaped (`&`, `<`, `>`); only `trusted(html)` and a label's pattern are kept unescaped.
- Telegram HTML only: `b`, `i`, `u`, `s`, `tg-spoiler`, `code`, `pre`, `blockquote`, `a`; the named entities Telegram decodes are `&lt; &gt; &amp; &quot;`.
- Owner's Java rules: members public-first, nested types last; no one-letter identifiers (lambda parameters included); short javadoc; `getFirst()`/`getLast()`.
- Run Maven with `clean`. Commits carry no AI attribution; never stage `target/`, `.idea/`, `.DS_Store`.

## Review Focus

- A `String` part that already holds an entity (`"&amp;"`) is escaped again (`&amp;amp;`), as `TelegramHtml.escape` does — Task 1 test `anEntityInAStringIsEscapedAgain`.
- An emoji counts as two characters in `length()`, as Telegram counts UTF-16 units — Task 1 test `lengthCountsUtf16Units`.
- `each` over a `null` collection renders nothing instead of failing — Task 1 test `eachOverNullIsEmpty`.
- A label nested deep (inside `each` inside `lines`) still makes `html()` fail until resolved — Task 2 test `aNestedLabelMustBeResolvedToo`.
- A `null` label argument renders as empty text, not `"null"` — Task 2 test `aNullLabelArgumentIsEmpty`.

---

### Task 1: `Text` components

**Files:**
- Create: `src/main/java/io/github/baevkir/sessionbot/text/Text.java` (the public interface and its factories), package-private node records in the same package (the implementer picks the file layout)
- Test: `src/test/java/io/github/baevkir/sessionbot/text/TextTest.java`
- Docs: `README.md` (a `### Composing text` section after `### Text in HTML messages`), `CHANGELOG.md` (0.4.0, Added)

**Interfaces:**
- Produces, all `public static` on `Text` unless noted:
  - `Text of(Object... parts)`, `Text line(Object... parts)` — concatenation (the two are the same; `line` reads better inside `lines`)
  - `Text lines(Object... parts)` — joined with `"\n"`; `Text paragraphs(Object... parts)` — joined with `"\n\n"`. A part that renders empty leaves no empty line.
  - `Text when(boolean condition, Supplier<?> part)` — the supplier is called only when `condition` is true
  - `<T> Text each(Iterable<T> items, Function<? super T, ?> part)` — the parts joined as `lines`; a `null` iterable is empty
  - `Text bold / italic / underline / strikethrough / spoiler / blockquote(Object... parts)` → `<b> <i> <u> <s> <tg-spoiler> <blockquote>`
  - `Text code(String value)`, `Text pre(String value)`, `Text pre(String value, String language)` → `<code>`, `<pre>`, `<pre><code class="language-…">`. Plain strings only: Telegram lets nothing nest inside them.
  - `Text link(Object label, String url)` → `<a href="…">`; `Text mention(Object label, long userId)` → `<a href="tg://user?id=…">`. The URL is escaped for an attribute: `& < >` and `"` (`&quot;`).
  - `Text trusted(String html)` — kept as is
  - instance: `String html()`, `int length()`
- Parts: a `String` (any `CharSequence`) is escaped text; a `Text` is kept; `null` is skipped; any other value renders as `String.valueOf` and is escaped.
- `length()`: the visible text's `String.length()` (UTF-16 units). For `trusted` HTML, tags are removed and the entities decoded (`&lt; &gt; &amp; &quot;`, numeric `&#…;` and `&#x…;`) before counting.

- [ ] **Step 1: Write the failing tests** in `TextTest` (static-import `Text.*`):

```java
assertThat(of("a < b & c > d").html()).isEqualTo("a &lt; b &amp; c &gt; d");             // aStringIsEscaped
assertThat(of("&amp;").html()).isEqualTo("&amp;amp;");                                   // anEntityInAStringIsEscapedAgain
assertThat(of("a", null, "b").html()).isEqualTo("ab");                                   // aNullPartIsSkipped
assertThat(of("n=", 42, " ", Thread.State.NEW).html()).isEqualTo("n=42 NEW");            // anyOtherValueIsItsString
assertThat(bold("a ", italic("b")).html()).isEqualTo("<b>a <i>b</i></b>");               // formattingNests
assertThat(of(underline("u"), strikethrough("s"), spoiler("p"), blockquote("q")).html())
    .isEqualTo("<u>u</u><s>s</s><tg-spoiler>p</tg-spoiler><blockquote>q</blockquote>");  // everyTag
assertThat(code("x<y").html()).isEqualTo("<code>x&lt;y</code>");                         // codeAndPre
assertThat(pre("x").html()).isEqualTo("<pre>x</pre>");
assertThat(pre("x", "java").html()).isEqualTo("<pre><code class=\"language-java\">x</code></pre>");
assertThat(link("Site & co", "https://e.com/?a=1&b=\"2\"").html())
    .isEqualTo("<a href=\"https://e.com/?a=1&amp;b=&quot;2&quot;\">Site &amp; co</a>");    // linkEscapesItsUrl
assertThat(mention("Kyrylo", 42L).html()).isEqualTo("<a href=\"tg://user?id=42\">Kyrylo</a>"); // mention
assertThat(lines("a", null, "", when(false, () -> "x"), each(List.of(), item -> item), "b").html())
    .isEqualTo("a\nb");                                                                   // anEmptyPartLeavesNoEmptyLine
assertThat(paragraphs("a", null, "b").html()).isEqualTo("a\n\nb");                       // paragraphs
assertThat(each(List.of("x", "y"), item -> line("• ", item)).html()).isEqualTo("• x\n• y"); // eachIsLines
assertThat(each(null, item -> item).html()).isEmpty();                                   // eachOverNullIsEmpty
assertThat(when(true, () -> bold("x")).html()).isEqualTo("<b>x</b>");                    // whenTrue
// whenFalseDoesNotCallTheSupplier: the supplier throws; when(false, supplier).html() is ""
assertThat(trusted("<b>ok</b>").html()).isEqualTo("<b>ok</b>");                          // trustedIsKept
assertThat(of("a < b").length()).isEqualTo(5);                                           // lengthIsVisibleText
assertThat(lines(bold("ab"), "c").length()).isEqualTo(4);
assertThat(trusted("a&lt;b&#128512;").length()).isEqualTo(5);                            // lengthOfTrustedHtml
assertThat(of("😀").length()).isEqualTo(2);                                               // lengthCountsUtf16Units
assertThat(of("a", bold("b"))).isEqualTo(of("a", bold("b")));                            // equalityIsStructural
assertThat(of().html()).isEmpty();
```

- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest=TextTest` — Expected: FAIL (compilation: `Text` does not exist).
- [ ] **Step 3: Implement** `Text` and its nodes; javadoc on `Text` says a string is always text, and on `trusted` that it is for HTML the app vouches for (migrating existing presenters).
- [ ] **Step 4: Run** `mvn -B -q clean test` — Expected: PASS.
- [ ] **Step 5: Docs.** README `### Composing text`: the `familyCard` example from the spec (without `t`, which Task 2 adds), the parts rule, `code`/`pre` take plain strings, `trusted`. CHANGELOG 0.4.0 Added: **`Text`** — message text composed from components, escaped by construction (#56).
- [ ] **Step 6: Commit** `feat: Text, message text composed from components (#56)`.

### Task 2: Labels in text

**Files:**
- Modify: `src/main/java/io/github/baevkir/sessionbot/text/Text.java` (and its nodes), `src/main/java/io/github/baevkir/sessionbot/i18n/BotLabels.java`
- Create: `src/test/resources/test-consumer-labels_uk.properties`; modify `src/test/resources/test-consumer-labels.properties`
- Test: `TextTest`, `src/test/java/io/github/baevkir/sessionbot/i18n/BotLabelsTest.java`
- Docs: README `### Composing text`, CHANGELOG entry

**Interfaces:**
- Consumes: Task 1's `Text`.
- Produces:
  - `static Text t(String key, Object... args)` on `Text`
  - `Text resolve(BiFunction<String, Object[], String> messages)` on `Text`: every label becomes `trusted(messages.apply(key, arguments))`; the rest is unchanged. Arguments are prepared first: a `CharSequence` escaped; a `Text` resolved the same way and rendered to its HTML; a `Number` or `java.util.Date` passed as is (so the pattern's `{0,number}` formats it); `null` → `""`; anything else `String.valueOf` and escaped.
  - `html()` and `length()` on a text that still holds a label throw `IllegalStateException` whose message names the key and says to render it with `BotLabels.html(text, user)`.
  - `BotLabels.resolve(Text text, User user)` → `Text`: `text.resolve((key, arguments) -> messages.getMessage(key, arguments, locale))` with the locale from `LocaleProvider.getLocale(user)` (`null`: the bot-wide one). An unknown key throws `NoSuchMessageException`.
  - `BotLabels.html(Text text, User user)` → `String`: `resolve(text, user).html()`.

- [ ] **Step 1: Write the failing tests**
  - `TextTest.aLabelMustBeResolvedBeforeRendering`: `t("family.card").html()` and `.length()` throw `IllegalStateException` with a message containing `family.card`.
  - `TextTest.aNestedLabelMustBeResolvedToo`: `lines(each(List.of(1), item -> t("k"))).html()` throws `IllegalStateException`.
  - `TextTest.resolvePreparesTheArguments`: with a function that records its arguments and returns `"<b>ok</b>"`, `of("» ", t("greet", "<Ann>", 3, bold("x"), null)).resolve(function).html()` is `"» <b>ok</b>"`, and the recorded arguments are `["&lt;Ann&gt;", 3 (an Integer), "<b>x</b>", ""]`.
  - `TextTest.aNullLabelArgumentIsEmpty` (covered by the last argument above; keep it as its own test with a single `null`).
  - `TextTest.aLabelInsideAnArgumentIsResolvedFirst`: `t("outer", t("inner"))` with `inner → "<i>in</i>"` and `outer → "o:" + arguments[0]` renders `"o:<i>in</i>"`.
  - `BotLabelsTest.htmlResolvesLabelsInTheViewersLocale`: bundle lines `consumer.card=<b>{0}</b> · members: {1}` (default) and `consumer.card=<b>{0}</b> · учасників: {1}` (`_uk`); `labels(Locale.ENGLISH).html(of(t("consumer.card", "A&B", 3)), null)` is `"<b>A&amp;B</b> · members: 3"`, and `labels(Locale.forLanguageTag("uk"))…` ends with `"учасників: 3"`.
  - `BotLabelsTest.anUnknownLabelFails`: `labels(Locale.ENGLISH).html(t("consumer.missing"), null)` throws `NoSuchMessageException`.
- [ ] **Step 2: Run** `mvn -B -q clean test -Dtest='TextTest,BotLabelsTest'` — Expected: FAIL (compilation: `t`, `resolve`, `html`).
- [ ] **Step 3: Implement** the label node, `resolve`, the unresolved-label check, and the two `BotLabels` methods.
- [ ] **Step 4: Run** `mvn -B -q clean test` — Expected: PASS.
- [ ] **Step 5: Docs.** README: `t(key, args)` in the example and a short paragraph (a pattern is trusted HTML from the app's bundle, its arguments are escaped, render with `BotLabels.html(text, user)`; `html()` alone fails on a label). CHANGELOG: extend the `Text` entry with labels.
- [ ] **Step 6: Commit** `feat: labels in Text, rendered through BotLabels (#56)`.
