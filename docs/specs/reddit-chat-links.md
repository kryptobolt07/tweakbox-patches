# Reddit — Chat Links

- **Status:** `in-progress`
- **Updated:** `2026-12-28`
- **Verified:** `2026.50.0`
- **App:** `com.reddit.frontpage`
- **Summary:** Open links to a chat or chat message in Reddit's own chat instead of the in-app browser, and copy the link to a message from its long-press menu.
- **Reference:** none
- **Patch(es):** `Chat links` (`patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatLinksPatch.kt`)
- **Extension:** `extensions/reddit/src/main/java/app/tweakbox/extension/reddit/ChatLinks.java`
- **Compatibility:** `COMPATIBILITY_REDDIT`
- **Decisions:** none

# Part A — Product

## Summary

Reddit's website and app write chat links differently, and the app sends several website forms to the in-app browser. This feature opens every form in the chat. It also adds Copy link to a message's menu, because Reddit's Share needs the share sheet and is missing for many messages.

## Behaviour

Extra features → Chats → Chat links has two independent switches. Both start on when the patch is installed.

- **Open chat links in the chat** covers links tapped in Reddit and links other apps send to Reddit.
- **Copy link to a message** adds one entry to the message menu.

## Interaction contract

| ID | Action | Expected result | Resets | Keeps | Budget | Check |
|---|---|---|---|---|---|---|
| I01 | Tap a website link to a chat, in a chat, post or comment | Reddit's own chat screen opens. No browser appears in between. | — | The screen the tap came from | Reddit's own transition | ChatLinksTest and device |
| I02 | Tap a website link to a message in another chat | That chat opens at the message, highlighted by Reddit | — | The screen the tap came from | Reddit's own loading | ChatLinksTest and device |
| I03 | Tap a link to a message in the chat already on screen | The chat scrolls to the message and highlights it. No second copy of the chat opens. | Scroll position | Draft | Reddit's own scroll | Device |
| I04 | Open a chat link from another app | As I01 and I02 | — | — | Reddit's own start | Device |
| I05 | Tap a link to a thread, or to a reply in one | The thread opens, at the reply when the link names one | — | The screen the tap came from | Reddit's own loading | ChatLinksTest and device |
| I06 | Press Back in a chat opened from a link | As with Reddit's own chat links: return to the post, comment or page the link was tapped in. From a link in another chat, return to Chats. | The opened chat | Scroll position | Reddit's own transition | Device |
| I07 | Tap any other link, or a chat address that names no chat, such as Create chat | Exactly what Reddit does without the patch | — | Everything | — | ChatLinksTest and device |
| I08 | Open a link while signed out, to a chat the account cannot see, or to a deleted message | Reddit's own sign-in page or message | — | — | — | Device where a case exists |
| I09 | Long press a sent message | Copy link sits after Share, or after Copy text when there is no Share. It uses Reddit's row, link icon and text style. | — | Every Reddit action and its order | On menu open | ChatLinksTest and device |
| I10 | Tap Copy link | The menu closes, the link is on the clipboard and "Link copied" shows. A failure says so. | Clipboard | Scroll position and draft | One tap | Device |
| I11 | Long press a message that is still sending, failed to send or is deleted | No Copy link, because no link would work | — | Reddit's actions | — | ChatLinksTest |
| I12 | Open a link copied with I10 | The same message opens, with either switch state, in unpatched Reddit too | — | — | — | ChatLinksTest and device |
| I13 | Turn off a switch | That change is gone from the next tap or menu, without a restart. The other switch keeps working. | The added behaviour | The other switch | Next use | Device |

