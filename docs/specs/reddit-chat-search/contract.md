# Reddit — Chat Search interaction contract

- **Parent:** [Chat Search](README.md)
- **Updated:** `2026-12-15`
- **Verified:** `2026.49.0`
- **Summary:** What each action on the search screens must do to the screen, its state and its timing. Written before code, walked on the phone in table order.

This contract follows the [interaction-contract skill](../../../.agents/skills/interaction-contract/SKILL.md) ([ADR 0017](../../decisions/0017-interaction-contracts-before-ui-work.md)). Budgets are measured from the input to the first changed frame, and motion lengths come from the named constants in `ChatSearchMotion` and `ChatSectionPager`. Rows I01 to I08 and I13 to I16 record behaviour that phone testing had to correct before. They stay here so it cannot come back.

## Interaction contract

| ID | Action | Expected result | Resets | Keeps | Budget | Check |
|---|---|---|---|---|---|---|
| I01 | Change the query, a filter, a date or the scope | New results replace the old ones in one step. The list starts at the top and no old row is shown for the new question. | List scroll, loaded page count, pending searches | Section, query, other filters | first frame ≤ 1 frame | `ChatSearchMode.questionChanged` resets scroll. Phone: scroll Messages, add a person filter, list is at the top |
| I02 | Switch section (tap or swipe) with the same question | The section slides in. Each section keeps its own scroll position while the question stays the same. | — | Each section's scroll | slide 200 ms. Underline follows the finger every frame | Phone: scroll Media, go to Links and back, Media is where it was |
| I03 | Swipe between sections | The underline and title colours follow the swipe continuously and settle on the same curve as the content. A swipe that goes back restores the previous section. | — | Question, scroll | per frame | Phone: slow swipe, then go back halfway |
| I04 | Tap a result in global search | The row shows its pressed state at once and the loading bar starts. The chat slides in as soon as its messages are drawn and still. The target message is centred. | — | Results under the chat, for back | slide 170 ms. Wait for the chat ≤ 600 ms typical, 1500 ms cap | Phone: tap 5 results, nothing waits on a blank screen |
| I05 | Back from a chat opened from results (button, gesture or arrow) | The chat slides off and the results come back beneath it, with query, filters, section, scroll and the sticky date restored in the first frame. Results never slide over the chat. Reddit's Chats page never shows, not even for one frame. | — | Everything in I04 | chat stays still ≤ 120 ms while its picture is taken, then slide 170 ms. Without a picture the results fade up in 100 ms, no slide | Phone: back three ways, also a cancelled swipe. The date above the first message is there when the chat starts moving |
| I06 | Start a back swipe and cancel it | The chat stays exactly as it was. | — | Chat and results | — | Phone: half swipe, release |
| I07 | Work that takes longer than about 300 ms | A thin bar runs along the top edge of the search header. It does not move the layout and does not sit under the tab strip. It disappears when the work ends. | — | — | appears ≤ 300 ms | Phone: search an old word in a big chat |
| I08 | Open search from Chats home or a chat | The search screen appears with the field focused and the keyboard up. | — | Last query in this session | enter 160 ms | Phone: open from both places |
| I09 | Close search (back or cancel) | Search fades away and the screen below is as it was. | Search state for a new open, except recents | Chat scroll | exit 120 ms | Phone: close from home and from a chat |
| I10 | Media section | Images keep their own shape in justified rows. Stickers keep transparency. Nothing is cropped except shapes beyond 1:2.5. | — | — | — | `ChatMediaRowsTest`. Phone: tall and wide images side by side |
| I11 | Tap a media item | The chat opens at that message, centred, like I04. | — | — | as I04 | Phone: an old image opens in the middle of the screen |
| I12 | Turn **Search chat messages** off in Reddit's settings | The search buttons and the Chats home entry disappear. Reddit behaves as without the patch, with no history work. | — | Saved history | applies on the next screen | Phone: toggle, open a chat |
| I13 | Sections that fit across the screen | They share the whole width, each title centred in its share. Sections that do not fit scroll at their own widths. | — | — | — | Phone: a direct chat, a group and global search |
| I14 | Background of search and settings pages | Pages use Reddit's own page colour (white or black), never the grey canvas under feed cards. | — | — | — | Phone: light and dark |
| I15 | Start the app or open Chats home | Reddit loads its own chat list first. Search lists chats and saves cached messages only once the list has been still for 1.5 s (8 s at most), and at once when search is opened. | — | Saved history | no search requests before the list settles | Phone: cold start, chats appear as fast as with **Search chat messages** off |
| I16 | Show a result with a Snoovatar | The whole artwork shows, as in Reddit's chat list: nothing at the left or right edge (antennas, hair, hats) is cut. Only the waist is cut, by the circle. | — | — | — | Phone: compare a search row with the same chat on Chats home |
