# Reddit — Search Saved & Lists

- **Status:** `brief`
- **Updated:** `2026-12-09`
- **App:** `com.reddit.frontpage`
- **Summary:** Search inside your Saved, Upvoted, Downvoted, Hidden, and History lists on-device, starting with Saved.
- **Reference:** Reddit Tweaks P5 Search your saved and lists
- **Patch(es):** not started
- **Compatibility:** not pinned yet

## Brief

- **First slice:** Search action on the Saved screen that pages through `/user/<name>/saved` (~100 items/page with `after` cursor, ~1,000 item Reddit cap) and matches title, body, community, and author on-device inside Reddit's own post list.
- **Then:** Extend to Upvoted, Downvoted, Hidden (owner-only listings), and History (using P3's store when present), plus community and post-type filters.
- **App & Morphe:** Reddit has these lists with no search; Morphe has nothing.
- **Open:** Confirm list screen app-bar entry point and whether Reddit's existing paging client can be reused directly.