Swept and not applicable: queries and filters, motion (Reddit's own), paging, media.

## Native integration

| Concern | Decision |
|---|---|
| Opening a link | Rewrite the address to Reddit's own form before its router reads it. Reddit then does the sign-in check, room loading, jump, highlight and Back. |
| Menu entry | Reddit's menu row class with its link icon. The sheet closes through Reddit's own dismissal. |
| Settings | Extra features → Chats → Chat links |

## Data, protocol & privacy

No requests and nothing stored. The clipboard is written only on tap. A link holds the ids of the room and message, never text or a username. Only people who can already read the chat can open it.

The last column is Reddit without the patch, measured on `@v2026.50.0`. `/chat/room/` depends on a switch Reddit controls per account.

| Form | Used by | Without the patch |
|---|---|---|
| `https://www.reddit.com/chat/room/<room>`, `…/event/<message>` | Reddit's website | Chat, while Reddit's switch is on |
| `https://www.reddit.com/chat/room/<room>/event/<root>/thread` | Reddit's website | Browser |
| `https://chat.reddit.com/room/<room>` | Older website links. The site redirects them to the first form. | Chat |
| `https://chat.reddit.com/room/<room>/`, `…/event/<message>`, `…/event/<root>/thread` | Older website links | Browser |
| `https://www.reddit.com/redditchat/room/<room>/event/<message>` | Reddit's app, and what Copy link writes | Chat |

## Acceptance

Open each form from a chat, a post or comment and another app. Copy a link and open it again. Repeat with each switch off.

## Out of scope / later

Links to other chat pages, such as Requests or Create chat, keep Reddit's behaviour.

# Part B — Implementation

## Target

Reddit APKMs `2026.50.0` and `2026.49.0` in the [app dossier](../apps/reddit/README.md).

## Fingerprints & hooks

<!-- code-ref:start (generated by `npm run docs:index`; do not edit) -->
### Fingerprints (from Kotlin)

| Fingerprint | Source | Anchors |
|---|---|---|
| `LinkActivityFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatLinksPatch.kt:23` | `class(Lcom/reddit/frontpage/RedditDeepLinkActivity;)`, `name(onCreate)`; returns `V` |
| `ChatLinkLookupFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatLinksPatch.kt:31` | returns `Ljava/lang/Object;` |
| `EventContentFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatLinksPatch.kt:39` | `class(Lorg/matrix/android/sdk/api/session/events/model/Event;)`, `string("Event(type=")`, `string(", prevContent=")`, `field(Ljava/util/Map;)` |
| `label` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatLinksPatch.kt:114` | `name(<init>)` |
| `RemoveScreenFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:32` | `class(Lcom/reddit/navstack/NavStackHostImpl$removeEntryAt$2;)`, `name(invokeSuspend)`, `call(java.util.List.get)` |
| `StartBackSwipeFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:43` | `call(kotlin.Pair.component1)`, `call(kotlin.Pair.component2)`, `field(Lcom/reddit/navstack/AttachLifecycleCallCoordinator$PredictiveBackDestinationState;:InProgress)`; returns `Ljava/lang/Object;` |
| `ChatScreenModelFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:59` | `class(Lcom/reddit/matrix/feature/chat/ChatScreen;)`; returns `Lcom/reddit/matrix/feature/chat/ChatViewModel;` |
| `ChatHeaderActionsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:66` | `literal(0x2968529c)`, `literal(-0x5cd57260)`; returns `V` |
| `ComposeAndroidViewFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:76` | `literal(-0x6a521d79)`; returns `V` |
| `FillMaxWidthFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:82` | `name(<clinit>)`, `field(Landroidx/compose/foundation/layout/Direction;:Horizontal)`; returns `V` |
| `ChatHomeViewStateFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:95` | `string("ChatHomeViewState(tabsViewState=")` |
| `ChatV2HomeViewStateFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:99` | `string("ChatV2HomeViewState(tabsViewState=")` |
| `ChatHomeScreenRenderFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:103` | `class(Lcom/reddit/matrix/feature/home/ChatHomeScreen;)`, `call(Lcom/reddit/matrix/feature/home/ChatHomeScreen;)`; returns `V` |
| `ChatV2HomeScreenRenderFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:113` | `class(Lcom/reddit/matrix/feature/home/v2/ChatV2HomeScreen;)`, `call(Lcom/reddit/matrix/feature/home/v2/ChatV2HomeScreen;)`; returns `V` |
| `ChatHomeHeaderColumnFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:123` | `literal(0x78faf403)`, `field(Lkotlin/jvm/functions/Function2;)`; returns `V` |
| `ChatV2HomeHeaderColumnFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:133` | `string("chat_inbox_tabs")`, `literal(0x7247e621)`; returns `V` |
| `HomeSessionChainFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:143` | `class(Lcom/reddit/matrix/feature/home/v2/ChatV2HomeViewModel;)` |
| `SessionParamsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:156` | `string("SessionParams(credentials=")` |
| `CredentialsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:160` | `class(Lorg/matrix/android/sdk/api/auth/data/Credentials;)`, `string(", accessToken=")`, `string("Credentials(userId=")` |
| `ChatViewStateFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:170` | `string("ChatViewState(session=")`, `string(", room=")`, `string(", content=")` |
| `ScrollToMessageFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:179` | `string("ScrollToMessage(eventId=")`; returns `Ljava/lang/String;` |
| `RoomStateFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:185` | `string("RoomSummaryViewState(roomId=")`, `string(", directUserId=")`, `string(", membership=")`, `string(", roomType=")` |
| `ContentStateFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:194` | `string("ContentViewState(messages=")` |
| `VisibleMessageFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:198` | `string("Message(moderationStatus=")`, `string(", timelineEvent=")`, `string(", isRedactedContent=")`, `field(Z)` |
| `MessageBodyFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:207` | `classFp(VisibleMessageFingerprint)`, `name(<init>)`, `call(getBody)`, `field(Ljava/lang/String;)` |
| `MessageTypeFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:216` | `classFp(VisibleMessageFingerprint)`, `field(Lcom/reddit/matrix/domain/model/MessageType;:TEXT)`; returns `Lcom/reddit/matrix/domain/model/MessageType;` |
| `TimelineEventFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:222` | `class(Lorg/matrix/android/sdk/api/session/room/timeline/TimelineEvent;)`, `string("TimelineEvent(root=")`, `string(", eventId=")`, `string(", senderInfo=")` |
| `EventMetadataFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:231` | `class(Lorg/matrix/android/sdk/api/session/events/model/Event;)`, `string(", originServerTs=")`, `string(", roomId=")`, `field(Ljava/lang/String;)` |
| `SenderInfoFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:240` | `class(Lorg/matrix/android/sdk/api/session/room/sender/SenderInfo;)`, `string("SenderInfo(userId=")`, `field(Ljava/lang/String;)` |
| `MemberFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:252` | `string("RoomMemberSummary(membership=")`, `string(", userId=")`, `string(", displayName=")`, `string(", avatarUrl=")` |
| `PowerLevelFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:261` | `call(java.util.Map.get)`, `field(Lorg/matrix/android/sdk/api/session/room/model/PowerLevelsContent;)`; returns `I` |
| `JoinedMembersFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:270` | `class(Lcom/reddit/matrix/data/repository/RoomRepositoryImpl$setupRoomObservers$8;)`, `name(invokeSuspend)`, `field(this$0)` |
| `PinnedMessagesObserverFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:280` | `class(Lcom/reddit/matrix/data/repository/RoomRepositoryImpl$setupRoomObservers$6;)`, `name(invokeSuspend)`, `field(this$0)` |
| `ProfileFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:290` | `string("screen_args")`, `call(com.reddit.matrix.feature.user.presentation.UserActionsScreen$Args.<init>)`; returns `V` |
| `AvatarUrlFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:299` | `string("mxc://")`, `string("&height=")`, `string("&method=")`; returns `Ljava/lang/String;` |
| `ChatAnchorFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:307` | `string("AnchorToEvent(id=")`; returns `Ljava/lang/String;` |
| `ChatAnchorConstructorFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/Fingerprints.kt:312` | `classFp(ChatAnchorFingerprint)`, `name(<init>)`, `call(java.util.UUID.randomUUID)` |

### Hooks & extension bridges (from Kotlin)

| Fingerprint | Source | Extension calls |
|---|---|---|
| `LinkActivityFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatLinksPatch.kt:58` | `ChatLinks.route(Landroid/app/Activity;)V` |
<!-- code-ref:end -->

Two places read a link. `RedditDeepLinkActivity` receives every link from other apps and nearly every link tapped in Reddit. A tap inside a chat first asks the chat's own resolver, which scrolls in place when the link belongs to the open chat.

`@v2026.50.0` That resolver reads the thread from the path only, never from the query. A link to a thread reply therefore skips it and goes to the activity, which reads both. `@v2026.50.0` A link that names a thread and its first message as the message shows the main chat under the title Thread, so a website link to a thread names only the thread.

## Expectations

| ID | Must be true | Level | Evidence | Result |
|---|---|---|---|---|
| X1 | Every website form becomes Reddit's form, and any other address stays untouched | L1 | ChatLinksTest | pass |
| X2 | A copied link names the exact message and is opened again | L3 | Device, message and thread reply | pass |
| X3 | Links from a chat, a post or comment and another app open the native chat | L3 | Device | pass |

## Verification record

API 35, 2026.50.0 `20261228-134331-C5XUuM`, signed in. Pass: I01, I02 and I05 to I10, I12 and I13. Links opened from another app: every form above, an older message in a long chat, a thread, a thread reply and Create chat. A public comment's link to a closed community chat showed Reddit's own "Chat is inaccessible", and Back returned to the comment.

No chat on the test account contains a chat link, and testing sends no messages. Taps inside a chat therefore ran in a temporary build that swapped the address of an existing link: another chat, the open chat (I03, highlighted in place), a thread and a thread reply. The rest of that path was the shipped code.

2026.49.0 `20261228-135458-fb0Kf2` (build 2649001): the website and Reddit forms, a thread, a thread reply, the comment's link, Copy link in a chat and a thread, and an ordinary link in a chat. Build 2649050 is arm64 only, so only its patching and class check ran. Final code on 2026.50.0: `20261228-135441-7zS3yF`.

Not verified: arm64, I08 signed out and a deleted message, a post body with a chat link, and a draft surviving I03.
