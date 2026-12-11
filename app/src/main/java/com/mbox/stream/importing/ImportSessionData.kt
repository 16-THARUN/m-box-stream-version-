package com.mbox.stream.importing

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.mbox.stream.csv.ImportRow
import java.io.File

data class ImportSessionData(
    val sessionId: String,
    val playlistId: String,
    val sourceUrl: String,
    val name: String,
    val status: String, // "READING", "MATCHING", "READY", "DONE"
    val rows: List<ImportRow>,
    val totalCount: Int = 0,
    val foundCount: Int = 0,
    val checkCount: Int = 0,
    val notFoundCount: Int = 0,
    val dupCount: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)

object ImportSessionStorage {

    private const val TAG = "MBoxStream"
    private const val FILE_NAME = "import_session_active.json"
    private val gson = Gson()

    fun saveSession(context: Context?, session: ImportSessionData) {
        if (context == null) return
        try {
            val file = File(context.filesDir, FILE_NAME)
            file.writeText(gson.toJson(session))
            Log.i(TAG, "MBoxStream import session id=${session.sessionId} status=${session.status} restored=false")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save import session: ${e.message}")
        }
    }

    fun loadSession(context: Context?): ImportSessionData? {
        if (context == null) return null
        return try {
            val file = File(context.filesDir, FILE_NAME)
            if (!file.exists()) return null
            val jsonStr = file.readText()
            val session = gson.fromJson(jsonStr, ImportSessionData::class.java)
            if (session != null && (session.status == "MATCHING" || session.status == "READY")) {
                Log.i(TAG, "MBoxStream import session id=${session.sessionId} status=${session.status} restored=true")
                session
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load import session: ${e.message}")
            null
        }
    }

    fun clearSession(context: Context?) {
        if (context == null) return
        try {
            val file = File(context.filesDir, FILE_NAME)
            if (file.exists()) {
                file.delete()
            }
        } catch (_: Exception) {}
    }
}
