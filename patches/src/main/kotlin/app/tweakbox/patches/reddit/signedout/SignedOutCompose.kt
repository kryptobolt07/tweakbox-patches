package app.tweakbox.patches.reddit.signedout

import app.morphe.patcher.Fingerprint
import app.tweakbox.patches.reddit.chat.ComposeAndroidViewFingerprint

internal const val UI = "Lapp/tweakbox/extension/reddit/SignedOutCompose;"
private const val HOST = "Lcom/reddit/screen/RedditComposeView;"
private const val SENTIMENT = "Lcom/reddit/ui/compose/ds/BadgeSentiment;"
private const val SLOT = "Lkotlin/jvm/functions/Function2;"
private const val CALLBACK = "Lkotlin/jvm/functions/Function1;"

internal fun wireSignedOutCompose() {
    val unit = Fingerprint(definingClass = "Lkotlin/Unit;", name = "<clinit>").match()
        .classDef.fields.single { it.type == "Lkotlin/Unit;" }
    replaceSignedOutBridge(UI, "unit", 1) {
        """
            sget-object v0, $unit
            return-object v0
        """
    }
    replaceSignedOutBridge(UI, "create", 1) {
        """
            new-instance v0, $HOST
            invoke-direct {v0, p0}, $HOST-><init>(Landroid/content/Context;)V
            return-object v0
        """
    }
    replaceSignedOutBridge(UI, "content", 0) {
        """
            check-cast p0, $HOST
            invoke-virtual {p0, p1}, $HOST->setContent($SLOT)V
            return-void
        """
    }
    val badge = Fingerprint(
        strings = listOf("Badge"),
        parameters = listOf("Ljava/lang/String;", "L", SENTIMENT, "Z", "Z", "L", "L", "I", "I"),
        returnType = "V",
    ).originalMethod
    val composer = badge.parameterTypes[6].toString()
    replaceSignedOutBridge(UI, "renderBadge", 9) {
        """
            move-object v0, p0
            const/4 v1, 0
            sget-object v2, $SENTIMENT->Brand:$SENTIMENT
            if-nez p1, :ready
            sget-object v2, $SENTIMENT->Secondary:$SENTIMENT
            :ready
            const/4 v3, 0
            const/4 v4, 0
            const/4 v5, 0
            move-object v6, p2
            check-cast v6, $composer
            const/4 v7, 0
            const/16 v8, 0x3a
            invoke-static/range {v0 .. v8}, $badge
            return-void
        """
    }
    wireSettingsRow(composer)
}

private fun wireSettingsRow(composer: String) {
    val row = Fingerprint(
        parameters = listOf(
            SLOT, "Z", CALLBACK, "L", "Z", SLOT, SLOT, "L", "Lcom/reddit/ui/compose/ds/ListItemSize;",
            "L", SLOT, "Lcom/reddit/ui/compose/ds/ListItemContentInset;", composer, "I", "I", "I",
        ),
        returnType = "V",
    ).originalMethod
    // Supply title, checked state and onCheckedChange. Let Reddit choose the remaining defaults.
    replaceSignedOutBridge(UI, "renderRow", 16) {
        """
            move-object/from16 v0, p0
            move/from16 v1, p1
            move-object/from16 v2, p2
            const/4 v3, 0
            const/4 v4, 0
            const/4 v5, 0
            const/4 v6, 0
            const/4 v7, 0
            const/16 v8, 0
            const/16 v9, 0
            const/16 v10, 0
            const/16 v11, 0
            move-object/from16 v12, p3
            check-cast v12, $composer
            const/16 v13, 0
            const/16 v14, 0
            const/16 v15, 0x1ff8
            invoke-static/range {v0 .. v15}, $row
            return-void
        """
    }
    val label = ComposeAndroidViewFingerprint.originalMethod
    replaceSignedOutBridge(UI, "renderLabel", 6) {
        """
            move-object v0, p0
            const/4 v1, 0
            move-object v2, p1
            move-object v3, p2
            check-cast v3, $composer
            const/4 v4, 0
            const/4 v5, 2
            invoke-static/range {v0 .. v5}, $label
            return-void
        """
    }
}
