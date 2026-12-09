# Reddit feature briefs

One short brief per row of the ranked backlog in [feature-catalog.md](feature-catalog.md), in rank order. Each brief covers what the user gets, the first slice to build, what the app and Morphe already do, the reference facts worth keeping, and the open questions. A brief is the input to the `reddit-feature-spec` skill. Once a spec exists, the spec is the source of truth, so the brief only links it.

Read only the section you need (`grep -n "^## " docs/apps/reddit/feature-briefs.md`). Facts come from Reddit Tweaks (a behaviour reference, [ADR 0003](../../decisions/0003-reddit-tweaks-is-a-behaviour-reference.md)) and from the app's resource names. Everything marked *confirm* is unverified on a device.

## C1 Chat search

**What:** search every message in every chat, newest first. Results show the matches highlighted, and tapping one opens the chat at that message. The app has no message search at all: its only search strings belong to New Chat's username search.

- **First slice:** [spec](../../specs/reddit-chat-search-spec.md). A search screen grown from the conversation header, over loaded messages, with avatar rows, day headings, a Members tab in groups, and jump to the message (ADR 0005 stage A, branch `poc/reddit-chat-search`).
- **Then:**
  - Search across rooms over the SDK cache, with People, Messages and All tabs.
  - Filters: `from:` with a sender picker, `has:link|image|gif|video|audio|file`, and `after:` / `before:` with a Material date picker and quick ranges.
  - An applied-filter row, recent searches, and phrase, `OR`, `NOT` and grouping.
- **Last:** opt-in backfill of older history into a per-account index that tracks how much history it covers (stage C).
- **Defaults:** on once the patch is applied. Searches only what is stored on the device, separately per account, and lets the user delete it.
- **Open:** [ADR 0005](../../decisions/0005-reddit-chat-search-history-source.md) (history source), and `T-007` (bring the POC onto the docs system).

## K1 New-comment tracking

**What:** when you reopen a thread, comments posted since your last visit stand out. Feed cards you have opened show `+N new`. It turns busy threads you follow from a re-read into a quick catch-up.

- **First slice:**
  - Record a visit each time a thread is actually shown, per account and post.
  - Highlight comments newer than the previous visit.
  - Show `+N new` on feed cards: the current comment count minus the count at the last visit. Nothing shows for posts never opened, or when nothing changed.
- **Then:**
  - Previous/next new comment buttons.
  - A cutoff picker: any of the last 15 visits (5 by default), a time window, or Mark all as read.
  - `+N new` on collapsed replies.
  - Visited posts in feeds shown accented, dimmed, both or neither.
- **Later:** a New-only filter that expands "more comments" in batches of up to 5 and stops at the first new comment.
- **Reference facts:** no network requests. Your own replies count as seen but don't move the visit time. The reference keeps visits for up to 2,000 posts per account, for a retention period the user picks.
- **App and Morphe:** the app has a Premium-only "Highlight new comments" (`premium_bundle_highlight_new_comments_*`). We build our own local version, and never unlock the Premium perk. Morphe has nothing.
- **Open:** *confirm* the comment-row and feed-card hook points. Reuses the S2 store.

## F1 Muting rules

**What:** hide posts and comments you never want to see. It is lighter than blocking: muted users can still message you and see your content. It can be temporary, for example for spoiler season or a drama week.

- **First slice:** one rule store with:
  - User rules (exact username).
  - Domain rules (including `self.<community>`).
  - Keyword rules that match comments as well as posts, by whole word (default) or "contains".
  - An "unless" exception per keyword or flair rule.
  - Expiry: permanent, 24 h, 7 days or 30 days. Expired rules are pruned on load.
  - A rule manager screen in settings.
- **Then:**
  - Quick mute from the post menu (user, domain, flair), with an Undo snackbar.
  - Muted comments collapsed to one line, with their replies.
  - A "N muted · Show" peek, plus a banner when you open a muted post directly.
- **Later:** scoped community mutes and a "never mute in" list, safe regex (as Morphe already offers), and RES rule import (S3).
- **Reference limits:** 500 rules, patterns up to 200 characters, and scanning stops after about 12,000 characters. When muting is off, nothing is scanned.
- **App and Morphe:**
  - The app has Mute community and Block user.
  - Morphe `Keyword filters` (case-insensitive regex on post titles and bodies, never comments) and `Flair filters`.
  - We add only what is missing. Both filters may run together, and a post is hidden if either matches.
- **Open:** whether flair rules add value over Morphe's flair filter (mainly expiry and exceptions). Where the manager lives (S1).

## P5 Search your saved and lists

