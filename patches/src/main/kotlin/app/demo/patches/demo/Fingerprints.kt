
/** Decides whether the thing is shown. */
object ThingFingerprint : Fingerprint(
    returnType = "Z",
    filters = listOf(
        string("show_thing_flag"),
        literal(42)
    )
)
