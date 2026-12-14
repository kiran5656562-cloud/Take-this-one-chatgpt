package com.example.data

import android.content.Context
import com.example.chess.PieceColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class SavedGameSlot(
    val id: String,
    val name: String,
    val updatedAtMillis: Long,
    val myColor: PieceColor,
    val initialFen: String,
    val currentFen: String,
    val movesUci: List<String>,
    val assistantFlags: List<Boolean>,
    val openingName: String? = null
)

interface SavedGamesStore {
    val savedGamesFlow: StateFlow<List<SavedGameSlot>>
    suspend fun saveSlot(slot: SavedGameSlot)
    suspend fun renameSlot(id: String, newName: String)
    suspend fun deleteSlot(id: String)
}

class SavedGamesRepository(context: Context) : SavedGamesStore {

    private val appContext = context.applicationContext
    private val fileMutex = Mutex()
    private val storageFile: File by lazy { File(appContext.filesDir, "shadow_chess_saved_games.json") }

    private val _savedGames = MutableStateFlow<List<SavedGameSlot>>(emptyList())
    override val savedGamesFlow: StateFlow<List<SavedGameSlot>> = _savedGames.asStateFlow()

    init {
        // Load synchronously in a lightweight way if file already exists; never crash on corrupt file
        _savedGames.value = readFromDiskSafely()
    }

    override suspend fun saveSlot(slot: SavedGameSlot) {
        withContext(Dispatchers.IO) {
            fileMutex.withLock {
                val updated = (_savedGames.value.filterNot { it.id == slot.id } + slot)
                    .sortedByDescending { it.updatedAtMillis }
                writeToDiskSafely(updated)
                _savedGames.value = updated
            }
        }
    }

    override suspend fun renameSlot(id: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        withContext(Dispatchers.IO) {
            fileMutex.withLock {
                val updated = _savedGames.value.map { slot ->
                    if (slot.id == id) {
                        slot.copy(name = clean, updatedAtMillis = System.currentTimeMillis())
                    } else {
                        slot
                    }
                }.sortedByDescending { it.updatedAtMillis }
                writeToDiskSafely(updated)
                _savedGames.value = updated
            }
        }
    }

    override suspend fun deleteSlot(id: String) {
        withContext(Dispatchers.IO) {
            fileMutex.withLock {
                val updated = _savedGames.value.filterNot { it.id == id }
                writeToDiskSafely(updated)
                _savedGames.value = updated
            }
        }
    }

    private fun readFromDiskSafely(): List<SavedGameSlot> {
        return try {
            if (!storageFile.exists()) return emptyList()
            val raw = storageFile.readText()
            if (raw.isBlank()) return emptyList()
            val arr = JSONArray(raw)
            val result = ArrayList<SavedGameSlot>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                val name = obj.optString("name").takeIf { it.isNotBlank() } ?: "Saved Game"
                val updatedAt = obj.optLong("updatedAtMillis", 0L)
                val colorName = obj.optString("myColor", PieceColor.WHITE.name)
                val myColor = PieceColor.entries.firstOrNull { it.name == colorName } ?: PieceColor.WHITE
                val initialFen = obj.optString("initialFen").takeIf { it.isNotBlank() } ?: continue
                val currentFen = obj.optString("currentFen").takeIf { it.isNotBlank() } ?: initialFen
                val movesArr = obj.optJSONArray("movesUci") ?: JSONArray()
                val moves = List(movesArr.length()) { idx -> movesArr.optString(idx) }
                val flagsArr = obj.optJSONArray("assistantFlags") ?: JSONArray()
                val flags = List(moves.size) { idx ->
                    if (idx < flagsArr.length()) flagsArr.optBoolean(idx, false) else false
                }
                val openingName = obj.optString("openingName").takeIf { it.isNotBlank() }
                result += SavedGameSlot(
                    id = id,
                    name = name,
                    updatedAtMillis = updatedAt,
                    myColor = myColor,
                    initialFen = initialFen,
                    currentFen = currentFen,
                    movesUci = moves,
                    assistantFlags = flags,
                    openingName = openingName
                )
            }
            result.sortedByDescending { it.updatedAtMillis }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun writeToDiskSafely(slots: List<SavedGameSlot>) {
        try {
            val arr = JSONArray()
            for (slot in slots) {
                val obj = JSONObject().apply {
                    put("id", slot.id)
                    put("name", slot.name)
                    put("updatedAtMillis", slot.updatedAtMillis)
                    put("myColor", slot.myColor.name)
                    put("initialFen", slot.initialFen)
                    put("currentFen", slot.currentFen)
                    put("movesUci", JSONArray(slot.movesUci))
                    put("assistantFlags", JSONArray(slot.assistantFlags))
                    if (!slot.openingName.isNullOrBlank()) {
                        put("openingName", slot.openingName)
                    }
                }
                arr.put(obj)
            }
            val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(storageFile)) {
                storageFile.writeText(arr.toString())
                tmp.delete()
            }
        } catch (_: Throwable) {
            // Keep app resilient if filesystem is constrained
        }
    }
}
