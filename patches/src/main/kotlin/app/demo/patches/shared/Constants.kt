
val COMPATIBILITY_DEMO = Compatibility(
    name = "Demo",
    packageName = "com.demo",
    targets = listOf(AppTarget(version = "1.2.3"), AppTarget(version = null, isExperimental = true))
)
