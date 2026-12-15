package app.tweakbox.patches.reddit.chat

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.smali.ExternalLabel
import app.tweakbox.patches.shared.Constants.COMPATIBILITY_REDDIT
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

private const val DETAILS = "Lapp/tweakbox/extension/reddit/ChatDetails;"
private const val DIRECT_PAGE = "(Ljava/lang/Object;Ljava/lang/Boolean;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"
private const val GROUP_PAGE = "(Ljava/lang/Object;Ljava/lang/Boolean;Ljava/lang/Object;Ljava/lang/Object;)V"

@Suppress("unused")
val chatDetailsPatch = patch(
    name = "Expanded chat details",
    description = "Turns a chat's settings page into one page with its people, actions, media, links and pins.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_REDDIT)
    // The sections show what search knows.
    dependsOn(chatSearchPatch)

    execute {
        val render = RoomSettingsRenderFingerprint.match()
        val model = render.instructionMatches[2]
        render.method.addInstruction(
            model.index + 1,
            "invoke-static {v${(model.instruction as OneRegisterInstruction).registerA}}, " +
                "$DETAILS->bind(Ljava/lang/Object;)V",
        )

        val room = Fingerprint(definingClass = ROOM_SETTINGS_VIEW_MODEL, name = "<init>").classDef
            .fields.single { it.type == "Ljava/lang/String;" }
        replaceBridge(DETAILS, "room", 1) {
            """
                check-cast p0, $ROOM_SETTINGS_VIEW_MODEL
                iget-object v0, p0, $room
                return-object v0
            """
        }
        replaceBridge(DETAILS, "installed", 1) {
            """
                const/4 v0, 0x1
                return v0
            """
        }
        installEvents()
        installPage(DirectSettingsFingerprint, "renderDirectPage$DIRECT_PAGE", listOf(0, 1, 2, 4, 6))
        installPage(GroupSettingsFingerprint, "renderGroupPage$GROUP_PAGE", listOf(0, 1, 2, 5))
    }
}

/** Every action of Reddit's page, as the events its own rows send. */
private fun installEvents() {
    withValue(MuteChatFingerprint.classDef.type, "newMute", "Z")
    withValue(Fingerprint(strings = listOf("OnPersistentModeChange(newValue=")).classDef.type, "newPersistent", "Z")
    withValue(
        Fingerprint(strings = listOf("OnUserClick(redditUser=")).classDef.type, "newUserClick",
        "Lcom/reddit/matrix/domain/model/RedditUser;",
    )
    singleton(LeaveSettingsFingerprint, "newBack")
    mapOf(
        "OnPinChatClicked" to "newPin",
        "OnUnpinChatClicked" to "newUnpin",
        "OnLeaveButtonPress" to "newLeave",
        "OnRenameButtonPress" to "newRename",
        "OnInviteMembersButtonPress" to "newInvite",
        "OnViewMembersButtonPress" to "newMembers",
        "OnNotificationSettingsPress" to "newNotificationSettings",
    ).forEach { (name, bridge) -> singleton(Fingerprint(strings = listOf(name)), bridge) }
}

private fun withValue(event: String, bridge: String, value: String) {
    val cast = if (value == "Z") "" else "check-cast p0, $value"
    replaceBridge(DETAILS, bridge, 1) {
        """
            $cast
            new-instance v0, $event
            invoke-direct {v0, p0}, $event-><init>($value)V
            return-object v0
        """
    }
}

private fun singleton(fingerprint: Fingerprint, bridge: String) {
    val event = fingerprint.classDef
    val instance = event.fields.single { it.type == event.type && AccessFlags.STATIC.isSet(it.accessFlags) }
    replaceBridge(DETAILS, bridge, 1) {
        """
            sget-object v0, $instance
            return-object v0
        """
    }
}

/**
 * Reddit's page body starts with this check. When the page is on, ours is drawn and Reddit's body returns before it
 * starts its own group, so the two never mix. [arguments] are the parameters passed on, in the bridge's order.
 */
private fun installPage(body: Fingerprint, bridge: String, arguments: List<Int>) {
    val method = body.method
    val moves = arguments.mapIndexed { index, parameter -> "move-object/from16 v$index, p$parameter" }
    val registers = arguments.indices.joinToString(", ") { "v$it" }
    method.addInstructionsWithLabels(
        0,
        """
            invoke-static {}, $DETAILS->replaces()Z
            move-result v0
            if-eqz v0, :native
            ${moves.joinToString("\n")}
            invoke-static {$registers}, $DETAILS->$bridge
            return-void
        """,
        ExternalLabel("native", method.getInstruction(0)),
    )
}
