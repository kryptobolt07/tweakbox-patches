package app.tweakbox.patches.reddit.chat

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.literal
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PEOPLE = "Lapp/tweakbox/extension/reddit/ChatPeople;"
private const val MEMBER = "Lapp/tweakbox/extension/reddit/ChatPeople\$Member;"
private const val AVATAR = "Lcom/reddit/ui/AvatarView;"

internal data class NavigatorBinding(
    val navigatorType: String,
    val route: MethodReference,
)

internal fun installChatPeople(fields: Iterable<Field>, session: String): NavigatorBinding {
    val observer = JoinedMembersFingerprint.match().instructionMatches
    val joined = observer[1].fieldReference
    val pinned = PinnedMessagesObserverFingerprint.match().instructionMatches[1].fieldReference
    val repo = Fingerprint(definingClass = joined.definingClass, name = "<init>").classDef
    val repository = fields.single { it.type in repo.interfaces }
    val level = PowerLevelFingerprint.originalMethod
    val state = Fingerprint(
        definingClass = CHAT_VIEW_MODEL,
        strings = listOf("m.relates_to", "m.thread"),
        returnType = "Ljava/lang/Object;",
    ).originalMethod
    // The room state reads a flow through Compose, then casts its value to the power-level wrapper.
    val refs = state.implementation!!.instructions.filterIsInstance<ReferenceInstruction>().map { it.reference }
    val levels = refs.windowed(4).filter { window ->
        (window.first() as? FieldReference)?.type == joined.type &&
            (window.last() as? TypeReference)?.type == level.definingClass
    }.map { it.first() as FieldReference }.distinct().single()
    for ((name, flow) in listOf("joined" to joined, "pinned" to pinned, "levels" to levels)) {
        val cast = if (name == "joined" || name == "pinned") "check-cast v0, Ljava/util/List;" else ""
        replaceBridge(PEOPLE, name, 1) {
            """
                check-cast p0, $CHAT_VIEW_MODEL
                iget-object v0, p0, $repository
                check-cast v0, ${flow.definingClass}
                iget-object v0, v0, $flow
                invoke-virtual {v0}, ${flow.type}->getValue()Ljava/lang/Object;
                move-result-object v0
                $cast
                return-object v0
            """
        }
    }
    val member = MemberFingerprint.match().instructionMatches
    val membership = member[1].fieldReference
    replaceBridge(PEOPLE, "member", 5) {
        """
            check-cast p0, ${membership.definingClass}
            iget-object v1, p0, $membership
            sget-object v0, $MEMBERSHIP->JOIN:$MEMBERSHIP
            if-ne v0, v1, :skip
            iget-object v1, p0, ${member[3].fieldReference}
            if-eqz v1, :skip
            iget-object v2, p0, ${member[5].fieldReference}
            iget-object v3, p0, ${member[7].fieldReference}
            const/4 v4, 0x0
            if-eqz p1, :create
            check-cast p1, ${level.definingClass}
            invoke-virtual {p1, v1}, $level
            move-result v4
            :create
            new-instance v0, $MEMBER
            invoke-direct {v0, v1, v2, v3, v4}, $MEMBER-><init>(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;I)V
            return-object v0
            :skip
            const/4 v0, 0x0
            return-object v0
        """
    }
    val open = ProfileFingerprint.originalMethod
    val navigator = fields.single { it.type == open.definingClass }
    replaceBridge(PEOPLE, "profile", 1) {
        """
            check-cast p0, $CHAT_VIEW_MODEL
            iget-object v0, p0, $navigator
            invoke-virtual {v0, p1, p2}, $open
            return-void
        """
    }
    val route = Fingerprint(
        definingClass = navigator.type,
        parameters = listOf(
            "Ljava/lang/String;", "Ljava/lang/String;", "Ljava/lang/String;", "Z", "Z",
            "Lcom/reddit/matrix/analytics/MatrixAnalytics\$ChatViewSource;",
        ),
        returnType = "V",
    ).originalMethod
    installCacheReader()
    installImages(session)
    return NavigatorBinding(navigator.type, route)
}

/**
 * Cache-only Glide image loader and cancellation bridge operating directly on a single ImageView.
 * Guarantees strictly one exclusive src state (placeholder, loaded bitmap, or fallback) with no flip or double Snoo.
 */
