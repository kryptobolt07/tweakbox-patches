package app.tweakbox.patches.reddit.chat

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.newInstance
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.tweakbox.patches.reddit.settings.enablePatch
import app.tweakbox.patches.reddit.settings.tweakboxSettingsPatch
import app.tweakbox.patches.shared.Constants.COMPATIBILITY_REDDIT
import app.tweakbox.patches.shared.body
import app.tweakbox.patches.shared.executeNamed
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val LINKS = "Lapp/tweakbox/extension/reddit/ChatLinks;"
private const val STRING = "Ljava/lang/String;"

/** Receives links from other apps and nearly all links tapped in Reddit. */
private object LinkActivityFingerprint : Fingerprint(
    definingClass = "Lcom/reddit/frontpage/RedditDeepLinkActivity;",
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;"),
)

/** Looks up a link tapped in a chat. A chat link comes back with its room and message, any other with only itself. */
private object ChatLinkLookupFingerprint : Fingerprint(
    returnType = "Ljava/lang/Object;",
    parameters = listOf(STRING, "L"),
    filters = listOf(
        newInstance("Lcom/reddit/matrix/domain/usecases/ResolveChatDeeplinkUseCase\$invoke\$1;"),
    ),
)

private object EventContentFingerprint : Fingerprint(
    definingClass = EVENT,
    filters = listOf(
        string("Event(type="), fieldAccess(type = "Ljava/util/Map;", opcode = Opcode.IGET_OBJECT),
        string(", prevContent="),
    ),
)

@Suppress("unused")
val chatLinksPatch = patch(
    name = "Chat links",
    description = "Opens links to chats and messages in the chat, not the browser, and adds Copy link to chat messages.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_REDDIT)
    extendWith("extensions/reddit.mpe")
    dependsOn(tweakboxSettingsPatch)

    executeNamed("Chat links") {
        LinkActivityFingerprint.method.addInstruction(
            0, "invoke-static/range {p0 .. p0}, $LINKS->route(Landroid/app/Activity;)V",
        )
        openThreadsFromLinks()
        copyMessageLinks()
        enablePatch("chatLinks")
    }
}

/** The lookup drops a link's thread, so it answers "not a chat link" there and Reddit's link activity opens it. */
private fun openThreadsFromLinks() {
    val lookup = ChatLinkLookupFingerprint.method
    val other = lookup.body.instructions.filter { it.opcode == Opcode.INVOKE_DIRECT }
        .map { (it as ReferenceInstruction).reference as MethodReference }.distinct()
        .single { it.name == "<init>" && it.parameterTypes.map(CharSequence::toString) == listOf(STRING) }
    lookup.addInstructionsWithLabels(
        0,
        """
            invoke-static/range {p1 .. p1}, $LINKS->tapped($STRING)$STRING
            move-result-object p1
            invoke-static/range {p1 .. p1}, $LINKS->threaded($STRING)Z
            move-result v0
            if-eqz v0, :reddit
            new-instance v0, ${other.definingClass}
            invoke-direct {v0, p1}, $other
            return-object v0
            :reddit
            nop
        """,
    )
}

private fun copyMessageLinks() {
    val message = VisibleMessageFingerprint.match().instructionMatches
    val timelineEvent = message[1].fieldReference
    val deleted = message[3].fieldReference
    val timeline = TimelineEventFingerprint.match().instructionMatches
    val root = timeline[1].fieldReference
    val eventId = timeline[3].fieldReference
    val roomId = EventMetadataFingerprint.match().instructionMatches[4].fieldReference
    val owner = timelineEvent.definingClass
    val row = installMessageMenu(LINKS, owner)

    fun read(bridge: String, vararg path: Any) = replaceBridge(LINKS, bridge, 0) {
        path.joinToString("\n", "check-cast p0, $owner\n", "\nreturn-object p0") { "iget-object p0, p0, $it" }
    }
    read("room", timelineEvent, root, roomId)
    read("event", timelineEvent, eventId)
    read("content", timelineEvent, root, EventContentFingerprint.match().instructionMatches[1].fieldReference)
    replaceBridge(LINKS, "deleted", 0) {
        """
            check-cast p0, $owner
            iget-boolean p0, p0, $deleted
            return p0
        """
    }
    val label = Fingerprint(
        definingClass = row.definingClass, name = "<init>", parameters = row.parameterTypes.map(CharSequence::toString),
    ).classDef.fields.single { it.type == "I" }
    replaceBridge(LINKS, "label", 0) {
        """
            check-cast p0, ${row.definingClass}
            iget p0, p0, $label
            return p0
        """
    }
}
