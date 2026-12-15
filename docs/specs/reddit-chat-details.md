# Reddit — Expanded Chat Details

- **Status:** `in-progress`
- **Updated:** `2026-12-15`
- **Verified:** `2026.49.0`
- **App:** `com.reddit.frontpage`
- **Summary:** Reddit's chat settings page, opened from a chat's name, becomes one page with a header, actions, Reddit's own options and the chat's members, media, links and pins.
- **Reference:** Discord mobile DM profile screenshot supplied 2026-12-15 (structure only)
- **Patch(es):** `Expanded chat details` (`patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatDetailsPatch.kt`)
- **Extension:** `extensions/reddit/src/main/java/app/tweakbox/extension/reddit/ChatDetails.java`, `extensions/reddit/src/main/java/app/tweakbox/extension/reddit/ChatDetailsActions.java`, `extensions/reddit/src/main/java/app/tweakbox/extension/reddit/ChatDetailsShared.java`, `extensions/reddit/src/main/java/app/tweakbox/extension/reddit/ChatErrand.java`
- **Compatibility:** `COMPATIBILITY_REDDIT`
- **Decisions:** [ADR 0009](../decisions/0009-reddit-screens-as-themed-views.md) (themed Views)
- **Backlog:** `T-015`

---

# Part A — Product

## Summary

Tapping a conversation's name opens Reddit's chat settings: a portrait, a name and a few switches. People go there to ask "who is this" and "what did we share". With this feature on, the page below Reddit's top bar becomes one designed page. It answers both questions and still offers every action Reddit's rows offered.

## Philosophy

- **Own the surface, keep the actions.** The page body is ours, so no action appears twice. Every action Reddit offered is still there and runs through Reddit's own events.
- **Stay in place.** The sections expand inside the page. Nothing opens search unless the user taps Search.
- **Everything leads back to the conversation.** A media item, pin or link closes the page and shows its message in the chat.
- **One switch.** The page can be turned off in Reddit's settings, which brings back Reddit's own page.

## Behaviour

**Must:**

- **Where:** direct and group chats. Modmail, community chats and channels keep Reddit's page. Reddit's top bar (back arrow and title) stays.
- **Header:**
  - Direct chats show a large portrait, the name, and a line with karma and account age. A blocked person shows **Blocked**.
  - Groups show stacked portraits of up to three members, the name and the member count. Tapping the name renames the group when Reddit allows it.
- **Action buttons**, evenly spread in one row, in the theme's text colour on a plain surface:
  - **Search** closes the page and opens this chat's search.
  - **Mute** or **Unmute** flips Reddit's notification setting. It is dimmed until Reddit knows the state.
  - Direct chats only: **Profile** opens Reddit's profile sheet, with View profile, Block and Report.
  - Groups only, when Reddit allows it: **Invite**.
- **Rows** below the buttons, each shown only when Reddit would show it:
  - **Pin chat** or **Unpin chat** (to the top of the chat list).
  - **Persistent messaging** switch when the feature is available. It is read-only when the other person owns it.
  - **Notification settings**.
  - **Hide chat** (direct) or **Leave group**, in the theme's danger colour. Both open Reddit's confirmation.
- **Sections** with tabs that share the width evenly:
  - Groups: Members, Media, Links, and Pins.
  - Direct chats: Media, Links, and Pins.
  - **Pins** appears only when the chat has pinned messages. Reddit supports pinning a message (`m.room.pinned_events`) `@v2026.49.0`.
  - Members: hosts first, then by name. A tap opens Reddit's profile sheet. All members are listed.
  - Media: justified rows that keep each image's own shape. Links and pins: rows with the sender and date.
  - **Show more** adds the next page inside the section. The sections show what [chat search](reddit-chat-search/README.md) has saved. A section that is empty says so and offers **Load older messages**, which fetches history for this chat in place.
- **Back** from anything opened from the page leads back to the chat, because the page has closed.

**Later:** a full-screen media viewer, and room creation date for groups.

## Interaction contract

