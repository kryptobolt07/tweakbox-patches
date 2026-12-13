# Reddit — Chat Details

- **Status:** `proposed`
- **Updated:** `2026-12-13`
- **App:** `com.reddit.frontpage`
- **Summary:** Tapping a chat's name opens a details screen with a large avatar, quick actions (Search, Members, Profile, Settings) and tabs for members, media, links and pinned messages.
- **Reference:** none. Reddit Tweaks has no conversation info panel; the layout takes cues from Discord's DM and group profile pages
- **Patch(es):** not started
- **Extension:** none
- **Compatibility:** not pinned yet
- **Decisions:** [ADR 0009](../decisions/0009-reddit-screens-as-themed-views.md) (themed Views)
- **Backlog:** `T-015`

This proposal uses [room search](reddit-chat-search/README.md#entry-points) for its Search action and message jumps. Details owns identity and management actions. It can share the Members, Media, Pins and Links views with search. Room search must work with Details disabled.

---

# Part A — Product

## Summary

In Reddit's app, tapping a conversation's name goes straight to a plain settings page. This feature puts a details screen in between. It shows who the chat is with, offers the actions people reach for most, and gathers what was shared in the conversation: members, images and GIFs, links and pinned messages. The app's own settings stay one tap away.

## Philosophy

- **Who and what, at a glance.** The top of the screen answers "who is this" and "what can I do here". The tabs answer "what did we share".
- **Don't replace what works.** Mute, pin, hide, leave and invite stay in the app's own settings screen, one tap away, so nothing the app offers is lost or reimplemented.
- **Everything leads back to the conversation.** Media, links and pins open the message they came from, with the same jump and flash as search.
- **Honest about coverage.** The lists come from the messages the app has loaded, and they say so.
- **Local and read-only.** It adds no requests and stores nothing, and it never changes the chat by itself.

## Behaviour

**Must:**

- **Entry:** tapping the avatar or name in the header of a joined direct, titled-direct or group chat opens the details screen instead of settings. Other room types (channels, modmail, community chats) keep the app's behaviour.
- **Opening motion:** the header avatar grows into the large avatar while the page rises and fades in over the conversation, in about 300 ms. Closing reverses it. Motion follows the animation scale.
- **Top bar:** a back arrow, plus an overflow menu with "Chat settings", which opens the app's own settings screen for this room.
- **Identity block:**
  - Direct chat: the large avatar (the user's snoovatar or profile icon, as the app shows it), the display name, and `u/username`.
  - Group chat: the group's avatar, its name, and "Group · 6 members".
- **Quick actions:** a row of round buttons with labels under them.
  - **Search** opens chat search for this room. It goes to the search screen directly, and the back motion returns to details.
  - **Profile** (direct only) opens the app's profile for the user.
  - **Members** (group only) opens the app's group members screen.
  - **Settings** opens the app's settings screen, so the actions there stay reachable in one tap.
- **Tabs:** each one shows a count, and tabs with nothing in them still show with an empty state.
  - **Members** (groups only, first): an avatar, the display name, `u/username` and a "Host" badge, with hosts first and then members by name. Tapping a member opens their profile.
  - **Media:** images and GIFs from loaded messages, newest first, in a three-column grid of square thumbnails with a GIF badge. Tapping one jumps to its message.
  - **Links:** links found in loaded messages, newest first. Each row shows the domain, the full link on one line, and the sender and date. Tapping opens the link the way the app opens chat links, and long-pressing copies it. The row's secondary action jumps to the message.
  - **Pins:** the room's pinned messages, each with the sender's avatar, name, date and an excerpt. Tapping one jumps to it.
- **Coverage line:** the Media and Links tabs end with "From 240 loaded messages". Pins and Members are complete because they come from the room's state.
- **Empty states:** "No images or GIFs in loaded messages", "No links in loaded messages" and "No pinned messages".
- **Back:** back closes the screen and returns to the conversation with its draft. After a jump, the conversation stays at the message.
- **Live updates:** new messages, pins and member changes update the tabs while the screen is open. Switching account or room closes it.

**Should:**

- A Mute or Unmute quick action that toggles notifications in place, showing the current state, if the app's mute action can be reached outside its settings screen (**to confirm**). Otherwise Settings covers it.
- The collapsed top bar shows the name and a small avatar once the identity block scrolls away.

**Later:**

- Media and Links from the chat's cached history, after [ADR 0005](../decisions/0005-reddit-chat-search-history-source.md) stage B, with the coverage line updated.
- A full-screen media viewer with swiping between items. Until then, a tap jumps to the message, where the app's own viewer opens.

## Native integration

| Concern | Decision |
|---|---|
| Entry point(s) | The header tap the app already has. Its "open settings" event opens details instead, for the supported room types only |
| Native components reused | The app's avatar view (`AvatarView`, View-based, loads icons and snoovatars through the app's image loader), icons, theme colours and `RedditBase` text appearances. Its own settings, members and profile screens are opened, never copied |
| Navigation & state | A full-screen overlay above the conversation, so the conversation keeps its state. Profile, members and settings open through the app's own navigation (profile route identified statically, device check pending), and back from them returns to details |
| Theming & accessibility | Light, dark and AMOLED themes from theme attributes. Quick actions are 56 dp with labels. The tabs are a real tab row for TalkBack. Thumbnails carry "Image from <sender>, <date>" descriptions. Text follows the font scale |
| Settings | Patch-time only (`default = false`), as its own patch, "Chat details", which uses the chat search extension. It has no runtime toggle until `T-009` |
| Built with | Themed Android Views ([ADR 0009](../decisions/0009-reddit-screens-as-themed-views.md)) |

Coexistence: Morphe has no chat patches, so the two do not overlap.

## Data, protocol & privacy

- **Identity, members and roles:** the room's member list as the app's members screen reads it: joined members with display name and avatar. Hosts come from the room's power levels, which the app labels "Host". This is complete, not limited to loaded messages.
- **Pins:** the room's pinned-events state, the same source as the app's pinned banner.
- **Media and links:** the open conversation's loaded messages. Media covers image and GIF message types, and links come from the links the app already detects in each message. Reddit chat has no file messages, so there's no Files tab.
- **Storage and network:** none. Thumbnails and avatars load through the app's image loader and cache, as the conversation itself would load them.
- **Accounts:** everything belongs to the active session and the open room. Nothing persists after the screen closes.

## Adaptation from the reference

| Reference behaviour (Discord) | Here | Why |
|---|---|---|
| Large avatar, name and username at the top | Kept | Clear identity |
| Round quick actions (Search, Mute) | Adapted: Search, Profile or Members, Settings; Mute is a Should | Reddit's mute lives in its settings, and reimplementing it adds risk |
| Members, Media, Pins, Links and Files tabs | Kept without Files | Reddit chat has no file messages |
| Members tab in DMs | Dropped | A DM has two people. The identity block covers it |
| "New Group" call to action | Dropped | It's a write action, and the app's own flows handle it |
| Online status dots | Dropped | The chat UI shows no presence |

## Acceptance

1. Tapping the header name or avatar in a direct, titled-direct or group chat opens details with the avatar motion, in light, dark and AMOLED themes. Other room types are unchanged.
2. Direct chats show the user's identity, and the Search, Profile and Settings actions work. Group chats show members with Host badges, and the Members action works.
3. Media, Links and Pins list what the loaded messages and room state hold. Tapping an item jumps to its message and flashes it.
4. "Chat settings" and the Settings action open the app's own settings for the room, and back returns to details.
5. No requests beyond image loads, and nothing stored.
6. With the patch not applied, tapping the header opens the app's settings as before.

## Out of scope / later

- Cached-history media and links (stage B), the media viewer, and in-place mute.
- Editing the group (name, avatar, invites): these stay in the app's settings.

---

# Part B — Implementation

Not started. See [chat architecture](../apps/reddit/README.md#chat) and the [journal](../journal/2026-12-09-reddit-chat-search-screen-and-details.md).
