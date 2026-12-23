# 0021. Ask PullPush when Arctic Shift cannot help, and say so when neither answers

- **Status:** `accepted`
- **Date:** `2026-12-23`
- **Scope:** `reddit`
- **Summary:** Add PullPush as an opt-in second archive asked only when Arctic Shift is silent or lacks the item. Explain an outage in Reddit's own error states where a page depends on an archive.
- **Related:** [ADR 0019](0019-reddit-archive-recovery-in-native-screens.md), [Restore Deleted Content](../specs/reddit-restore-deleted/README.md), [sources](../specs/reddit-restore-deleted/sources.md#archives)

## Context

On 2026-12-24 Arctic Shift answered every request with HTTP 500. Banned communities, deleted accounts and deleted posts then showed Reddit's dead ends or an empty page, with no hint of the cause. ADR 0019 allows one archive only. PullPush holds similar data under another operator, but it did not answer either that day, so its replies are known only from other clients' code.

## Options

### A. Only explain the outage

**Pros:** no new third party. **Cons:** one volunteer service stays a single point of failure.

### B. Ask both archives every time and merge

**Pros:** the most complete result. **Cons:** twice the requests, names and ids always go to two parties, and merged pages break the rule that a full page means more follows.

### C. Ask the second only when the first cannot help

**Pros:** no extra request on ordinary pages, and one page always has one source. **Cons:** a page the first archive fills may lack rows only the second has.

## Decision

Option C, with a notice.

- **Sources.** `ArchiveSource` owns an archive's addresses, parameters, timeout, spacing, pauses and rate limit. `Archive` picks the source. Arctic Shift is always first. PullPush is asked when Arctic Shift fails or is paused, or when it answered without the ids, with an empty page or with an empty thread.
- **Consent.** PullPush has its own switch, off by default, that works only while the archive switch is on. It gets the same data as in ADR 0019: ids, a username or a community name, and times. The text promises no result.
- **Missing is not unavailable.** "Nobody has it" is remembered only when every allowed source answered. Changing the switch reopens it.
- **Pages.** A page comes from one source. A full page gives up its last second, and the next page starts there, so a change of source neither repeats nor skips a row.
- **Time.** PullPush gets 4 s, pauses for a minute after one failure and at most 14 requests a minute.
- **Notice.** Where the page has nothing without an archive, Reddit's own error state carries our text, Try again and, while the switch is off, Also use PullPush. Rows on screen get one line at most. Lists from Reddit show nothing.

## Consequences

- PullPush is unproven against the live service. It stays off by default until a real reply has been compared with the parser.
- PullPush keeps no community records, so a banned community's icon and description still need Arctic Shift.
- A third archive is one more `ArchiveSource`.

## Revisit when

PullPush first answers, either archive changes its format or closes, or users report rows that only the second archive has.
