package app.tweakbox.patches.reddit.recovery

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.util.registersUsed
import app.tweakbox.patches.reddit.signedout.replaceSignedOutBridge
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val VIEW = "Lapp/tweakbox/extension/reddit/ProfileActivity;"
private const val OBJECT = "Ljava/lang/Object;"

/** Keep the original navigator and query intact for the standard Reddit search action. */
internal fun installProfileSearch() {
    val match = ProfileSearchClickFingerprint.match()
    val click = match.instructionMatches.single()
    val original = (click.instruction as ReferenceInstruction).reference as MethodReference
    val registers = click.instruction.registersUsed.joinToString { "v$it" }
    match.method.replaceInstruction(
        click.index,
        "invoke-static {$registers}, $VIEW->open(${OBJECT}Landroid/content/Context;$OBJECT$OBJECT)V",
    )
    replaceSignedOutBridge(VIEW, "username", locals = 1) {
        """
            check-cast p0, $QUERY
            invoke-virtual {p0}, ${QUERY}->getUserSubreddit()Ljava/lang/String;
            move-result-object v0
            return-object v0
        """
    }
    replaceSignedOutBridge(VIEW, "original", locals = 0) {
        """
            check-cast p0, ${original.definingClass}
            check-cast p2, $QUERY
            check-cast p3, $CORRELATION
            invoke-static {p0, p1, p2, p3}, $original
            return-void
        """
    }
}
