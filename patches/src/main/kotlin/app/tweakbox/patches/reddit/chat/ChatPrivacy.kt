package app.tweakbox.patches.reddit.chat

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.string
import app.morphe.patcher.util.findFreeRegister
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.Opcode

private const val PRIVACY = "Lapp/tweakbox/extension/reddit/ChatPrivacy;"

private object SendTypingFingerprint : Fingerprint(
    definingClass = "Lorg/matrix/android/sdk/internal/session/room/typing/DefaultSendTypingTask\$execute\$2;",
    name = "invokeSuspend",
    parameters = listOf("Ljava/lang/Object;"),
    returnType = "Ljava/lang/Object;",
    filters = listOf(
        fieldAccess(definingClass = "Lkotlin/Unit;", opcode = Opcode.SGET_OBJECT),
    ),
)

private object SendReadMarkersFingerprint : Fingerprint(
    definingClass = "Lorg/matrix/android/sdk/internal/session/room/read/DefaultSetReadMarkersTask\$execute\$5;",
    name = "invokeSuspend",
    parameters = listOf("Ljava/lang/Object;"),
    returnType = "Ljava/lang/Object;",
    filters = listOf(
        string("m.fully_read"),
        methodCall(
            parameters = listOf(
                "Ljava/lang/String;",
                "Ljava/lang/String;",
                "Ljava/lang/String;",
                "Lorg/matrix/android/sdk/internal/session/room/read/ReadBody;",
                "L",
            ),
            returnType = "Ljava/lang/Object;",
        ),
        methodCall(
            parameters = listOf("Ljava/lang/String;", "Ljava/util/Map;", "L"),
            returnType = "Ljava/lang/Object;",
        ),
        fieldAccess(definingClass = "Lkotlin/Unit;", opcode = Opcode.SGET_OBJECT),
    ),
)

internal fun installChatPrivacy() {
    val typing = SendTypingFingerprint.match()
    val typingUnit = typing.instructionMatches.single().fieldReference
    typing.method.addInstructions(
        0,
        """
            invoke-static {}, $PRIVACY->blockTyping()Z
            move-result v0
            if-eqz v0, :tweakbox_allow_typing
            sget-object v0, $typingUnit
            return-object v0
            :tweakbox_allow_typing
            nop
        """,
    )

    val readMarkers = SendReadMarkersFingerprint.match()
    val receiptCall = readMarkers.instructionMatches[1]
    val markersCall = readMarkers.instructionMatches[2]
    val unitField = readMarkers.instructionMatches[3].fieldReference
    val markersReg = markersCall.instruction.registersUsed[2]
    val typeReg = receiptCall.instruction.registersUsed[2]
    val scratch = readMarkers.method.findFreeRegister(receiptCall.index)

    // Insert bottom-to-top so receiptCall.index stays valid.
    readMarkers.method.addInstructions(
        markersCall.index,
        """
            invoke-static/range {v$markersReg .. v$markersReg}, $PRIVACY->filterMarkers(Ljava/util/Map;)Ljava/util/Map;
            move-result-object v$markersReg
            if-nez v$markersReg, :tweakbox_send_markers
            sget-object v$markersReg, $unitField
            return-object v$markersReg
            :tweakbox_send_markers
            nop
        """,
    )
    readMarkers.method.addInstructions(
        receiptCall.index,
        """
            invoke-static/range {v$typeReg .. v$typeReg}, $PRIVACY->blockReceiptType(Ljava/lang/String;)Z
            move-result v$scratch
            if-eqz v$scratch, :tweakbox_send_receipt
            sget-object v$scratch, $unitField
            return-object v$scratch
            :tweakbox_send_receipt
            nop
        """,
    )
}
