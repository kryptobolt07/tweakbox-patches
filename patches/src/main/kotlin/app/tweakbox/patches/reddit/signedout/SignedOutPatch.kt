package app.tweakbox.patches.reddit.signedout

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.checkCast
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.readXml
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.findFreeRegister
import app.tweakbox.patches.shared.Constants.COMPATIBILITY_REDDIT
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod

private const val SESSION_EXT = "Lapp/tweakbox/extension/reddit/SignedOutSession;"
private const val ENTRY = "Lapp/tweakbox/extension/reddit/SignedOutEntry;"
private const val SETTINGS_EXT = "Lapp/tweakbox/extension/reddit/SignedOutSettings;"

private const val MATURE_CLASSIFICATION =
    "Lcom/reddit/agegating/domain/model/v2/MatureContentClassification;"

private object SignedOutResources

@Suppress("unused")
val signedOutViewPatch = patch(
    name = "View posts signed out",
    description = "Loads mature posts this account cannot open from Reddit's public signed-out view, view only and inside the normal post screen, and hides the mature banner.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_REDDIT)
    extendWith("extensions/reddit.mpe")

    execute {
        checkNotNull(SignedOutResources::class.java.getResourceAsStream("/reddit/signedout/values/strings.xml")).use { source ->
            readXml(source).use { strings ->
                resourceXml("res/values/strings.xml").use { destination ->
                    strings.elements("string").forEach { destination.root.appendCopy(it) }
                }
            }
        }

        wireSignedOutCompose()
        wireNetworkAndCache()
        wirePostDetailLifecycle()
        wireSessionAndLinks()
        wireMatureBanner()
        wireReplyBar()
        wireSettingsEntry()
    }
}

private fun wireNetworkAndCache() {
    // 1. Install SignedOutInterceptor on every OkHttpClient (Apollo GraphQL + Retrofit REST),
    //    positioned right before Reddit's Cronet transport interceptors (main API + Matrix).
    val mainCronetType = CronetProviderInterceptorFingerprint.match().classDef.type
    val matrixCronetType = (
        (OkHttpClientFinalizeFingerprint.match().instructionMatches[1].instruction as ReferenceInstruction)
            .reference as TypeReference
        ).type
    replaceSignedOutBridge(SESSION_EXT, "isCronetInterceptor", locals = 1) {
        """
            instance-of v0, p0, $mainCronetType
            if-nez v0, :is_cronet
            instance-of v0, p0, $matrixCronetType
            :is_cronet
            return v0
        """
    }
    OkHttpClientBuildFingerprint.match().method.addInstruction(
        0,
        "invoke-static {p0}, $SESSION_EXT->installInterceptor(Lokhttp3/OkHttpClient\$Builder;)V",
    )

    // 2. Route only the operations that name the post on screen. The interceptor replaces a withheld
    //    reply. Once a post is shown signed out, its calls also get NetworkOnly + doNotStore=true, so
    //    the signed-in normalized cache is neither read nor overwritten.
    ApolloCreateCallFingerprint.match().method.addInstructions(
        0,
        """
            move-object/from16 v0, p1
            invoke-static {v0}, $SESSION_EXT->routeFor(Ljava/lang/Object;)Ljava/lang/String;
            move-result-object v1
            if-eqz v1, :host_apollo_call
            move-object/from16 v0, p2
            invoke-static {v0, v1}, $SESSION_EXT->withRoute(Ljava/util/Map;Ljava/lang/String;)Ljava/util/Map;
            move-result-object v0
            move-object/16 p2, v0
            invoke-static {v1}, $SESSION_EXT->isSignedOutRoute(Ljava/lang/String;)Z
            move-result v0
            if-eqz v0, :host_apollo_call
            sget-object v0, Lcom/reddit/graphql/FetchPolicy;->NetworkOnly:Lcom/reddit/graphql/FetchPolicy;
            move-object/16 p5, v0
            const/4 v0, 0x1
            move/16 p7, v0
            const/4 v0, 0x0
            move/16 p8, v0
            move/from16 v0, p9
            const/16 v1, -0xc1
            and-int/2addr v0, v1
            or-int/lit8 v0, v0, 0x20
            move/16 p9, v0
            :host_apollo_call
        """.trimIndent(),
    )

    // 3. Skip the Room cache write for a post shown signed out, so the signed-in feed stays untouched.
    val updateCacheMatch = UpdateCachedLinkFingerprint.match()
    val rightType = ((updateCacheMatch.instructionMatches[2].instruction as ReferenceInstruction).reference as TypeReference).type
    updateCacheMatch.method.addInstructions(
        0,
        """
            move-object/from16 v0, p1
            invoke-static {v0}, $SESSION_EXT->skipsCache(Ljava/lang/Object;)Z
            move-result v0
            if-eqz v0, :host_cache_write
            new-instance v0, $rightType
            const/4 v1, 0x0
            invoke-direct {v0, v1}, $rightType-><init>(Ljava/lang/Object;)V
            return-object v0
            :host_cache_write
        """.trimIndent(),
    )
}

