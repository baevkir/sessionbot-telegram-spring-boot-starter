# Release roadmap: 0.2.0 to 0.4.0

Date: 2026-12-01
Status: approved; tasks tracked as GitHub issues and milestones

## Why

Three goals for the next releases:

1. Move the general Telegram plumbing that family-iot, the first consuming app, copies between its bots
   into the starter, so the app can delete its copies.
2. Make the starter more useful to bots other than family-iot.
3. Show from the outside that the project is alive: tracked issues, milestones with dates, CI, and
   releases on a steady rhythm.

State on 2026-12-01: one release (0.1.0, 2026-09-28). Four features (`PhotoHandler`, `FileDownloader`,
`ReplyHandler`, `TextRouter`) sit unreleased on `master`, so family-iot's CI checks out and builds the
starter from `master`. The repository had no issues, milestones, CI, description or topics.

## Non-goals

- No domain rules in the starter (roles, families, who may do what): they belong in the app.
- No storage in the starter.
- No breaking changes: every new API is additive and opt-in.

## Approaches

- **A. Short themed releases (chosen).** Release what is done now, then one theme per minor release
  every 4–6 weeks. The first visible release ships within days, and family-iot stops building a
  snapshot.
- **B. One large 0.2.0 with everything.** Less release routine, but the gap after 0.1.0 grows to about
  four months, which works against goal 3.
- **C. A release after every merged feature.** The most releases, but each costs a tag, notes and a
  version bump in family-iot; it would need release automation first.

## Releases

### 0.2.0, due 2026-12-15 ([milestone](https://github.com/baevkir/sessionbot-telegram-spring-boot-starter/milestone/1))

Ships what is on `master` (`PhotoHandler`, `FileDownloader`, `ReplyHandler`, `TextRouter`), plus:

- #21 CI: build and test every pull request and `master`; status badge in the README.
- #22 Repository presentation: description, topics, issue templates, a README section
  "Releases & support" (release rhythm, supported Java and Spring Boot versions, where to report).
- #23 The release itself: dated CHANGELOG, tag `v0.2.0`, GitHub Release, JitPack build checked,
  `master` on `0.3.0-SNAPSHOT`.
- family-iot#156: depend on the `v0.2.0` release and drop the CI step that builds the starter.

### 0.3.0: messages, due 2027-01-26 ([milestone](https://github.com/baevkir/sessionbot-telegram-spring-boot-starter/milestone/2))

- #24 Reactive message sending: send and get the new message's id, send photos and albums, edit
  (fire-and-forget or waiting for the answer), delete one or many; bounded by a timeout, never errors.
  Today the starter has only the blocking `MessageExecutor` and the fire-and-forget
  `OutboundMessageBus`; family-iot keeps three diverging wrappers.
- #25 Ephemeral messages: a message that deletes itself after a TTL, optionally with a close button
  that deletes it at once and cancels the timer. The caption comes from `BotLabels`. Pending deletes
  are in memory, so a restart loses them; documented. Builds on #24.
- #26 `CommandContext` exposes the message whose button was tapped and the one the command was opened
  from, so a command can edit its card in place.
- #27 `TelegramHtml.escape` becomes public API.
- #28 A context without a token keeps `MessageExecutor` and `OutboundMessageBus`. Without a token the
  whole auto-configuration backs off, so app beans that inject them break the context; family-iot
  mocks them in 45 test classes.
- family-iot#157: replace the copies (3× `MessageSender`, `Popups` and `PopupCloseCommand`,
  `TappedMessage`, 3× `Html`) and the test mocks with the starter's API.

### 0.4.0: for other bots, due 2027-03-09 ([milestone](https://github.com/baevkir/sessionbot-telegram-spring-boot-starter/milestone/3))

- #29 A runnable example bot under `examples/`, not part of the published artifact.
- #30 Dependabot for Maven and GitHub Actions.

### Backlog

- #20 `@PrivateChatOnly`: a built-in guard that refuses a command outside a private chat. Open point:
  the default menu leaves out every guarded command, which may be wrong for this guard.
- #31 Maven Central publishing. Deliberately not scheduled: first see whether anyone besides
  family-iot uses the starter (outside issues or pull requests, stars, JitPack downloads, views). On
  2026-12-01 the repository had 2 views in 14 days and no stars; its clones come from family-iot's CI.

## Considered and left out

- **Live messages kept in sync across chats** (family-iot's `BoardRefresher`): needs a storage SPI and
  has one consumer. Revisit when a second consumer appears.
- **Resolving the sender against a user registry** (family-iot's `PropertiesAuthInterceptor`): domain
  rules that belong in the app. Its general part, private chats only, became #20.

## Process

- Each feature from 0.3.0 on gets its own design and plan when it is picked up; the issue text is a
  starting point, not the design.
- Tasks are issues in this repository with a milestone per release. family-iot follow-ups are issues
  in family-iot that link here.
- A release is a dated CHANGELOG section, a `vX.Y.Z` tag and a GitHub Release carrying that section.