| ID | Action | Expected result | Resets | Keeps | Budget | Check |
|---|---|---|---|---|---|---|
| I01 | Open the page from the chat's name | Reddit's top bar and our page appear together. No Reddit row is drawn first. Header, buttons and rows are filled on the first frame. Sections show placeholders until search answers. | — | Chat behind it | first frame ≤ 1 frame | Phone: open 5 times |
| I02 | Tap **Mute** | The button flips at once and Reddit saves the setting. A failure flips it back. | — | — | ≤ 1 frame | Phone: mute, reopen, still muted |
| I03 | Tap a tab or swipe between sections | The section slides and the underline follows the swipe. Each section keeps its own scroll and how much it shows. | — | Page scroll | slide 200 ms | Phone |
| I04 | Scroll the page vertically over a section | The page scrolls. A swipe that is mostly vertical never turns the section. | — | Section | — | Phone: diagonal drags |
| I05 | Tap **Show more** | Shows the next page in place. The page does not jump. | — | Scroll position | ≤ 1 frame | Phone |
| I06 | Tap a media item, pin or link | The page closes and the chat shows that message centred. | — | — | as search I04 | Phone |
| I07 | Tap **Search** | The page closes and this chat's search opens. | — | — | as search I08 | Phone |
| I08 | Tap **Profile**, a member, **Hide chat**, **Leave group**, **Invite** or **Notification settings** | Reddit's own sheet or screen opens over the page. Back returns to the page. | — | Page state | — | Phone |
| I09 | Turn **Expanded chat details** off in Reddit's settings | The next page opened is Reddit's own. With only **Chat search** off, the page stays but drops Search and the sections. | — | — | next open | Phone |
| I10 | Light, dark and AMOLED themes, large text | Text uses the theme's body and meta colours on the page background. Buttons use a neutral surface, not a tinted grey-blue. Contrast holds. | — | — | — | Phone: 3 themes |
| I11 | Tabs | Evenly spread across the width. No empty space suggests a missing tab. | — | — | — | Phone: direct and group |

## Native integration

| Concern | Decision |
|---|---|
| Entry point | Reddit's header tap and page. The page body is replaced when the setting is on |
| Native components reused | Reddit's top bar, its view model events (mute, pin, persistent messaging, rename, invite, members, notification settings, hide or leave, user actions), the profile sheet, theme colours, icons and text styles |
| Navigation & state | The page closes through Reddit's own back event. `ChatErrand` carries what to do next and expires after 4 seconds |
| Theming & accessibility | Theme attributes only. Every button and row is at least 48 dp and labelled |
| Settings | **Expanded chat details** in Reddit's Settings › *Extra features*, on by default once the patch is applied. Off draws Reddit's own page |

## Data, protocol & privacy

The header reads the page's own state: the other person, the group name and counts. Members come from the open chat's member list, messages from the shared search index of the active account. **Load older messages** uses the same on-demand history fetch as search. Images load through Reddit's image loader. The only account changes are the ones Reddit's own rows made, each on a tap.

## Adaptation from the reference

| Discord | Here | Why |
|---|---|---|
| Large avatar and name on top | Kept, with karma and account age | What Reddit knows about a person |
| Round Search and Mute | Kept, plus Profile or Invite | The actions people use most |
| Members, Media, Pins, Links, Files tabs | Kept without Files. Pins only when there are pins | Reddit chat has no files |
| "New Group" row | Dropped | Reddit offers it elsewhere |
| Endless lists inside tabs | **Show more** inside the section | The page is one scrolling column. A second scrolling list inside it would fight for the same gesture |

## Acceptance

The contract rows I01 to I11, walked on the phone.

---

# Part B — Implementation

| ID | Task | Files | Verify | Status |
|---|---|---|---|---|
| D01 | Replace each page body: a check at its start draws our page and returns before Reddit's body | ChatDetailsPatch.kt, ChatDetails.java | Injected code read in the patched APK | done |
| D02 | Read Reddit's page state from its printed form | ChatDetailsState.java, ChatDetailsStateTest.java | Unit tests | done |
| D03 | Header, buttons and option rows sending Reddit's own events | ChatDetailsHeader.java, ChatDetailsActions.java, ChatDetailsOptions.java, ChatDetailsPage.java | I01, I02, I08, I10 on the phone | doing |
| D04 | Sections with even tabs, Members, Pins only when present, Show more and Load older messages in place | ChatDetailsShared.java, ChatSearchTabs.java | I03 to I06, I11 on the phone | doing |
| D05 | Return to the chat and act there | ChatErrand.java, ChatSearch.java | I06, I07 on the phone | doing |
| D06 | Setting in Extra features | ExtraFeatures.java, SettingsPage.java | I09 on the phone | doing |