private fun wirePostDetailLifecycle() {
    val initMethod = PostDetailPagerInitFingerprint.match().method
    val superInitIndex = initMethod.instructions.indexOfFirst { it.opcode == Opcode.INVOKE_DIRECT }
    check(superInitIndex >= 0) { "Missing super.<init>(Bundle) in $POST_DETAIL_PAGER_SCREEN" }
    initMethod.addInstruction(
        superInitIndex + 1,
        "invoke-static {p0}, $SESSION_EXT->onScreenCreated(Ljava/lang/Object;)V",
    )

    // Hook attach at index 0 before R8 reuses p0 for a view-tag constant near return-void.
    PostDetailPagerAttachFingerprint.match().method.addInstruction(
        0,
        "invoke-static {p0, p1}, $SESSION_EXT->onScreenAttached(Ljava/lang/Object;Landroid/view/View;)V",
    )

    PostDetailPagerDetachFingerprint.match().method.addInstruction(
        0,
        "invoke-static {p0, p1}, $SESSION_EXT->onScreenDetached(Ljava/lang/Object;Landroid/view/View;)V",
    )
}

private fun wireSessionAndLinks() {
    // Track Session.isLoggedOut() from the first authenticated request.
    OAuthHeaderHelperFingerprint.match().method.addInstruction(
        0,
        "invoke-static {p1}, $ENTRY->observeSession(Ljava/lang/Object;)V",
    )
    replaceSignedOutBridge(ENTRY, "isSessionLoggedOut", locals = 1) {
        """
            check-cast p0, $SESSION
            invoke-interface {p0}, $SESSION->isLoggedOut()Z
            move-result v0
            return v0
        """
    }
    replaceSignedOutBridge(ENTRY, "isLinkPromoted", locals = 1) {
        """
            check-cast p0, $LINK
            invoke-virtual {p0}, $LINK->getPromoted()Z
            move-result v0
            return v0
        """
    }
    replaceSignedOutBridge(ENTRY, "linkId", locals = 1) {
        """
            check-cast p0, $LINK
            invoke-virtual {p0}, $LINK->getId()Ljava/lang/String;
            move-result-object v0
            return-object v0
        """
    }
}

/** Reports a readable mature post as not mature, so Post Detail does not cover it with its banner. */
private fun wireMatureBanner() {
    val classification = PostDetailMatureInputFingerprint.match()
    val args = PostDetailScreenArgumentsFingerprint.match().classDef
    val argsField = classification.classDef.fields.single { it.type == args.type }
    val linkField = args.fields.single { it.type == LINK }
    // Another class reads these, and ART refuses that for a private field only once it runs.
    listOf(argsField, linkField).forEach {
        check(AccessFlags.PUBLIC.isSet(it.accessFlags)) { "$it is not public" }
    }
    replaceSignedOutBridge(SESSION_EXT, "classifierLink", locals = 1) {
        """
            check-cast p0, ${argsField.definingClass}
            iget-object v0, p0, $argsField
            iget-object v0, v0, $linkField
            return-object v0
        """
    }

    val mature = classification.instructionMatches[1]
    val register = (mature.instruction as OneRegisterInstruction).registerA
    val scratch = classification.method.findFreeRegister(mature.index + 1)
    classification.method.addInstructions(
        mature.index + 1,
        """
            invoke-static/range {p0 .. p0}, $SESSION_EXT->hidesMatureBanner(Ljava/lang/Object;)Z
            move-result v$scratch
            if-eqz v$scratch, :tweakbox_mature_classified
            sget-object v$register, $MATURE_CLASSIFICATION->NOT_MATURE:$MATURE_CLASSIFICATION
            :tweakbox_mature_classified
            nop
        """.trimIndent(),
    )
}

