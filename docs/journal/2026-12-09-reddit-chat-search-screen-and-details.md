# Reddit chat search: prototype on device, then a redesign around a search screen and chat details

- **Date:** `2026-12-09`
- **Scope:** `reddit/chat-search`
- **Summary:** The header-morph search prototype ran signed in on the emulator, and jumping works through the app's own event. The design moved to a full search screen with avatars, plus a new chat details spec.
- **App version:** `2026.49.0` (`2649050`)
- **Related:** [search spec](../specs/reddit-chat-search-spec.md), [details spec](../specs/reddit-chat-details-spec.md), [plan](../plans/active/reddit-chat-search.md), [ADR 0005](../decisions/0005-reddit-chat-search-history-source.md), [ADR 0006](../decisions/0006-reddit-screens-as-themed-views.md), `T-007`, branch `poc/reddit-chat-search`

## Goal

Turn the proof of concept into a native-feeling chat search. The work had three parts: bring the branch onto the docs system (`T-007`), build the jump to a result, and agree the look with the user.

## Findings

- **Branch:** merging `main` into `poc/reddit-chat-search` needed two conflicts resolved, in the feature map and the plan index. The spec and plan were rewritten in the two-part template. L0 and L1 pass.
- **Jump to a message** (static read, then a device run): the app has a chat event that scrolls to a message by event ID. Its own `event_id` deep links use it, so this is not a workaround.
  - It is sent to the chat view model's public `onEvent`.
  - If the message is loaded, the list scrolls to it and flashes it for about 1.5 s.
  - If not, the timeline reloads around the event.
  - We bind the view model by hooking the one `ChatViewModel` method that builds the chat state and returns it. That links each session and room pair to its view model.
- **Header-morph prototype** (L2 `--validate` on the universal APKM, all fingerprints unique, then installed on `tweakbox-api35`, Android 15 x86_64, signed in, read-only use):
  - The header turned into a search field. The colour sampled from the rendered header matched exactly.
  - A query found a loaded message and the jump was sent.
  - No warnings or crashes appeared in logcat.
- **Predictive back:** the app targets SDK 36 with `enableOnBackInvokedCallback`. Any overlay must register an `OnBackInvokedCallback`, because key events won't arrive.
- **Message text for in-bubble highlight** (static read): one composable accessor returns each bubble's annotated text after a `remember`. Its return is the hook point, and it is used only by chat bubbles.
  - The annotated text already carries the link and mention annotations. Adding background spans keeps clicks working.
  - Re-highlighting when the query changes needs a Compose state read. Compose's snapshot state class keeps `getValue` and `setValue` unrenamed, but how it is created is still open.
- **Chat details data** (static read, facts in the [dossier](../apps/reddit/README.md#chat)):
  - Header tap sends one "open settings" event to the settings screen.
  - Members come from a separate members screen, with Host roles from power levels.
  - Message types are text, image, sticker, GIF and unknown; there are no files.
  - Links are pre-detected per message, and pins come from room state.
  - `AvatarView` is an unobfuscated View that loads avatars through the app's Glide.
  - The settings actions (mute, pin, hide, leave, invite) are events of the settings screen's own view model, so they only work while that screen is open.
- **Reddit Tweaks:**
  - Its in-room search replaces the room view with a field, a status line and avatar rows under day headings. Matches are highlighted, results are newest first, and a jump fades a highlight on the message.
  - It has no room info panel.

## Dead ends

- **Dialog bottom sheet** (the original proof of concept): it worked, but the user judged it average and not native.
- **Header morph with a dropdown card and match bar:** it was built and ran on device. After seeing it, the user preferred a dedicated search screen with avatars, like the extension and Discord. The match bar and the header motion are kept as parts of the new design.
- **Reply-quote jump** as the source of the scroll path: this build has no reply quotes. The deep-link event is the one to use.

## Decisions

- [ADR 0006](../decisions/0006-reddit-screens-as-themed-views.md) (proposed): build new screens as Android Views themed with the app's resources. Calling the obfuscated composables is too fragile, and bundling our own Compose won't link.
- **Search design:** a screen grown from the header, with day-grouped avatar rows, a Members tab in groups, and the match bar after a jump.
- **Chat details:** it sits between the header tap and the app's settings. It keeps the app's settings one tap away rather than reimplementing mute, pin and the other actions.

## Next

- Plan A04–A09 in [reddit-chat-search](../plans/active/reddit-chat-search.md): build the search screen on the user's go-ahead.
- Accept or replace ADR 0006 before the details screen. Master plan W18 holds the chat details work.
- Confirm on device: in-place mute, opening a user's profile, and the in-bubble highlight's state read.
