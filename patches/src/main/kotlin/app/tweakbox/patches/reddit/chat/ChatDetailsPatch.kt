package app.tweakbox.patches.reddit.chat

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch
import app.tweakbox.patches.shared.Constants.COMPATIBILITY_REDDIT
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val DETAILS = "Lapp/tweakbox/extension/reddit/ChatDetails;"
private const val ACTIONS = "(Ljava/lang/Boolean;Ljava/lang/Object;)V"
private const val SHARED = "(Ljava/lang/Object;)V"

@Suppress("unused")
val chatDetailsPatch = patch(
    name = "Expanded chat details",
    description = "Adds quick actions and a chat's media, pins, links and members to Reddit's chat settings page.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_REDDIT)
    // The sections show what search knows, and open in it.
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
        val mute = MuteChatFingerprint.classDef.type
        replaceBridge(DETAILS, "newMute", 1) {
            """
                new-instance v0, $mute
                invoke-direct {v0, p0}, $mute-><init>(Z)V
                return-object v0
            """
        }
        val leave = LeaveSettingsFingerprint.classDef
        val instance = leave.fields.single { it.type == leave.type && AccessFlags.STATIC.isSet(it.accessFlags) }
        replaceBridge(DETAILS, "newBack", 1) {
            """
                sget-object v0, $instance
                return-object v0
            """
        }

        installDirectDetails()
        installGroupDetails()
    }
}

// Insert the later block first, so the earlier index stays right.
private fun installDirectDetails() {
    val direct = DirectSettingsFingerprint.match()
    val persistent = direct.method.lastCall {
        it.parameterTypes.size == 5 && it.parameterTypes[1].toString() == FUNCTION_1 &&
            it.parameterTypes[4].toString() == "I"
    }
    val last = direct.method.implementation!!.instructions[persistent] as FiveRegisterInstruction
    direct.method.addInstruction(
        persistent + 1,
        "invoke-static {v${last.registerF}}, $DETAILS->renderDirectShared$SHARED",
    )
    val name = direct.instructionMatches[1]
    val registers = name.instruction as FiveRegisterInstruction
    // Reddit is done with the first argument here.
    direct.method.addInstructions(
        name.index + 1,
        """
            move-object/from16 v${registers.registerC}, p1
            invoke-static {v${registers.registerC}, v${registers.registerE}}, $DETAILS->renderDirectActions$ACTIONS
        """,
    )
}

private fun installGroupDetails() {
    val group = GroupSettingsFingerprint.match()
    val end = group.method.lastCall {
        it.parameterTypes.size == 1 && it.parameterTypes[0].toString() == "Z" && it.returnType == "V"
    }
    val composer = (group.method.implementation!!.instructions[end] as FiveRegisterInstruction).registerC
    group.method.addInstruction(end, "invoke-static {v$composer}, $DETAILS->renderGroupShared$SHARED")
    val name = group.instructionMatches[1]
    val first = (name.instruction as RegisterRangeInstruction).startRegister
    // The composer is the fifth argument. The number after it is not needed any more.
    group.method.addInstructions(
        name.index + 1,
        """
            move-object/from16 v${first + 6}, p1
            invoke-static {v${first + 6}, v${first + 5}}, $DETAILS->renderGroupActions$ACTIONS
        """,
    )
}

private fun Method.lastCall(accepts: (MethodReference) -> Boolean): Int =
    implementation!!.instructions.indexOfLast { instruction ->
        ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.let(accepts) == true
    }.also { check(it >= 0) { "Missing call in $this" } }
