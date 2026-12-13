package app.tweakbox.patches.reddit.signedout

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.readXml
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.findFreeRegister
import app.tweakbox.patches.shared.Constants.COMPATIBILITY_REDDIT
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod

private const val SESSION_EXT = "Lapp/tweakbox/extension/reddit/SignedOutSession;"
private const val ENTRY = "Lapp/tweakbox/extension/reddit/SignedOutEntry;"
private const val SETTINGS_EXT = "Lapp/tweakbox/extension/reddit/SignedOutSettings;"

private object SignedOutResources

@Suppress("unused")
val signedOutViewPatch = patch(
    name = "View posts signed out",
    description = "Opens mature posts in Reddit's signed-out view with an anonymous token, without the mature overlay, and allows commenting with the signed-in account.",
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

        wireNativeNetworkAndCache()
        wirePostDetailLifecycle()
        wireLinkBridges()
        wireSettingsAndAutoMature()
    }
}

private fun wireNativeNetworkAndCache() {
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

    // 2. Force Apollo GraphQL calls to NetworkOnly + doNotStore=true while viewing signed out
    //    so signed-in normalized cache is neither read nor overwritten.
    ApolloCreateCallFingerprint.match().method.addInstructions(
        0,
        """
            invoke-static {}, $SESSION_EXT->isActive()Z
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

    // 3. Force ONLY_NETWORK when loading a post inside signed-out Post Detail so cached signed-in
    //    data is never shown in place of the live public response.
    LinkStreamByIdWithStrategyFingerprint.match().method.addInstructions(
        0,
        """
            invoke-static {}, $SESSION_EXT->isActive()Z
            move-result v0
            if-eqz v0, :host_strategy
            sget-object p3, $LINK_REQUEST_STRATEGY->ONLY_NETWORK:$LINK_REQUEST_STRATEGY
            :host_strategy
        """.trimIndent(),
    )

    // 4. Skip Room post-cache writes while viewing signed out so the signed-in feed stays untouched.
    val updateCacheMatch = UpdateCachedLinkFingerprint.match()
    val rightType = ((updateCacheMatch.instructionMatches[2].instruction as ReferenceInstruction).reference as TypeReference).type
    updateCacheMatch.method.addInstructions(
        0,
        """
            invoke-static {}, $SESSION_EXT->isActive()Z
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

private fun wireLinkBridges() {
    // Session and Link readers used by the automatic mature-post routing. The manual
    // three-dot "View signed out" entry point has been removed, so no overflow-menu
    // bridges are needed.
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

    replaceSignedOutBridge(ENTRY, "isLinkOver18", locals = 1) {
        """
            check-cast p0, $LINK
            invoke-virtual {p0}, $LINK->getOver18()Z
            move-result v0
            return v0
        """
    }
}


private fun wireSettingsAndAutoMature() {
    // 1. Attach/detach the Tweakbox Settings button on UserSettingsScreen via BaseScreen lifecycle.
    BaseScreenAttachFingerprint.match().method.addInstruction(
        0,
        "invoke-static {p0, p1}, $SETTINGS_EXT->onScreenAttached(Ljava/lang/Object;Landroid/view/View;)V",
    )
    BaseScreenDetachFingerprint.match().method.addInstruction(
        0,
        "invoke-static {p0, p1}, $SETTINGS_EXT->onScreenDetached(Ljava/lang/Object;Landroid/view/View;)V",
    )

    // 2. Track Session.isLoggedOut() from the first authenticated request so auto-open works before any ⋯ tap.
    OAuthHeaderHelperFingerprint.match().method.addInstruction(
        0,
        "invoke-static {p1}, $ENTRY->observeSession(Ljava/lang/Object;)V",
    )

    // 3. Layer 1 (zero-flash): arm signed-out mode before PostDetailPagerScreen is instantiated for mature Links.
    val feedOpenMatch = FeedOpenPostDetailFingerprint.match()
    val readFeedLinkMethod = (feedOpenMatch.instructionMatches[0].instruction as ReferenceInstruction)
        .reference as MethodReference
    replaceSignedOutBridge(SESSION_EXT, "readFeedLinkFromParams", locals = 1) {
        """
            check-cast p0, ${readFeedLinkMethod.definingClass}
            invoke-virtual {p0}, $readFeedLinkMethod
            move-result-object v0
            return-object v0
        """
    }
    feedOpenMatch.method.addInstructions(
        0,
        """
            move-object/from16 v0, p1
            move-object/from16 v1, p14
            invoke-static {v0, v1}, $SESSION_EXT->maybeArmForFeedLink(Landroid/content/Context;Ljava/lang/Object;)Z
            move-result v0
            if-eqz v0, :host_feed_open
            const/4 v0, 0x0
            move-object/16 p14, v0
            :host_feed_open
        """.trimIndent(),
    )

    NavigatorCreatePostDetailFingerprint.match().method.addInstructions(
        0,
        """
            const/4 v0, 0x0
            move-object/from16 v1, p1
            invoke-static {v0, v1}, $SESSION_EXT->maybeArmForMatureLink(Landroid/content/Context;Ljava/lang/Object;)Z
        """.trimIndent(),
    )

    NavigatorPushLinkPostDetailFingerprint.match().method.addInstructions(
        0,
        """
            move-object/from16 v0, p1
            move-object/from16 v1, p2
            invoke-static {v0, v1}, $SESSION_EXT->maybeArmForMatureLink(Landroid/content/Context;Ljava/lang/Object;)Z
        """.trimIndent(),
    )

    // 4. Layer 2 (fallback for deep links / notifications / search-by-ID / signed-in age error):
    //    replace the attached normal PostDetailPagerScreen in-place with a signed-out instance when
    //    Post Detail hits either MatureContentClassification.MATURE or the age/mature load error.
    //    While auto-open is on the classification is reported as not mature as well, so the mature
    //    overlay never flashes on the outgoing screen during the swap.
    val matureInputMatch = PostDetailMatureInputFingerprint.match()
    val matureClassify = matureInputMatch.instructionMatches[1]
    val matureClassifyReg = (matureClassify.instruction as OneRegisterInstruction).registerA
    val matureScratch = matureInputMatch.method.findFreeRegister(matureClassify.index + 1)
    matureInputMatch.method.addInstructions(
        matureClassify.index + 1,
        """
            invoke-static {}, $SESSION_EXT->shouldSuppressMature()Z
            move-result v$matureScratch
            if-eqz v$matureScratch, :tweakbox_mature_classified
            sget-object v$matureClassifyReg, Lcom/reddit/agegating/domain/model/v2/MatureContentClassification;->NOT_MATURE:Lcom/reddit/agegating/domain/model/v2/MatureContentClassification;
            :tweakbox_mature_classified
            invoke-static {}, $SESSION_EXT->onMatureContentDetectedInPostDetail()V
            nop
        """.trimIndent(),
    )

    val loadFailedAgeMatch = PostDetailLoadFailedAgeFingerprint.match()
    loadFailedAgeMatch.method.addInstruction(
        loadFailedAgeMatch.instructionMatches[3].index,
        "invoke-static {}, $SESSION_EXT->onMatureContentDetectedInPostDetail()V",
    )

    val loadErrorUiMatch = PostLoadErrorAgeFingerprint.match()
    loadErrorUiMatch.method.addInstruction(
        loadErrorUiMatch.instructionMatches[0].index + 1,
        "invoke-static {}, $SESSION_EXT->onPostErrorComposed()V",
    )

    val replaceMatch = PostDetailReplaceInPlaceFingerprint.match()
    val bundleField = (replaceMatch.instructionMatches[1].instruction as ReferenceInstruction).reference as FieldReference
    val listingTypeField = (replaceMatch.instructionMatches[2].instruction as ReferenceInstruction).reference as FieldReference
    val getReferrerMethod = (replaceMatch.instructionMatches[3].instruction as ReferenceInstruction).reference as MethodReference
    val setReferrerMethod = (replaceMatch.instructionMatches[5].instruction as ReferenceInstruction).reference as MethodReference
    val replaceScreenMethod = (replaceMatch.instructionMatches[6].instruction as ReferenceInstruction).reference as MethodReference

    replaceSignedOutBridge(SESSION_EXT, "replacePostDetailScreen", locals = 4) {
        """
            check-cast p1, $POST_DETAIL_PAGER_SCREEN
            iget-object v0, p1, $bundleField
            iget-object v1, p1, $listingTypeField
            invoke-virtual {p1}, $getReferrerMethod
            move-result-object v2
            new-instance v3, $POST_DETAIL_PAGER_SCREEN
            invoke-direct {v3, v0}, $POST_DETAIL_PAGER_SCREEN-><init>(Landroid/os/Bundle;)V
            iput-object v1, v3, $listingTypeField
            invoke-virtual {v3, v2}, $setReferrerMethod
            invoke-static {p0, v3}, $replaceScreenMethod
            return-void
        """
    }
}

private fun replaceSignedOutBridge(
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
