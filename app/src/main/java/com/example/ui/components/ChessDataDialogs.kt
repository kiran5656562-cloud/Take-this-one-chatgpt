package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Input
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.FenImportOutcome
import com.example.chess.PieceColor
import com.example.data.SavedGameSlot
import com.example.ui.theme.CharcoalCard
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.MonoFontFamily
import java.text.DateFormat
import java.util.Date

@Composable
fun FenAndSaveToolbar(
    currentFen: String,
    enableFenTools: Boolean,
    enableSaveSlots: Boolean,
    savedCount: Int,
    onOpenFenImport: () -> Unit,
    onOpenSavedGames: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!enableFenTools && !enableSaveSlots) return
    val context = LocalContext.current
    var copiedNotice by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = CharcoalCard,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (enableFenTools) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = currentFen,
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("current_fen_text")
                    )
                    if (copiedNotice) {
                        Text(
                            text = "Copied",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (enableFenTools) {
                    OutlinedButton(
                        onClick = {
                            copyTextToClipboard(context, "Shadow Chess FEN", currentFen)
                            copiedNotice = true
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("copy_fen_button")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copy FEN", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = {
                            copiedNotice = false
                            onOpenFenImport()
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("import_fen_button")
                    ) {
                        Icon(Icons.Default.Input, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import FEN", maxLines = 1)
                    }
                }

                if (enableSaveSlots) {
                    FilledTonalButton(
                        onClick = onOpenSavedGames,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("saved_games_button")
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (savedCount > 0) "Saves ($savedCount)" else "Save/Load",
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FenImportDialog(
    currentFen: String,
    onImportFen: (String) -> FenImportOutcome,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var inputFen by remember { mutableStateOf(currentFen) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import / Export FEN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Paste a standard Forsyth-Edwards Notation (FEN) string to load a position.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = inputFen,
                    onValueChange = {
                        inputFen = it
                        errorText = null
                    },
                    label = { Text("FEN string") },
                    isError = errorText != null,
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("fen_input_field")
                )
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("fen_error_text")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(
                        onClick = {
                            val pasted = readTextFromClipboard(context)
                            if (!pasted.isNullOrBlank()) {
                                inputFen = pasted
                                errorText = null
                            }
                        },
                        modifier = Modifier.testTag("paste_fen_clipboard_button")
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Paste")
                    }
                    TextButton(
                        onClick = {
                            copyTextToClipboard(context, "Shadow Chess FEN", currentFen)
                        }
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copy Current")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when (val res = onImportFen(inputFen)) {
                        is FenImportOutcome.Success -> onDismiss()
                        is FenImportOutcome.Invalid -> errorText = res.reason
                    }
                },
                modifier = Modifier.testTag("confirm_import_fen_button")
            ) {
                Text("Load Position")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun SavedGamesDialog(
    savedGames: List<SavedGameSlot>,
    suggestedName: String,
    onSaveCurrent: (String) -> Boolean,
    onLoadGame: (String) -> Boolean,
    onRenameGame: (String, String) -> Unit,
    onDeleteGame: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var saveName by remember { mutableStateOf(suggestedName) }
    var renamingSlot by remember { mutableStateOf<SavedGameSlot?>(null) }
    var renameInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Saved Games & Positions") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = saveName,
                        onValueChange = { saveName = it },
                        label = { Text("Slot name") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_slot_name_input")
                    )
                    Button(
                        onClick = {
                            onSaveCurrent(saveName)
                            saveName = ""
                        },
                        modifier = Modifier.testTag("confirm_save_slot_button")
                    ) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = "Save game", modifier = Modifier.size(18.dp))
                    }
                }

                if (savedGames.isEmpty()) {
                    Text(
                        text = "No saved games yet. Enter a name and tap Save to store this position locally.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                            .testTag("saved_games_list"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(savedGames, key = { it.id }) { slot ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = CharcoalElevated,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                    .testTag("saved_slot_${slot.id}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = slot.name,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val side = if (slot.myColor == PieceColor.WHITE) "White" else "Black"
                                        val dateText = remember(slot.updatedAtMillis) {
                                            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                                .format(Date(slot.updatedAtMillis))
                                        }
                                        val openingSuffix = slot.openingName?.let { " • $it" }.orEmpty()
                                        Text(
                                            text = "$side • ${slot.movesUci.size} ply$openingSuffix",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = dateText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                            maxLines = 1
                                        )
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(
                                            onClick = {
                                                if (onLoadGame(slot.id)) {
                                                    onDismiss()
                                                }
                                            },
                                            modifier = Modifier.testTag("open_slot_${slot.id}")
                                        ) {
                                            Text("Open")
                                        }
                                        IconButton(
                                            onClick = {
                                                renamingSlot = slot
                                                renameInput = slot.name
                                            },
                                            modifier = Modifier.testTag("rename_slot_${slot.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Edit,
                                                contentDescription = "Rename saved game",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { onDeleteGame(slot.id) },
                                            modifier = Modifier.testTag("delete_slot_${slot.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Delete,
                                                contentDescription = "Delete saved game",
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )

    val slotToRename = renamingSlot
    if (slotToRename != null) {
        AlertDialog(
            onDismissRequest = { renamingSlot = null },
            title = { Text("Rename Saved Game") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = { Text("New name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_slot_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameGame(slotToRename.id, renameInput)
                        renamingSlot = null
                    },
                    modifier = Modifier.testTag("confirm_rename_slot_button")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingSlot = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun readTextFromClipboard(context: Context): String? {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val item = clipboard.primaryClip?.getItemAt(0) ?: return null
    return item.coerceToText(context)?.toString()
}
