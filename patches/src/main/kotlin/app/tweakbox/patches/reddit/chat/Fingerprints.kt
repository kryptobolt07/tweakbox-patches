package app.tweakbox.patches.reddit.chat

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.InstructionLocation.MatchAfterWithin
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.Opcode

internal const val EVENT = "Lorg/matrix/android/sdk/api/session/events/model/Event;"
internal const val TIMELINE_EVENT = "Lorg/matrix/android/sdk/api/session/room/timeline/TimelineEvent;"
internal const val SENDER_INFO = "Lorg/matrix/android/sdk/api/session/room/sender/SenderInfo;"
internal const val MEMBERSHIP = "Lorg/matrix/android/sdk/api/session/room/model/Membership;"
internal const val ROOM_TYPE = "Lcom/reddit/matrix/domain/model/RoomType;"
internal const val MESSAGE_TYPE = "Lcom/reddit/matrix/domain/model/MessageType;"
internal const val FUNCTION_1 = "Lkotlin/jvm/functions/Function1;"
internal const val CHAT_VIEW_MODEL = "Lcom/reddit/matrix/feature/chat/ChatViewModel;"
internal const val COMPOSITION_VIEW_MODEL = "Lcom/reddit/screen/presentation/CompositionViewModel;"

// Compose group keys for the pinned build. The first object field read follows the skip branch.
internal object ChatHeaderActionsFingerprint : Fingerprint(
    returnType = "V",
    filters = listOf(
        literal(0x2968529c),
        methodCall(parameters = listOf("I"), location = MatchAfterImmediately()),
        fieldAccess(opcode = Opcode.IGET_OBJECT),
        literal(-0x5cd57260),
    ),
)

internal object ComposeAndroidViewFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf(FUNCTION_1, "L", FUNCTION_1, "L", "I", "I"),
    filters = listOf(literal(-0x6a521d79)),
)

internal object ChatViewStateFingerprint : Fingerprint(
    filters = listOf(
        string("ChatViewState(session="), nextObjectField(),
        string(", room="), nextObjectField(),
        string(", content="), nextObjectField(),
    ),
)

// The chat event the app sends for its own event_id deep links: scroll to the message and flash it.
internal object ScrollToMessageFingerprint : Fingerprint(
    returnType = "Ljava/lang/String;",
    strings = listOf("ScrollToMessage(eventId="),
)

internal object RoomStateFingerprint : Fingerprint(
    filters = listOf(
        string("RoomSummaryViewState(roomId="), nextObjectField("Ljava/lang/String;"),
        string(", membership="), nextObjectField(MEMBERSHIP),
        string(", roomType="), nextObjectField(ROOM_TYPE),
    ),
)

internal object ContentStateFingerprint : Fingerprint(
    filters = listOf(string("ContentViewState(messages="), nextObjectField("Ljava/util/List;")),
)

internal object VisibleMessageFingerprint : Fingerprint(
    strings = listOf("Message(moderationStatus="),
    filters = listOf(
        string(", timelineEvent="), nextObjectField(TIMELINE_EVENT),
        string(", isRedactedContent="),
        fieldAccess(type = "Z", opcode = Opcode.IGET_BOOLEAN, location = MatchAfterWithin(6)),
    ),
)

internal object MessageBodyFingerprint : Fingerprint(
    classFingerprint = VisibleMessageFingerprint,
    name = "<init>",
    filters = listOf(
        methodCall(name = "getBody", returnType = "Ljava/lang/String;"),
        fieldAccess(type = "Ljava/lang/String;", opcode = Opcode.IPUT_OBJECT, location = MatchAfterWithin(5)),
    ),
)

internal object MessageTypeFingerprint : Fingerprint(
    classFingerprint = VisibleMessageFingerprint,
    returnType = MESSAGE_TYPE,
    filters = listOf(fieldAccess(definingClass = MESSAGE_TYPE, name = "TEXT", opcode = Opcode.SGET_OBJECT)),
)

internal object TimelineEventFingerprint : Fingerprint(
    definingClass = TIMELINE_EVENT,
    filters = listOf(
        string("TimelineEvent(root="), nextObjectField(EVENT),
        string(", eventId="), nextObjectField("Ljava/lang/String;"),
        string(", senderInfo="), nextObjectField(SENDER_INFO),
    ),
)

internal object EventMetadataFingerprint : Fingerprint(
    definingClass = EVENT,
    filters = listOf(
        string(", originServerTs="), nextObjectField("Ljava/lang/Long;"),
        string(", roomId="), nextObjectField("Ljava/lang/String;"),
        fieldAccess(type = "Ljava/lang/String;", opcode = Opcode.IGET_OBJECT, location = MatchAfterImmediately()),
    ),
)

internal object SenderInfoFingerprint : Fingerprint(
    definingClass = SENDER_INFO,
    filters = listOf(
        string("SenderInfo(userId="), nextObjectField("Ljava/lang/String;"),
        fieldAccess(type = "Ljava/lang/String;", opcode = Opcode.IGET_OBJECT, location = MatchAfterImmediately()),
    ),
)

private fun nextObjectField(type: String? = null) =
    fieldAccess(type = type, opcode = Opcode.IGET_OBJECT, location = MatchAfterWithin(7))
