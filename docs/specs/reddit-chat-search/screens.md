# Reddit — Chat Search screen sketches

- **Parent:** [Chat Search](README.md)
- **Updated:** `2026-12-13`
- **Verified:** `2026.49.0`
- **Summary:** Proposed mobile layouts, how they adapt the Discord references, and one manual walkthrough for the next build.

These sketches show reading order and the selected tab in brackets. Sample names and counts are fictional. The [product spec](README.md#behaviour) defines the interactions. None of these sketches is device evidence.

## From Chats home

```text
Chats                         [existing actions]
  ( 🔍  Search chats and messages              )
  [existing list controls]
  ○  Weekend plans                         9:24
  ○  Alex                                Monday

                  ↓ tap the field

‹  ( 🔍  Search chats and messages          )  ☷
Recent searches                           Clear
  ↶  itinerary
Recent chats
  ○  Weekend plans                       Group
  ○  Alex                              u/alex

                  ↓ type “alex”

‹  ( 🔍  alex                            × )  ☷
  [All]       Chats (1)       Messages (8)
Chats
  ○  Alex                              u/alex
Messages                           Cached chats
  Weekend plans
  ○  Sam                                  9:24
     I'll check with Alex this afternoon.
  Book club
  ○  Jo                                 Monday
     Did Alex bring the book?
```

“Chats” means existing conversations. It includes groups. Reddit's new-chat picker retains responsibility for finding other accounts. Do not open a room or load its view model to start global search.

## Inside one conversation

```text
GROUP · browsing
‹  ( 🔍  [in: Weekend plans]   Search      )  ☷
  [Members]       Media       Pins       Links
Hosts · 1
  ○  Jo                       u/jo       Host
Members · 5
  ○  Sam                      u/sam

DIRECT · browsing
‹  ( 🔍  [in: u/alex]   Search             )  ☷
  [Media]              Pins              Links
  ┌──────────┐    ┌──────────┐    ┌──────────┐
  │          │    │      GIF │    │          │
  └──────────┘    └──────────┘    └──────────┘
  From 240 loaded messages

GROUP · after typing
‹  ( 🔍  [in: Weekend plans]   train     × )  ☷
   Members (0)          [Messages (2)]
Today
  ○  Jo                                  10:13
     The train leaves at noon.
Yesterday
  ○  Sam                                  8:30
     Want to take the train?
  Searched 240 loaded messages

DIRECT · after typing
‹  ( 🔍  [in: u/alex]   train            × )  ☷
  1 match in loaded messages
Today
  ○  Alex                                 9:24
     I'll meet you at the train station.
```

Each circle marks one avatar footprint. The field label stays tied to the conversation even when its title is long. At narrow widths keep enough editable space for the caret and a few characters. Move the full title into the accessible field description and the filter sheet heading.

## Filters

```text
‹  ( 🔍  [in: Weekend plans]   train     × )  ☷
                ──────
  Search filters                         Reset
  Weekend plans
  From                                   Jo  ›
  Has                               Any type ›
  Date                              Any time ›
                   [ Apply ]

                  ↓ apply

‹  ( 🔍  [in: Weekend…] [From Jo ×] train ) ☷¹
  1 match in loaded messages
```

The sliders symbol stands for the filter action. Global shows an additional **In chat** picker above From. On a direct chat, From needs only two choices. A group picker has a search field, You, and a scrollable member list. Return to the sheet after each choice. The keyboard must never hide Apply.

## Adaptation from the references

| Reference cue | Reddit treatment |
|---|---|
| Discord screenshot 1, scoped field and browse tabs | Keep the room label, separate filter action and browse tabs. Omit channels, invite actions, presence dots, custom roles and Files. The [pinned app](../../apps/reddit/README.md#chat) exposes hosts and shared content. |
| Discord screenshot 2, query changes the tabs | Keep member and message counts in groups. Skip a redundant member list in direct chats. Put the conversation name on global hits only. |
| [Chat Details](../reddit-chat-details.md) | Both surfaces can reuse member and content data. Details owns identity and management actions. Search owns query state and jumping to a match. Search works independently of the details patch. |
| Reddit Tweaks | Preserve local query semantics, coverage, result jumps and bounded rendering. Replace the browser sidebar and filter rail with Reddit screens and a bottom sheet. Leave persistent indexing and network history to a separate decision. |

## One manual pass

After automated checks, install one x86_64 build. The user performs this read-only pass in already-read conversations. No posting, account changes or sharing message text is needed.

1. **Home** — Start without opening a conversation. Check that the search field has its own space and existing actions still work. Search a familiar word, open a hit in another chat and go Back twice. Check results, then the original list position.
2. **Direct** — Open the magnifier. Browse Media, Pins where available and Links. Type the same word. Confirm one conversation, no Members tab and no global switch. Select a hit, step, reopen and clear. Check that the draft survives.
3. **Group** — Check hosts, member names and profile return. Type a member name, switch between counted tabs, then clear. The earlier browse position should return.
4. **Filters** — Pick From and Date, cancel and reopen. Apply them together, remove one, clear text and reset. Try Has with no text. Verify every result stays inside the original scope.
5. **Avatars and layout** — Scroll rapidly between real avatars and missing ones, then reverse. Look for double Snoos, stale photos, overlapping back or action buttons and clipped labels. Check narrow width and large type.

Report the starting screen, action and unexpected outcome. Use anonymized examples if needed. Record the installed run ID separately from the earlier prototype.
