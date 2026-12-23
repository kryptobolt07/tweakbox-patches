package app.tweakbox.patches.reddit.recovery

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.resourceId
import app.morphe.patcher.resourceLiteral
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.tweakbox.patches.reddit.chat.replaceBridge
import app.tweakbox.patches.reddit.settings.COMPOSE
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val NOTICE = "Lapp/tweakbox/extension/reddit/ArchiveNotice;"
private const val FEED_VIEW_MODEL = "Lcom/reddit/feeds/impl/ui/RedditFeedViewModel;"
private const val FEED_TYPE = "Lcom/reddit/feeds/data/FeedType;"
private const val BUTTON_SIZE = "Lcom/reddit/ui/compose/ds/ButtonSize;"
private const val REFERENCE = "Lkotlin/jvm/internal/CallableReference;"
private const val STRING = "Ljava/lang/String;"
private const val FUNCTION0 = "Lkotlin/jvm/functions/Function0;"
private const val FUNCTION1 = "Lkotlin/jvm/functions/Function1;"
private const val FUNCTION2 = "Lkotlin/jvm/functions/Function2;"

/** Every feed's "Let's try that again" state: (event, onEvent, modifier, composer, flags). */
private object FeedErrorFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("L", FUNCTION1, "L", "L", "I"),
    filters = listOf(
        resourceLiteral(ResourceType.STRING, "feed_load_error_title"),
        resourceLiteral(ResourceType.STRING, "feed_load_error_message"),
    ),
)

/** The message a feed shows when a refresh fails. */
private object RefreshErrorFingerprint : Fingerprint(
    definingClass = "Lcom/reddit/feeds/impl/ui/RedditFeedViewModel\$HandleLoadingSideEffects\$3\$1;",
    name = "invokeSuspend",
    filters = listOf(
        fieldAccess(opcode = Opcode.IGET_OBJECT, type = FEED_VIEW_MODEL),
        resourceLiteral(ResourceType.STRING, "error_network_error"),
    ),
)

/** The explanation on a post page that could not load: (reason, modifier, composer, flags). */
private object PostErrorFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("L", "L", "L", "I"),
    filters = listOf(resourceLiteral(ResourceType.STRING, "post_load_error_message_default")),
)

private val MutableMethod.steps get() = instructions.toList()

