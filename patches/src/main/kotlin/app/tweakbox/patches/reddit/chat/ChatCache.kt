package app.tweakbox.patches.reddit.chat

import app.morphe.patcher.Fingerprint

private const val DATABASE = "Lorg/matrix/android/sdk/internal/database/RoomSessionDatabase;"

private object MatrixSessionFingerprint : Fingerprint(
    strings = listOf("Starting sync thread", "Attempt to start an already started thread"),
)

private object TimelineModeFingerprint : Fingerprint(
    strings = listOf("SeqIdMigration: activeTimelineMode cache miss, loaded from prefs: "),
)

private object RoomHelperFingerprint : Fingerprint(
    strings = listOf("Cannot return a SupportSQLiteOpenHelper since no SupportSQLiteOpenHelper.Factory was configured with Room."),
)

// Follow the same session that supplied this conversation. Only the returned cursor belongs to us.
internal fun installCacheReader() {
    val session = MatrixSessionFingerprint.classDef
    val timeline = TimelineModeFingerprint.classDef
    val store = session.fields.single { it.type == timeline.type }
    val database = timeline.fields.single { it.type == DATABASE }
    val helper = RoomHelperFingerprint.originalMethod
    val connection = Fingerprint(
        definingClass = helper.returnType,
        parameters = emptyList(),
        returnType = "L",
        name = "getDatabaseName",
    ).classDef.methods.single { it.parameterTypes.isEmpty() && it.returnType != "Ljava/lang/String;" }
    val query = Fingerprint(
        definingClass = connection.returnType,
        parameters = listOf("Ljava/lang/String;"),
        returnType = "Landroid/database/Cursor;",
    ).originalMethod
    replaceBridge("Lapp/tweakbox/extension/reddit/ChatCache;", "query", 1) {
        """
            check-cast p0, ${session.type}
            iget-object v0, p0, $store
            iget-object v0, v0, $database
            invoke-virtual {v0}, $helper
            move-result-object v0
            invoke-interface {v0}, $connection
            move-result-object v0
            invoke-interface {v0, p1}, $query
            move-result-object v0
            return-object v0
        """
    }
}
