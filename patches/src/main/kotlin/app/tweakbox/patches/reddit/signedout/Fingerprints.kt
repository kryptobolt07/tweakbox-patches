package app.tweakbox.patches.reddit.signedout

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.newInstance
import app.morphe.patcher.opcode
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

internal const val SESSION = "Lcom/reddit/session/Session;"
internal const val LINK = "Lcom/reddit/domain/model/Link;"
internal const val POST_DETAIL_PAGER_SCREEN =
    "Lcom/reddit/frontpage/presentation/listing/linkpager/refactor/PostDetailPagerScreen;"
internal const val COMMENT_COMPOSER_VIEW_MODEL =
    "Lcom/reddit/comments/elements/composer/CommentComposerElementViewModel;"
internal const val BASE_SCREEN = "Lcom/reddit/screen/BaseScreen;"

/** Builds every OkHttpClient across Reddit (Apollo GraphQL, Retrofit REST, and Cronet clients). */
internal object OkHttpClientBuildFingerprint : Fingerprint(
    definingClass = "Lokhttp3/OkHttpClient\$Builder;",
    name = "build",
    parameters = emptyList(),
    returnType = "Lokhttp3/OkHttpClient;",
)

/** Resolves Reddit's main Cronet transport interceptor class (`CronetProviderInterceptor`). */
internal object CronetProviderInterceptorFingerprint : Fingerprint(
    parameters = emptyList(),
    returnType = "Ljava/lang/String;",
    strings = listOf("CronetProviderInterceptor"),
)

/** Resolves Reddit's Matrix Cronet transport interceptor class from the OkHttpClient builder finalizer. */
internal object OkHttpClientFinalizeFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf("Lokhttp3/OkHttpClient\$Builder;"),
    filters = listOf(
        methodCall(definingClass = "Lokhttp3/OkHttpClient\$Builder;", name = "interceptors"),
        opcode(Opcode.INSTANCE_OF),
        methodCall(definingClass = "Ljava/util/List;", name = "removeAll"),
        methodCall(definingClass = "Lokhttp3/OkHttpClient\$Builder;", name = "addInterceptor"),
    ),
)

/** Central Apollo GraphQL call factory (`ApolloGraphQlCallFactory`) where `FetchPolicy` and `doNotStore` are applied. */
internal object ApolloCreateCallFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "Lcom/apollographql/apollo/a;",
    strings = listOf("android_trace_seq_network_sample_rate", "memory-cache-only", "__REQUEST_TAG_"),
)

/** Writes a fetched `Link` into the local Room cache (`RedditLinkRepository.updateCachedLink`). */
internal object UpdateCachedLinkFingerprint : Fingerprint(
    returnType = "Ljava/lang/Object;",
    parameters = listOf(LINK, "Lkotlin/coroutines/jvm/internal/ContinuationImpl;"),
    filters = listOf(
        newInstance("Lcom/reddit/link/impl/data/repository/RedditLinkRepository\$updateCachedLink\$1;"),
        newInstance("Lcom/reddit/link/impl/data/repository/RedditLinkRepository\$updateCachedLink\$2;"),
        opcode(Opcode.NEW_INSTANCE),
    ),
)

/** Native Post Detail screen Bundle constructor (`PostDetailPagerScreen.<init>(Bundle)`). */
internal object PostDetailPagerInitFingerprint : Fingerprint(
    definingClass = POST_DETAIL_PAGER_SCREEN,
    name = "<init>",
    parameters = listOf("Landroid/os/Bundle;"),
    returnType = "V",
)

/** Native Post Detail screen attach callback (`PostDetailPagerScreen.onAttach(View)`). */
internal object PostDetailPagerAttachFingerprint : Fingerprint(
    definingClass = POST_DETAIL_PAGER_SCREEN,
    parameters = listOf("Landroid/view/View;"),
    returnType = "V",
    filters = listOf(
        string("achievementsNotificationsProxy"),
        literal(0x7f0b010b),
    ),
)

/** Native Post Detail screen detach callback (`PostDetailPagerScreen.onDetach(View)`). */
internal object PostDetailPagerDetachFingerprint : Fingerprint(
    definingClass = POST_DETAIL_PAGER_SCREEN,
    parameters = listOf("Landroid/view/View;"),
    returnType = "V",
    filters = listOf(
        string("achievementsNotificationsProxy"),
        methodCall(parameters = emptyList(), returnType = "V"),
    ),
)

/** Screen attach hook (`BaseScreen.onAttach`) for attaching the Tweakbox Settings button on `UserSettingsScreen`. */
internal object BaseScreenAttachFingerprint : Fingerprint(
    definingClass = BASE_SCREEN,
    parameters = listOf("Landroid/view/View;"),
    returnType = "V",
    strings = listOf("onAttach"),
)

/** Screen detach hook (`BaseScreen.onDetach`) for cleaning up the Tweakbox Settings button. */
internal object BaseScreenDetachFingerprint : Fingerprint(
    definingClass = BASE_SCREEN,
    parameters = listOf("Landroid/view/View;"),
    returnType = "V",
    strings = listOf("onDetach"),
)

/** Adds `Authorization: Bearer <token>` from the active `Session` so logged-out state is tracked from startup. */
internal object OAuthHeaderHelperFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    parameters = listOf("Lokhttp3/Request;", SESSION, "Z"),
    returnType = "Lokhttp3/Request;",
    strings = listOf("Bearer ", "Authorization"),
)

/** Emits `MatureContentClassification.MATURE` inside Post Detail when a loaded post is 18+. */
internal object PostDetailMatureInputFingerprint : Fingerprint(
    parameters = emptyList(),
    filters = listOf(
        methodCall(definingClass = LINK, name = "getOver18"),
        fieldAccess(
            opcode = Opcode.SGET_OBJECT,
            definingClass = "Lcom/reddit/agegating/domain/model/v2/MatureContentClassification;",
            name = "MATURE",
        ),
    ),
)

/** `PostDetailScreenArguments`, which Post Detail passes to its handlers. */
internal object PostDetailScreenArgumentsFingerprint : Fingerprint(
    name = "toString",
    strings = listOf("PostDetailScreenArguments(analyticsScreenData=", ", linkKindWithId="),
)

/** `CommentComposerElementUiState`, which draws the "Join the conversation" bar under a post. */
internal object CommentComposerUiStateFingerprint : Fingerprint(
    name = "toString",
    strings = listOf("CommentComposerElementUiState(isLocked=", ", promotedComposerDisabled="),
)

/** `CommentComposerParams`, which names the post the bar belongs to. */
internal object CommentComposerParamsFingerprint : Fingerprint(
    name = "toString",
    strings = listOf("CommentComposerParams(subredditId=", ", postId="),
)