private fun Any.call() = (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Any.field() = (this as? ReferenceInstruction)?.reference as? FieldReference

/** Lets the extension replace Reddit's own error texts and add a button when an archive is why a page is empty. */
internal fun installArchiveNotice() {
    val feedError = FeedErrorFingerprint.match().method
    wireFeedType()
    wireButton(feedError)
    wireText(feedError)
    hookFeedError(feedError)
    hookRefreshError()
    hookPostError()
}

/**
 * The view model behind a feed's event callback, and its kind of feed by name. The callback is read here because the
 * extension's own build finds no subclass of Kotlin's reference type and drops the check.
 */
private fun wireFeedType() {
    Fingerprint(definingClass = REFERENCE, name = "getBoundReceiver", parameters = emptyList()).match()
    replaceBridge(NOTICE, "screen", 1) {
        """
            instance-of v0, p0, $REFERENCE
            if-nez v0, :bound
            const/4 v0, 0
            return-object v0
            :bound
            check-cast p0, $REFERENCE
            invoke-virtual {p0}, $REFERENCE->getBoundReceiver()Ljava/lang/Object;
            move-result-object v0
            return-object v0
        """
    }
    val field = Fingerprint(definingClass = FEED_VIEW_MODEL, name = "<init>").match().classDef.fields
        .single { it.type == FEED_TYPE }
    check(AccessFlags.PUBLIC.isSet(field.accessFlags)) { "The feed type of $FEED_VIEW_MODEL is not public" }
    replaceBridge(NOTICE, "feedType", 1) {
        """
            instance-of v0, p0, $FEED_VIEW_MODEL
            if-nez v0, :feed
            const/4 v0, 0
            return-object v0
            :feed
            check-cast p0, $FEED_VIEW_MODEL
            iget-object v0, p0, $field
            invoke-virtual {v0}, Ljava/lang/Enum;->name()$STRING
            move-result-object v0
            return-object v0
        """
    }
}

/** Index of the design system button in the error state, whose reference and argument order the bridge reuses. */
private fun buttonIndex(method: MutableMethod) = method.steps.indexOfFirst { step ->
    step.opcode == Opcode.INVOKE_STATIC_RANGE && step.call()?.parameterTypes?.contains(BUTTON_SIZE) == true
}.also { check(it >= 0) { "No button in ${method.name}" } }

private fun wireButton(method: MutableMethod) {
    val button = method.steps[buttonIndex(method)].call()!!
    val types = button.parameterTypes.map { it.toString() }
    val size = types.indexOf(BUTTON_SIZE)
    val look = size - 1
    val composer = types.size - 4
    check(types[0] == FUNCTION0 && types[2] == FUNCTION2 && types.takeLast(3) == listOf("I", "I", "I")) {
        "Unexpected button parameters $types"
    }
    // The look is the last thing the error state reads for its button before the size.
    val primary = method.steps.take(buttonIndex(method)).last {
        it.opcode == Opcode.SGET_OBJECT && it.field()?.let { read -> read.type == read.definingClass && read.type != BUTTON_SIZE } == true
    }.field()!!
    replaceBridge(COMPOSE, "primaryLook", 1) { "sget-object v0, $primary\nreturn-object v0" }
    // Reddit's defaults for everything but the tap, the label, the look and the size.
    val defaults = (0 until composer).filter { it != 0 && it != 2 && it != look && it != size }.sumOf { 1 shl it }
    val fill = types.indices.joinToString("\n") { i ->
        when (i) {
            0 -> "move-object/from16 v0, p1"
            2 -> "move-object/from16 v2, p0"
            size -> "sget-object v$i, $BUTTON_SIZE->Medium:$BUTTON_SIZE"
            look -> "move-object/from16 v$i, p2\ncheck-cast v$i, ${types[i]}"
            composer -> "move-object/from16 v$i, p3\ncheck-cast v$i, ${types[i]}"
            types.lastIndex -> "const/16 v$i, $defaults"
            else -> "const/16 v$i, 0"
        }
    }
    replaceBridge(COMPOSE, "renderButton", types.size) {
        "$fill\ninvoke-static/range {v0 .. v${types.lastIndex}}, $button\nreturn-void"
    }
}

/** Reddit's text with only the string given, so it takes the style and colour around it. */
private fun wireText(method: MutableMethod) {
    val text = method.steps.first { step ->
        val call = step.call()
        step.opcode == Opcode.INVOKE_STATIC_RANGE && call?.returnType == "V" &&
            call.parameterTypes.first().toString() == STRING && call.parameterTypes.size > 15
    }.call()!!
    val types = text.parameterTypes.map { it.toString() }
    val composer = types.size - 4
    check(types.takeLast(3) == listOf("I", "I", "I")) { "Unexpected text parameters $types" }
    var register = 0
    val fill = types.withIndex().joinToString("\n") { (i, type) ->
        val v = register
        val wide = type == "J" || type == "D"
        register += if (wide) 2 else 1
        when {
            i == 0 -> "move-object/from16 v0, p0"
            i == composer -> "move-object/from16 v$v, p1\ncheck-cast v$v, $type"
            i == types.lastIndex -> "const v$v, 0x3fffe"
            wide -> "const-wide/16 v$v, 0"
            else -> "const/16 v$v, 0"
        }
    }
    val last = register - 1
    replaceBridge(COMPOSE, "renderText", register) {
        "$fill\ninvoke-static/range {v0 .. v$last}, $text\nreturn-void"
    }
}

/** After the string of [resource] is read, passes it through the extension. */
private fun replaceString(method: MutableMethod, resource: String, hook: String) {
    val id = resourceId(ResourceType.STRING, resource)
    val steps = method.steps
    val literal = steps.indexOfFirst { (it as? WideLiteralInstruction)?.wideLiteral == id }
    val result = (literal until steps.size).first {
        steps[it].opcode == Opcode.MOVE_RESULT_OBJECT && steps[it - 1].call()?.returnType == STRING
    }
    val register = (steps[result] as OneRegisterInstruction).registerA
    method.addInstructions(
        result + 1,
        """
            invoke-static/range {v$register .. v$register}, $NOTICE->$hook($STRING)$STRING
            move-result-object v$register
        """,
    )
}

private fun hookFeedError(method: MutableMethod) {
    val index = buttonIndex(method)
    val call = method.steps[index] as RegisterRangeInstruction
    val click = call.startRegister
    val composer = click + method.steps[index].call()!!.parameterTypes.size - 4
    method.addInstruction(
        index + 1,
        "invoke-static/range {v$composer .. v$composer}, $NOTICE->offer(Ljava/lang/Object;)V",
    )
    method.addInstructions(
        index,
        """
            invoke-static/range {v$click .. v$click}, $NOTICE->retry(Ljava/lang/Object;)Ljava/lang/Object;
            move-result-object v$click
            check-cast v$click, $FUNCTION0
        """,
    )
    replaceString(method, "feed_load_error_message", "message")
    replaceString(method, "feed_load_error_title", "title")
    val title = resourceId(ResourceType.STRING, "feed_load_error_title")
    val literal = method.steps.indexOfFirst { (it as? WideLiteralInstruction)?.wideLiteral == title }
    val read = method.steps[literal + 1]
    check(read.call()?.returnType == STRING && read is FiveRegisterInstruction) { "The error title is read differently" }
    method.addInstruction(
        literal,
        "invoke-static/range {v${read.registerC} .. v${read.registerC}}, $NOTICE->gap(Ljava/lang/Object;)V",
    )
    method.addInstruction(0, "invoke-static/range {p1 .. p1}, $NOTICE->enter(Ljava/lang/Object;)V")
}

private fun hookRefreshError() {
    val match = RefreshErrorFingerprint.match()
    val method = match.method
    val (read, literal) = match.instructionMatches.map { it.index }
    val screen = (method.steps[read] as TwoRegisterInstruction).registerA
    val id = (method.steps[literal] as OneRegisterInstruction).registerA
    method.addInstructions(
        literal + 1,
        "invoke-static/range {v$id .. v$id}, $NOTICE->refreshMessage(I)I\nmove-result v$id",
    )
    method.addInstruction(
        read + 1,
        "invoke-static/range {v$screen .. v$screen}, $NOTICE->refreshFailed(Ljava/lang/Object;)V",
    )
}

private fun hookPostError() {
    val method = PostErrorFingerprint.match().method
    val text = method.steps.withIndex().last { (_, step) ->
        step.opcode == Opcode.INVOKE_STATIC_RANGE && step.call()?.returnType == "V" &&
            step.call()!!.parameterTypes.size > 15
    }.index
    val types = method.steps[text].call()!!.parameterTypes.map { it.toString() }
    val composer = (method.steps[text] as RegisterRangeInstruction).startRegister +
        types.dropLast(4).sumOf { if (it == "J" || it == "D") 2 else 1 as Int }
    method.addInstruction(
        text + 1,
        "invoke-static/range {v$composer .. v$composer}, $NOTICE->postActions(Ljava/lang/Object;)V",
    )
    // Every reason's own string, read through Compose's stringResource(composer, id).
    val steps = method.steps
    (1 until text).filter { i ->
        val call = steps[i - 1].call()
        steps[i].opcode == Opcode.MOVE_RESULT_OBJECT && call?.returnType == STRING &&
            call.parameterTypes.lastOrNull()?.toString() == "I"
    }.also { check(it.isNotEmpty()) { "No explanation in ${method.name}" } }.reversed().forEach { i ->
        val register = (steps[i] as OneRegisterInstruction).registerA
        method.addInstructions(
            i + 1,
            """
                invoke-static/range {v$register .. v$register}, $NOTICE->postMessage($STRING)$STRING
                move-result-object v$register
            """,
        )
    }
}