**What:** search inside your Saved, Upvoted, Downvoted, Hidden and History lists. Reddit has never offered saved search, so people scroll forever to find the post they saved months ago.

- **First slice:** a search action on the Saved screen. It fetches the user's saved listing page by page and matches title, body, community and author on the device, with results in the app's own post list. Paging stops at the end of the listing.
- **Then:** the same for Upvoted, Downvoted, Hidden and History (History uses P3's store when present), plus community and post-type filters.
- **Protocol:** `/user/<name>/saved` (and `/upvoted`, `/downvoted`, `/hidden`) return about 100 items per page with an `after` cursor. Upvoted, Downvoted and Hidden are visible only to their owner. Reddit returns at most about 1,000 items per listing.
- **App and Morphe:** the app has the lists but no way to search them. Morphe has nothing.
- **Open:** *confirm* the entry point (the list screen's app bar), and whether the app's own fetch can be reused instead of a separate request.

## P1 Restore deleted content

**What:** where a thread says "Comment deleted by user" or "removed by moderators", show what it said and who wrote it, marked as restored. On posts deleted to title-only, show the body, the media and the author. Old threads make sense again.

- **First slice:** comments in threads. Off until turned on, and it sends nothing until enabled.
  - Look up deleted and removed comments by exact ID, in batches of up to 100.
  - Replace the text when the archive has it, or keep the app's own notice when it doesn't.
  - Votes and Reply are left alone.
- **Then:** post bodies and authors, on the post page and on feed cards.
- **Won't do:** archived profiles of deleted or suspended accounts, and banned or private communities (P8).
- **Service:** Arctic Shift (`arctic-shift.photon-reddit.com`), a public REST API for lookups by ID. The archive receives IDs only, plus usernames for author lookups.
- **Risks:** it shows content its author chose to delete, which raises privacy and GDPR-erasure concerns. Consider never restoring content Reddit itself removed (rather than moderators).
- **Open:** an ADR on the external service, privacy and what to exclude, required before the spec. *Confirm* the comment-row hook.

## P2 Removal detection

**What:** a Removed list on your profile shows which of your posts and comments were silently removed, and by whom where it can tell: Reddit, Reddit's filters, automatic or moderators. Many people never learn that the spam filter or AutoModerator ate their comment.

- **First slice:** a periodic check of recent posts and comments that compares your signed-in view with the public, signed-out view. It reports only positive evidence. Results appear in a Removed list and as a badge on your own cards.
- **Then:** removal notifications (one per run, off by default), older-history sweeps, and search in the Removed list.
- **Reference pacing:**
  - Recent pages at most every 15 minutes, with follow-up checks about 2 and 60 minutes after you post.
  - At most 40 requests per hour per account.
  - On 403 or 429, back off from 30 minutes up to 4 hours.
  - Results stay fresh for 1 h on items up to 7 days old, 7 days up to 90 days old, and 30 days after that.
- **Optional:** an archive check can classify AutoModerator removals, for example removed within 25 s of posting. This depends on P1's service ADR.
- **App and Morphe:** the app shows some moderator-removal notices and labels (`comment_removed_by_category_*`), but has no account-wide list and no shadow-removal detection.
- **Open:** an ADR covering background work, the signed-out request path (S4) and the battery and traffic budget.

## P4 Reverse image search

**What:** a "Search image" item in the media menu. It opens the image in a reverse image search engine, to find a source, check for a repost or identify something. It is the cheapest high-value feature in the catalog.

- **First slice:** a menu entry on image posts and gallery slides opens a chooser with Google Lens, Bing, Yandex and TinEye. The chosen engine opens in a Custom Tab with the image's public URL. Nothing is sent until you pick an engine.
- **Later:** optional engines (SauceNAO, trace.moe, Copyseeker, ascii2d, IQDB, ImgOps, FotoForensics) and a per-engine on/off setting.
- **URL shapes (the image URL URL-encoded):**
  - `lens.google.com/uploadbyurl?url=`
  - `bing.com/images/search?view=detailv2&iss=sbi&form=SBIVSP&sbisrc=UrlPaste&q=imgurl:`
  - `yandex.com/images/search?rpt=imageview&url=`
  - `tineye.com/search?url=`
- **Image URLs:** HTTPS only, with the query stripped, preferring the `i.redd.it` original.
- **App and Morphe:** neither has it.
- **Open:** *confirm* the media-menu hook (the post overflow menu or the full-screen viewer menu).

## C3 Chat details

Spec: [reddit-chat-details-spec.md](../../specs/reddit-chat-details-spec.md) (proposed). Open: in-place mute (to confirm), and how the profile screen is opened.

## V1 Video and sound control

**What:** videos behave the way you want, without fighting Reddit's defaults every time.

- **Candidates, best first:**
  - **Volume memory:** keep the last volume and mute choice across videos. Never unmute on its own, and never leave a video unmuted at volume 0.
  - **Sound when opening a post directly:** muted, with sound, or paused.
  - **Hold for 2×:** press and hold the right 40% of the player (about 350 ms) to play at 2× while held, with a "2×" pill.
  - **Tap action:** Reddit's default, play inline, open the post, or full screen.
  - **Loop policy:** default, always, never, or only videos under 30 s (GIFs excluded).
  - **Keep playing when opening the post:** carry the playback position from the feed into the post.
- **Defaults:** every option starts at "Reddit's behaviour".
- **App and Morphe:** the app has autoplay modes and a speed menu. Morphe has speed, quality and PiP. None of these gestures or sound rules exist.
- **Open:** split into separate small specs once the player hook is mapped. *Confirm* whether the app already remembers volume.

## P3 Extended viewed history

**What:** History keeps every post you actually opened, not just Reddit's last ~10 or so, and can include NSFW posts, which Reddit leaves out.

- **First slice:** record each post opened in full (never feed cards), per account. Show the records after the app's own History items, newest first, keeping the newest visit of each post. Limit: 100, 500, 1,000, 5,000 or unlimited.
- **Then:** an NSFW option (off by default), and filters by date, type and community.
- **Reference facts:** Reddit serves `/user/<you>/history/` with about 10 posts and no continuation. Setting the limit back to Reddit's default deletes the records.
- **App and Morphe:** the app has a capped History tab. Morphe only hides the Recently Visited shelf.
- **Open:** *confirm* whether the native History screen can take injected rows or needs its own list. Shares the S2 store with K1.

## A2 Bulk redaction

**What:** overwrite or delete your old posts and comments in bulk, by filters, with a preview of exactly what will change. People pay for tools that do this.

- **First slice:**
  - Filters: type, older than N days, communities to include or exclude, and a minimum score to keep.
  - A mandatory preview, then a typed confirmation such as "delete 214".
  - Writes go oldest first, one every 1.1 s, and stop after 3 failures.
  - A JSON backup is offered before running, and a report follows.
- **Then:** overwrite before deleting (the reference default), keyword filters, a keep-list, and reaching past the 1,000-item listing cap by combining sorts.
- **Risks:** destructive and irreversible, and bursts can trip spam heuristics. It never runs automatically. Long runs need a foreground service with visible progress.
- **App and Morphe:** the app deletes one item at a time. Morphe has nothing.
- **Open:** an ADR on safeguards and on edits and deletes through the app's own client.

## P6 Advanced search syntax

**What:** use `r/name`, `u/name`, `site:`, `flair:`, `"phrases"`, `OR`, `NOT` and `-word` in Reddit's search, with tips on what works.

- **First slice:** rewrite the outgoing query into Reddit's own server-side syntax. For example, `r/x` becomes a restricted community search and `u/x` becomes `author:x`. An invalid query shows a message.
- **Later:** filter results locally for fields the server can't handle, and add a search tips sheet.
- **Reference rules:** only uppercase `AND`, `OR` and `NOT` are operators. `NOT` binds tightest, then `OR`, then `AND`. A field a search box can't use is an error, never silently ignored.
- **Open:** local filtering of the app's server-driven result list is invasive. Ship the rewrite first and measure.

## K2 Comment navigation gaps

**What:** small comforts in long threads.

- **Back to top:** a button.
- **Jump buttons:** to the previous top-level comment and to the next sibling reply. The app's "Comment jump button" setting goes forward only, as far as its resources show.
- **Your own comments:** highlight them.
- **Reference facts:** all off by default. Jump buttons can sit on the left or right.
- **Open:** *confirm* what the app's jump button already does before speccing.

## F4 Stop auto-translation

**What:** posts always show in their original language. The app has `auto_translate_label` and "Show original". *Confirm* whether turning the toggle off fully stops auto-translation, including titles in feeds and search. If it does, mark this row covered by the app. If not, the patch makes "off" stick.

## F2 Feed filter gaps

**What:**

- Choose several post types at once.
- Use the filter in communities and custom feeds as well as Home and Popular.
- Filter profiles by date and community.

**Reference fact:** when a filter hides everything on a page, pagination pauses after two empty pages and offers "Load more", so the feed doesn't spin forever.

**Open:** small gains over Morphe's `Content type filter`. Revisit after F1.

## A3 Raffles

**What:** draw random winners from a post's commenters, with eligibility rules, and optionally message the winners. Niche (giveaway hosts). Park it unless someone asks.
