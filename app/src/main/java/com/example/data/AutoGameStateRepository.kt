package com.example.data

import android.content.Context
import com.example.chess.PieceColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class PersistedGameSnapshot(
    val myColor: PieceColor,
    val initialFen: String,
    val movesUci: List<String>,
    val assistantFlags: List<Boolean>,
    val updatedAtMillis: Long
)

interface AutoGameStateStore {
    fun loadSnapshot(): PersistedGameSnapshot?
    suspend fun saveSnapshot(snapshot: PersistedGameSnapshot)
    suspend fun clearSnapshot()
}

class AutoGameStateRepository(context: Context) : AutoGameStateStore {

    private val appContext = context.applicationContext
    private val fileMutex = Mutex()
    private val storageFile: File by lazy { File(appContext.filesDir, "shadow_chess_active_game.json") }

    override fun loadSnapshot(): PersistedGameSnapshot? {
        return try {
            if (!storageFile.exists()) return null
            val raw = storageFile.readText()
            if (raw.isBlank()) return null
            val obj = JSONObject(raw)
            val colorName = obj.optString("myColor", PieceColor.WHITE.name)
            val myColor = PieceColor.entries.firstOrNull { it.name == colorName } ?: PieceColor.WHITE
            val initialFen = obj.optString("initialFen").takeIf { it.isNotBlank() } ?: return null
            val movesArr = obj.optJSONArray("movesUci") ?: JSONArray()
            val moves = List(movesArr.length()) { idx -> movesArr.optString(idx) }
            val flagsArr = obj.optJSONArray("assistantFlags") ?: JSONArray()
            val flags = List(moves.size) { idx ->
                if (idx < flagsArr.length()) flagsArr.optBoolean(idx, false) else false
            }
            val updatedAt = obj.optLong("updatedAtMillis", 0L)
            PersistedGameSnapshot(
                myColor = myColor,
                initialFen = initialFen,
                movesUci = moves,
                assistantFlags = flags,
                updatedAtMillis = updatedAt
            )
        } catch (_: Throwable) {
            null
        }
    }

    override suspend fun saveSnapshot(snapshot: PersistedGameSnapshot) {
        withContext(Dispatchers.IO) {
            fileMutex.withLock {
                writeAtomically(snapshot)
            }
        }
    }

    override suspend fun clearSnapshot() {
        withContext(Dispatchers.IO) {
            fileMutex.withLock {
                try {
                    if (storageFile.exists()) {
                        storageFile.delete()
                    }
                } catch (_: Throwable) {
                    // Ignore filesystem cleanup error
                }
            }
        }
    }

    private fun writeAtomically(snapshot: PersistedGameSnapshot) {
        try {
            val obj = JSONObject().apply {
                put("myColor", snapshot.myColor.name)
                put("initialFen", snapshot.initialFen)
                put("movesUci", JSONArray(snapshot.movesUci))
                put("assistantFlags", JSONArray(snapshot.assistantFlags))
                put("updatedAtMillis", snapshot.updatedAtMillis)
            }
            val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmp.writeText(obj.toString())
            if (!tmp.renameTo(storageFile)) {
                storageFile.writeText(obj.toString())
                tmp.delete()
            }
        } catch (_: Throwable) {
            // Keep gameplay non-blocking if storage is temporarily constrained
        }
    }
}