private fun installImages(session: String) {
    val loader = Fingerprint(
        definingClass = AVATAR,
        parameters = listOf(AVATAR, "Ljava/lang/String;", "I"),
        returnType = "V",
    ).match()
    val loaderCalls = loader.originalMethod.implementation!!.instructions
        .filterIsInstance<ReferenceInstruction>()
        .mapNotNull { it.reference as? MethodReference }

    // Glide.with(Context) -> RequestManager
    val glideWith = loaderCalls.first {
        it.parameterTypes == listOf("Landroid/content/Context;") &&
            it.definingClass != "Landroid/view/View;" &&
            it.returnType != "V"
    }
    val requestManagerType = glideWith.returnType
    // RequestManager.load(String) -> RequestBuilder
    val glideLoad = loaderCalls.first {
        it.definingClass == requestManagerType && it.parameterTypes == listOf("Ljava/lang/String;")
    }
    val requestBuilderType = glideLoad.returnType
    // BaseRequestOptions.circleCrop() -> BaseRequestOptions
    val circleCrop = loaderCalls.first {
        it.parameterTypes.isEmpty() && it.returnType == it.definingClass
    }
    val baseOptionsType = circleCrop.definingClass
    val placeholderRes = Fingerprint(
        definingClass = baseOptionsType,
        parameters = listOf("I"),
        returnType = baseOptionsType,
        filters = listOf(literal(0x80), literal(-0x41)),
    ).originalMethod
    val errorRes = Fingerprint(
        definingClass = baseOptionsType,
        parameters = listOf("I"),
        returnType = baseOptionsType,
        filters = listOf(literal(0x20), literal(-0x11)),
    ).originalMethod
    val intoImageView = Fingerprint(
        definingClass = requestBuilderType,
        parameters = listOf("Landroid/widget/ImageView;"),
    ).originalMethod

    // Extract Glide clear target (View -> Target) and RequestManager.clear(Target) from AvatarView's clear helper.
    val avatarClass = loader.classDef
    val clearMethod = avatarClass.methods.single { method ->
        method.parameterTypes.isEmpty() && method.returnType == "V" &&
            method.implementation?.instructions?.any {
                ((it as? ReferenceInstruction)?.reference as? MethodReference)?.definingClass == requestManagerType
            } == true
    }
    val clearInsns = clearMethod.implementation!!.instructions.toList()
    val clearTargetInit = clearInsns.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
        .first { it.name == "<init>" && it.parameterTypes == listOf("Landroid/view/View;") }
    val clearTargetType = clearTargetInit.definingClass
    val glideClear = clearInsns.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
        .first { it.definingClass == requestManagerType && it.parameterTypes.size == 1 && it.returnType == "V" }

    val resolve = AvatarUrlFingerprint.originalMethod
    check(resolve.parameterTypes.first().toString() == session)

    replaceBridge(PEOPLE, "clearImage", 2) {
        """
            invoke-virtual {p0}, Landroid/view/View;->getContext()Landroid/content/Context;
            move-result-object v0
            invoke-static {v0}, $glideWith
            move-result-object v0
            new-instance v1, $clearTargetType
            invoke-direct {v1, p0}, $clearTargetInit
            invoke-virtual {v0, v1}, $glideClear
            return-void
        """
    }

    replaceBridge(PEOPLE, "loadImage", 2) {
        """
            if-eqz p2, :done
            const-string v0, "mxc://"
            invoke-virtual {p2, v0}, Ljava/lang/String;->startsWith(Ljava/lang/String;)Z
            move-result v0
            if-eqz v0, :request
            if-nez p1, :resolve
            goto :done
            :resolve
            check-cast p1, $session
            invoke-static {p1, p2, p3}, $resolve
            move-result-object p2
            if-nez p2, :request
            goto :done
            :request
            invoke-virtual {p0}, Landroid/view/View;->getContext()Landroid/content/Context;
            move-result-object v0
            invoke-static {v0}, $glideWith
            move-result-object v0
            invoke-virtual {v0, p2}, $glideLoad
            move-result-object v0
            if-eqz p5, :after_circle
            invoke-virtual {v0}, $circleCrop
            move-result-object v0
            :after_circle
            if-eqz p4, :into
            invoke-virtual {v0, p4}, $placeholderRes
            move-result-object v0
            invoke-virtual {v0, p4}, $errorRes
            move-result-object v0
            :into
            check-cast v0, $requestBuilderType
            invoke-virtual {v0, p0}, $intoImageView
            :done
            return-void
        """
    }
}
