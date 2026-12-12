# Reddit — Restore Deleted Content

- **Status:** `brief`
- **Updated:** `2026-12-09`
- **App:** `com.reddit.frontpage`
- **Summary:** Opt-in lookup of deleted or moderator-removed comments and posts via a public archive, clearly marked as restored.
- **Reference:** Reddit Tweaks P1 Restore deleted content
- **Patch(es):** not started
- **Compatibility:** not pinned yet

## Brief

- **First slice:** Opt-in (off by default, zero network calls until enabled) lookup of deleted/removed comments in threads by exact ID in batches of up to 100 via Arctic Shift (`arctic-shift.photon-reddit.com`), keeping native notices when missing and leaving votes/reply untouched.
- **Then:** Post bodies, media, and authors on post pages and feed cards.
- **Won't do:** Deleted/suspended user profile archives or banned/private communities (P8).
- **Risks & open:** Requires an accepted ADR covering the external service, privacy/GDPR-erasure concerns (e.g. excluding admin-removed content), and comment-row hook confirmation before speccing.
