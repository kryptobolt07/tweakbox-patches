
private const val EXTENSION_CLASS = "Lapp/tweakbox/extension/demo/ThingPatch;"

val demoPatch = patch(
    name = "Hide thing",
    description = "Hides the thing.",
) {
    execute {
        ThingFingerprint.method.addInstructions(
            0,
            """
                invoke-static {}, $EXTENSION_CLASS->shouldHide()Z
                move-result v0
                return v0
            """
        )
    }
}