/** Disables the reply bar of a post shown signed out, through the state Reddit uses for promoted posts. */
private fun wireReplyBar() {
    val uiState = CommentComposerUiStateFingerprint.match().classDef.type
    val paramsType = CommentComposerParamsFingerprint.match().classDef.type
    val paramsField = Fingerprint(definingClass = COMMENT_COMPOSER_VIEW_MODEL, name = "<init>")
        .classDef.fields.single { it.type == paramsType }
    check(AccessFlags.PUBLIC.isSet(paramsField.accessFlags)) { "$paramsField is not public" }
    replaceSignedOutBridge(SESSION_EXT, "replyBarParams", locals = 1) {
        """
            check-cast p0, $COMMENT_COMPOSER_VIEW_MODEL
            iget-object v0, p0, $paramsField
            return-object v0
        """
    }

    val build = Fingerprint(
        filters = listOf(
            checkCast(COMMENT_COMPOSER_VIEW_MODEL),
            methodCall(definingClass = uiState, name = "<init>"),
        ),
    ).match()
    val viewModel = build.method.instructions[build.instructionMatches[0].index - 1]
    check(viewModel.opcode == Opcode.IGET_OBJECT) { "Reply bar view model is not read from a field" }
    val construct = build.instructionMatches[1]
    val state = (construct.instruction as RegisterRangeInstruction).startRegister
    // Constructor order: this, isLocked, showSpeedReadForLocked, promotedComposerDisabled, ..., label.
    val disabled = state + 3
    val label = state + 9
    val scratch = build.method.findFreeRegister(construct.index)
    build.method.addInstructions(
        construct.index,
        """
            move-object/from16 v$scratch, p0
            iget-object v$scratch, v$scratch, ${(viewModel as ReferenceInstruction).reference}
            invoke-static/range {v$scratch .. v$scratch}, $SESSION_EXT->replyBarNotice(Ljava/lang/Object;)Ljava/lang/String;
            move-result-object v$scratch
            if-eqz v$scratch, :tweakbox_reply_bar_ready
            move-object/from16 v$label, v$scratch
            const/16 v$disabled, 0x1
            :tweakbox_reply_bar_ready
            nop
        """.trimIndent(),
    )
}

/** Adds and removes the Tweakbox entry on UserSettingsScreen through the BaseScreen lifecycle. */
private fun wireSettingsEntry() {
    BaseScreenAttachFingerprint.match().method.addInstruction(
        0,
        "invoke-static {p0, p1}, $SETTINGS_EXT->onScreenAttached(Ljava/lang/Object;Landroid/view/View;)V",
    )
    BaseScreenDetachFingerprint.match().method.addInstruction(
        0,
        "invoke-static {p0, p1}, $SETTINGS_EXT->onScreenDetached(Ljava/lang/Object;Landroid/view/View;)V",
    )
}

internal fun replaceSignedOutBridge(
    owner: String,
    name: String,
    locals: Int,
    smali: () -> String,
) {
    val match = Fingerprint(definingClass = owner, name = name).match()
    val original = match.method
    val replacement = MutableMethod(
        ImmutableMethod(
            owner,
            name,
            original.parameters,
            original.returnType,
            original.accessFlags,
            original.annotations,
            original.hiddenApiRestrictions,
            MutableMethodImplementation(locals + original.parameters.sumOf { if (it.type == "J" || it.type == "D") 2 else 1 }),
        ),
    )
    replacement.addInstructions(0, smali())
    match.classDef.methods.remove(original)
    match.classDef.methods.add(replacement)
}
