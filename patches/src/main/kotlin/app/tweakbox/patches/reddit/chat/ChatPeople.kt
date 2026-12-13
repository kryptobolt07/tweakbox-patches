package app.tweakbox.patches.reddit.chat

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.literal
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod

private const val PEOPLE = "Lapp/tweakbox/extension/reddit/ChatPeople;"
private const val MEMBER = "Lapp/tweakbox/extension/reddit/ChatPeople\$Member;"
private const val AVATAR = "Lcom/reddit/ui/AvatarView;"

internal fun installChatPeople(fields: Iterable<Field>, session: String) {
    val observer = JoinedMembersFingerprint.match().instructionMatches
    val joined = observer[1].fieldReference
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
    for ((name, flow) in listOf("joined" to joined, "levels" to levels)) {
        val cast = if (name == "joined") "check-cast v0, Ljava/util/List;" else ""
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
        parameters = listOf("Ljava/lang/String;", "Ljava/lang/String;", "Ljava/lang/String;", "Z", "Z",
            "Lcom/reddit/matrix/analytics/MatrixAnalytics\$ChatViewSource;"),
        returnType = "V",
    ).originalMethod
    val source = route.parameterTypes.last()
    replaceBridge(PEOPLE, "conversation", 7) {
        """
            check-cast p0, $CHAT_VIEW_MODEL
            iget-object v0, p0, $navigator
            move-object v1, p1
            const/4 v2, 0x0
            move-object v3, p2
            const/4 v4, 0x0
            const/4 v5, 0x0
            sget-object v6, $source->AllChats:$source
            invoke-virtual/range {v0 .. v6}, $route
            return-void
        """
    }
    installCacheReader()
    installAvatars(session)
}

private fun installAvatars(session: String) {
    val loader = Fingerprint(
        definingClass = AVATAR,
        parameters = listOf(AVATAR, "Ljava/lang/String;", "I"),
        returnType = "V",
    ).match()
    val original = loader.originalMethod
    val instructions = original.implementation!!.instructions.toList()
    val optionsIndex = instructions.indexOfFirst {
        val method = (it as? ReferenceInstruction)?.reference as? MethodReference
        method != null && method.parameterTypes.isEmpty() && method.returnType == method.definingClass
    }
    check(optionsIndex >= 0)
    val options = (instructions[optionsIndex] as ReferenceInstruction).reference as MethodReference
    val result = (instructions[optionsIndex + 1] as OneRegisterInstruction).registerA
    val cacheOnly = Fingerprint(
        definingClass = options.definingClass,
        parameters = emptyList(),
        returnType = options.returnType,
        filters = listOf(literal(0x80000)),
    ).originalMethod
    // Reuse Reddit's exact Glide transformations in a separate cache-only entry point.
    val cached = MutableMethod(
        ImmutableMethod(
            AVATAR, "patch_cachedAvatar", original.parameters, original.returnType, original.accessFlags,
            original.annotations, original.hiddenApiRestrictions, MutableMethodImplementation(original.implementation!!),
        ),
    )
    cached.addInstruction(optionsIndex + 2, "invoke-virtual {v$result}, $cacheOnly")
    loader.classDef.methods.add(cached)
    val resolve = AvatarUrlFingerprint.originalMethod
    check(resolve.parameterTypes.first().toString() == session)
    replaceBridge(PEOPLE, "avatar", 1) {
        """
            new-instance v0, $AVATAR
            invoke-direct {v0, p0}, $AVATAR-><init>(Landroid/content/Context;)V
            return-object v0
        """
    }
    replaceBridge(PEOPLE, "load", 1) {
        """
            check-cast p0, $AVATAR
            if-eqz p2, :bind
            const-string v0, "mxc://"
            invoke-virtual {p2, v0}, Ljava/lang/String;->startsWith(Ljava/lang/String;)Z
            move-result v0
            if-eqz v0, :bind
            check-cast p1, $session
            invoke-static {p1, p2, p3}, $resolve
            move-result-object p2
            :bind
            const/4 v0, 0x0
            invoke-static {p0, p2, v0}, $cached
            return-void
        """
    }
}
