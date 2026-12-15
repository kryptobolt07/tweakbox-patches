package app.tweakbox.patches.reddit.recovery

import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.readXml
import app.morphe.patcher.patch.resourceXml
import app.tweakbox.patches.reddit.network.enableInterceptor
import app.tweakbox.patches.reddit.network.redditNetworkPatch
import app.tweakbox.patches.reddit.settings.tweakboxSettingsPatch
import app.tweakbox.patches.shared.Constants.COMPATIBILITY_REDDIT

private object RecoveryResources

@Suppress("unused")
val recoveryPatch = patch(
    name = "Recover hidden and deleted content",
    description = "Searches Reddit signed out and optionally restores thread and profile comments from Arctic Shift.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_REDDIT)
    extendWith("extensions/reddit.mpe")
    dependsOn(tweakboxSettingsPatch, redditNetworkPatch)

    execute {
        enableInterceptor("recoveryInstalled")
        checkNotNull(RecoveryResources::class.java.getResourceAsStream("/reddit/recovery/values/strings.xml")).use { source ->
            readXml(source).use { strings ->
                resourceXml("res/values/strings.xml").use { destination ->
                    strings.elements("string").forEach { destination.root.appendCopy(it) }
                }
            }
        }
    }
}
