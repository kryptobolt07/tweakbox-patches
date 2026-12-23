package app.tweakbox.patches.reddit.recovery

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.classDefForEach
import app.tweakbox.patches.reddit.signedout.replaceSignedOutBridge

private const val FILTERS = "Lapp/tweakbox/extension/reddit/ActivityFilters;"
private const val PAGERS = "Lcom/reddit/feeds/impl/domain/paging/"
private const val REFRESH_TYPE = "Lcom/reddit/feeds/ui/events/FeedRefreshType;"

/**
 * Empties a feed before it reloads for a filter chosen in Feed Options. Reddit's pagers keep their rows until new
 * ones arrive, so a reload that fails would leave rows the filter excludes.
 */
internal fun installFeedRestart() {
    val pagers = mutableListOf<Triple<String, String, String>>()
    classDefForEach { pager ->
        if (!pager.type.startsWith(PAGERS)) return@classDefForEach
        val refresh = pager.methods.filter {
            it.returnType == "V" && it.parameterTypes.map(CharSequence::toString) == listOf(REFRESH_TYPE, "Z")
        }.singleOrNull { pager.methods.any { reset -> reset.name == "reset" && reset.parameterTypes.isEmpty() } }
        val contract = pager.interfaces.singleOrNull()
        if (refresh != null && contract != null) pagers += Triple(pager.type, refresh.name, contract)
    }
    check(pagers.isNotEmpty()) { "No feed pager with a refresh and a reset" }
    val contract = pagers.map { it.third }.distinct().single()
    replaceSignedOutBridge(FILTERS, "emptyFeed", locals = 0) {
        """
            check-cast p0, $contract
            invoke-interface {p0}, $contract->reset()V
            return-void
        """
    }
    pagers.forEach { (type, name, _) ->
        Fingerprint(definingClass = type, name = name, parameters = listOf(REFRESH_TYPE, "Z")).match().method.addInstruction(
            0,
            "invoke-static/range {p0 .. p1}, $FILTERS->beforeRefresh(Ljava/lang/Object;Ljava/lang/Object;)V",
        )
    }
}
