package app.tweakbox.patches.reddit.recovery

import app.morphe.patcher.Fingerprint

internal object SearchPostsFingerprint : Fingerprint(
    name = "name",
    parameters = emptyList(),
    returnType = "Ljava/lang/String;",
    strings = listOf("SearchPosts"),
)

internal object SearchCommentsFingerprint : Fingerprint(
    name = "name",
    parameters = emptyList(),
    returnType = "Ljava/lang/String;",
    strings = listOf("SearchComments"),
)

internal const val QUERY = "Lcom/reddit/domain/model/search/Query;"
internal const val CORRELATION = "Lcom/reddit/domain/model/search/SearchCorrelation;"

internal object ProfileSearchClickFingerprint : Fingerprint(
    definingClass = "Lcom/reddit/profile/model/detailspage/handler/OnSearchClickEventHandler\$handleEvent\$2\$1;",
    name = "invokeSuspend",
    filters = listOf(
        app.morphe.patcher.methodCall(
            parameters = listOf("L", "Landroid/content/Context;", QUERY, CORRELATION),
            returnType = "V",
        ),
    ),
)
