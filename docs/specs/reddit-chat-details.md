# Reddit — Expanded Chat Details

- **Status:** `in-progress`
- **Updated:** `2026-12-14`
- **Verified:** `2026.49.0`
- **App:** `com.reddit.frontpage`
- **Summary:** Reddit's own chat settings page, opened by tapping a chat's name, gains quick actions below the name and the chat's media, pins, links and members below its last row.
- **Reference:** Discord mobile DM profile screenshot supplied 2026-12-15 (structure only)
- **Patch(es):** `Expanded chat details` (`patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatDetailsPatch.kt`)
- **Extension:** `extensions/reddit/src/main/java/app/tweakbox/extension/reddit/ChatDetails.java`, `extensions/reddit/src/main/java/app/tweakbox/extension/reddit/ChatDetailsActions.java`, `extensions/reddit/src/main/java/app/tweakbox/extension/reddit/ChatDetailsShared.java`, `extensions/reddit/src/main/java/app/tweakbox/extension/reddit/ChatErrand.java`
- **Compatibility:** `COMPATIBILITY_REDDIT`
- **Decisions:** [ADR 0009](../decisions/0009-reddit-screens-as-themed-views.md) (themed Views)
- **Backlog:** `T-015`

---

# Part A — Product

## Summary

Tapping a conversation's name opens Reddit's chat settings: a portrait, a name and a list of switches. People go there to ask "who is this" and "what did we share", and the page answers only the first question. This feature adds the second to the same page. It replaces nothing.

## Philosophy

- **Extend, don't replace.** Every Reddit row keeps its place and behaviour. Without the patch the page is exactly Reddit's.
- **Everything leads back to the conversation.** An item closes the page and shows its message in the chat.
- **One source.** The sections show what [chat search](reddit-chat-search/README.md) knows. They never load older messages by themselves.

## Behaviour

**Must:**

- **Where:** direct, titled-direct and group chats. Modmail, community chats and channels keep Reddit's page.
- **Quick actions**, round buttons right below the name:
  - **Search** closes the page and opens the chat's search.
  - **Mute** or **Unmute** flips Reddit's own notification setting. It shows the current state, follows Reddit's switch further down, and is dimmed until Reddit knows the state.
  - **Media** closes the page and opens search at its Media section.
- **Sections** below Reddit's last row, with the same tab strip and swipe as search: Members (groups only, first), Media, Pins, Links.
  - Members: six at most, hosts first. A tap opens Reddit's profile sheet.
  - Media: the newest nine in three columns. Pins and Links: the newest four.
  - A tap on an image, pin or link closes the page and shows its message, with the same jump as search.
  - **See all** opens the same section in search, which loads the rest. An empty section says so and offers **Look through this chat**.
- **Back** from the chat's search leads to the chat, because the page has closed.

**Should:** show new messages while the page is open. It follows the search index.

**Later:** shared groups with this person, and a full-screen media viewer.

## Native integration

| Concern | Decision |
|---|---|
| Entry point | None of its own. Reddit's header tap and page stay |
| Native components reused | The page, its scrolling, its view model events for mute and back, the profile sheet, theme colours, icons and text styles |
| Navigation & state | The page closes through Reddit's own back event. `ChatErrand` carries what to do next and expires after 4 seconds |
| Theming & accessibility | Theme attributes only. Buttons and **See all** are at least 48 dp. Portraits and thumbnails use the rows of search |
| Settings | Patch-time only (`default = false`). Needs **Search chat messages**, which the patch pulls in |

## Data, protocol & privacy

Members come from the open chat's member list, messages from the shared search index of the active account. The page sends no request for messages. Images load through Reddit's image loader. Nothing is stored. The only thing that changes anything in the account is the Mute button, on a tap.

## Adaptation from the reference

| Discord | Here | Why |
|---|---|---|
| Large avatar and name on top | Reddit's own header | Already there |
| Round Search and Mute | Kept, plus Media | Media is what people look for most in a chat |
| Members, Media, Pins, Links, Files tabs | Kept without Files. Members only in groups | Reddit chat has no files, and a direct chat has two people |
| "New Group" row | Dropped | A write action that Reddit offers elsewhere |
| Endless lists inside tabs | A few rows and **See all** | The page is one scrolling column. A second scrolling list inside it would fight for the same gesture |

## Acceptance

1. Direct and group pages show the buttons below the name and the sections after the last row, in light, dark and AMOLED themes and with large text. Other chat types are unchanged.
2. Mute flips Reddit's switch on the same page, and the switch flips the button.
3. Search, Media and **See all** close the page and open the right section, also when a search was left collapsed in that chat.
4. An image, pin or link closes the page and shows its message.
5. Scrolling the page and swiping between sections do not disturb each other.
6. With only **Search chat messages** applied, the page is Reddit's.

---

# Part B — Implementation

| ID | Task | Files | Verify | Status |
|---|---|---|---|---|
| D01 | Bind the page's view model and draw two blocks in each body | ChatDetailsPatch.kt, Fingerprints.kt, ChatDetails.java | Injected code read in the patched APK | done |
| D02 | Quick actions | ChatDetailsActions.java | A1, A2 on the phone | doing |
| D03 | Sections from the shared index | ChatDetailsShared.java | A1, A4, A5 on the phone | doing |
| D04 | Return to the chat and act there | ChatErrand.java, ChatSearch.java | A3, A4 on the phone | doing |

`@v2026.49.0` Both bodies are one Compose column with vertical scrolling `[note:chat-settings-screen]`. The first block follows the header call, before the spacer that leaves a group open. The second follows the last row, before the column ends. `bind` runs in the page's content method, which is always drawn before the bodies. The search button of the chat acts on an errand only when the page has left the window, because search takes its colour and icon position from the chat.

**Build `20261215-043613-dnljG9`:** applied together with **Search chat messages** and **View posts signed out**, fingerprint validation passed. **Not tested on a phone.**

### Fingerprints & hooks

<!-- code-ref:start (generated by `npm run docs:index`; do not edit) -->
### Fingerprints (from Kotlin)

| Fingerprint | Source | Anchors |
|---|---|---|
| `room` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatDetailsPatch.kt:39` | `class(Lcom/reddit/matrix/feature/roomsettings/RoomSettingsViewModel;)`, `name(<init>)` |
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
| `RoomSettingsRenderFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatDetailsPatch.kt:33` | `ChatDetails.bind(Ljava/lang/Object;)V` |
| `DirectSettingsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatDetailsPatch.kt:78` | `ChatDetails.renderDirectShared(Ljava/lang/Object;)V` |
| `DirectSettingsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatDetailsPatch.kt:85` | `ChatDetails.renderDirectActions(Ljava/lang/Boolean;Ljava/lang/Object;)V` |
| `GroupSettingsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatDetailsPatch.kt:100` | `ChatDetails.renderGroupShared(Ljava/lang/Object;)V` |
| `GroupSettingsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatDetailsPatch.kt:104` | `ChatDetails.renderGroupActions(Ljava/lang/Boolean;Ljava/lang/Object;)V` |
<!-- code-ref:end -->

## Dead ends

- `@v2026.49.0` A full-screen details page between the chat and Reddit's settings (the first version of this spec, never built) would have hidden Reddit's rows one tap deeper and needed its own mute, profile and navigation. The user asked to extend the existing page.
