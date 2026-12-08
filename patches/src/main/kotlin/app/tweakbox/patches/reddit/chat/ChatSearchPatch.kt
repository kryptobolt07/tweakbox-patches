package app.tweakbox.patches.reddit.chat

import app.morphe.patcher.patch.patch
import app.tweakbox.patches.shared.Constants.COMPATIBILITY_REDDIT

@Suppress("unused")
val chatSearchPatch = patch(
    name = "Search chat messages",
    description = "Prepares experimental support for searching messages in a Reddit conversation.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_REDDIT)
}