`@v2026.49.0` Both bodies are Compose functions that take the page state, the notification setting, Reddit's event callback and the composer `[note:chat-settings-screen]`. The direct body also takes the persistent messaging state. The check runs before the body starts its own group, so Reddit's rows are never drawn and the two pages never mix. Every action builds the event Reddit's own row would send, found by its printed name, so Reddit keeps its confirmations, sheets and saving. `bind` runs in the page's content method, which is always drawn before the bodies. The search button of the chat acts on an errand only when the page has left the window, because search takes its colour and icon position from the chat.

The state classes have no stable field names. Their printed form names every field, so `ChatDetailsState` reads that, with nested objects kept whole. Only the person object handed to Reddit's profile sheet is taken by its type.

**Build `20261215-201956-6x5ZDi`:** applied together with **Search chat messages** and **View posts signed out**. Fingerprint validation passed, and both body hooks, all event bridges and the settings row were read in the patched APK. **Not tested on a phone.**

### Fingerprints & hooks

<!-- code-ref:start (generated by `npm run docs:index`; do not edit) -->
### Fingerprints (from Kotlin)

| Fingerprint | Source | Anchors |
|---|---|---|
| `room` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatDetailsPatch.kt:36` | `class(Lcom/reddit/matrix/feature/roomsettings/RoomSettingsViewModel;)`, `name(<init>)` |
| `ChatDetailsPatch#inline1` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatDetailsPatch.kt:60` | `string("OnPersistentModeChange(newValue=")` |
| `ChatDetailsPatch#inline2` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatDetailsPatch.kt:62` | `string("OnUserClick(redditUser=")` |
| `ChatDetailsPatch#inline3` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatDetailsPatch.kt:74` | — |
| `RemoveScreenFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:32` | `class(Lcom/reddit/navstack/NavStackHostImpl$removeEntryAt$2;)`, `name(invokeSuspend)`, `call(java.util.List.get)` |
| `StartBackSwipeFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:43` | `call(kotlin.Pair.component1)`, `call(kotlin.Pair.component2)`, `field(Lcom/reddit/navstack/AttachLifecycleCallCoordinator$PredictiveBackDestinationState;:InProgress)`; returns `Ljava/lang/Object;` |
| `ChatScreenModelFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:59` | `class(Lcom/reddit/matrix/feature/chat/ChatScreen;)`; returns `Lcom/reddit/matrix/feature/chat/ChatViewModel;` |
| `RoomSettingsRenderFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:69` | `class(Lcom/reddit/matrix/feature/roomsettings/RoomSettingsScreen;)`, `literal(-0x103953a7)`, `call(Lcom/reddit/matrix/feature/roomsettings/RoomSettingsScreen;)`; returns `V` |
| `DirectSettingsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:80` | `literal(-0x7501ece8)`; returns `V` |
| `GroupSettingsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:88` | `literal(-0x6ce12206)`; returns `V` |
| `MuteChatFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:96` | `string("OnMuteNotificationPress(newValue=")` |
| `LeaveSettingsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:98` | `name(hashCode)`, `literal(-0x46577399)` |
| `ChatHeaderActionsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:101` | `literal(0x2968529c)`, `literal(-0x5cd57260)`; returns `V` |
| `ComposeAndroidViewFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:111` | `literal(-0x6a521d79)`; returns `V` |
| `FillMaxWidthFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:117` | `name(<clinit>)`, `field(Landroidx/compose/foundation/layout/Direction;:Horizontal)`; returns `V` |
| `ChatHomeViewStateFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:130` | `string("ChatHomeViewState(tabsViewState=")` |
| `ChatV2HomeViewStateFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:134` | `string("ChatV2HomeViewState(tabsViewState=")` |
| `ChatHomeScreenRenderFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:138` | `class(Lcom/reddit/matrix/feature/home/ChatHomeScreen;)`, `literal(-0x2dc86f88)`, `call(Lcom/reddit/matrix/feature/home/ChatHomeScreen;)`; returns `V` |
| `ChatV2HomeScreenRenderFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:147` | `class(Lcom/reddit/matrix/feature/home/v2/ChatV2HomeScreen;)`, `literal(0x2795f94a)`, `call(Lcom/reddit/matrix/feature/home/v2/ChatV2HomeScreen;)`; returns `V` |
| `ChatHomeHeaderColumnFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:156` | `literal(0x78faf403)`, `field(Landroidx/compose/ui/node/d;:d)`; returns `V` |
| `ChatV2HomeHeaderColumnFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:166` | `string("chat_inbox_tabs")`, `literal(0x7247e621)`; returns `V` |
| `HomeSessionChainFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:176` | `class(Lcom/reddit/matrix/feature/home/v2/ChatV2HomeViewModel;)` |
| `SessionParamsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:189` | `string("SessionParams(credentials=")` |
| `CredentialsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:193` | `class(Lorg/matrix/android/sdk/api/auth/data/Credentials;)`, `string(", accessToken=")`, `string("Credentials(userId=")` |
| `ChatViewStateFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:203` | `string("ChatViewState(session=")`, `string(", room=")`, `string(", content=")` |
| `ScrollToMessageFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:212` | `string("ScrollToMessage(eventId=")`; returns `Ljava/lang/String;` |
| `RoomStateFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:218` | `string("RoomSummaryViewState(roomId=")`, `string(", directUserId=")`, `string(", membership=")`, `string(", roomType=")` |
| `ContentStateFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:227` | `string("ContentViewState(messages=")` |
| `VisibleMessageFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:231` | `string("Message(moderationStatus=")`, `string(", timelineEvent=")`, `string(", isRedactedContent=")`, `field(Z)` |
| `MessageBodyFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:240` | `classFp(VisibleMessageFingerprint)`, `name(<init>)`, `call(getBody)`, `field(Ljava/lang/String;)` |
| `MessageTypeFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:249` | `classFp(VisibleMessageFingerprint)`, `field(Lcom/reddit/matrix/domain/model/MessageType;:TEXT)`; returns `Lcom/reddit/matrix/domain/model/MessageType;` |
| `TimelineEventFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:255` | `class(Lorg/matrix/android/sdk/api/session/room/timeline/TimelineEvent;)`, `string("TimelineEvent(root=")`, `string(", eventId=")`, `string(", senderInfo=")` |
| `EventMetadataFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:264` | `class(Lorg/matrix/android/sdk/api/session/events/model/Event;)`, `string(", originServerTs=")`, `string(", roomId=")`, `field(Ljava/lang/String;)` |
| `SenderInfoFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:273` | `class(Lorg/matrix/android/sdk/api/session/room/sender/SenderInfo;)`, `string("SenderInfo(userId=")`, `field(Ljava/lang/String;)` |
| `MemberFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:285` | `string("RoomMemberSummary(membership=")`, `string(", userId=")`, `string(", displayName=")`, `string(", avatarUrl=")` |
| `PowerLevelFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:294` | `call(java.util.Map.get)`, `field(Lorg/matrix/android/sdk/api/session/room/model/PowerLevelsContent;)`; returns `I` |
| `JoinedMembersFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:303` | `class(Lcom/reddit/matrix/data/repository/RoomRepositoryImpl$setupRoomObservers$8;)`, `name(invokeSuspend)`, `field(this$0)` |
| `PinnedMessagesObserverFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:313` | `class(Lcom/reddit/matrix/data/repository/RoomRepositoryImpl$setupRoomObservers$6;)`, `name(invokeSuspend)`, `field(this$0)` |
| `ProfileFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:323` | `string("screen_args")`, `call(com.reddit.matrix.feature.user.presentation.UserActionsScreen$Args.<init>)`; returns `V` |
| `AvatarUrlFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:332` | `string("mxc://")`, `string("&height=")`, `string("&method=")`; returns `Ljava/lang/String;` |

### Hooks & extension bridges (from Kotlin)

| Fingerprint | Source | Extension calls |
|---|---|---|
| `RoomSettingsRenderFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatDetailsPatch.kt:30` | `ChatDetails.bind(Ljava/lang/Object;)V` |
<!-- code-ref:end -->

## Dead ends

- **Blocks added into Reddit's own page (`@v2026.49.0`)** — Mute appeared twice, the sections looked bolted on, and their tabs left space for a fourth. Replaced by a full page body.

- `@v2026.49.0` A full-screen details page between the chat and Reddit's settings (the first version of this spec, never built) would have hidden Reddit's rows one tap deeper and needed its own mute, profile and navigation. The user asked to extend the existing page.
