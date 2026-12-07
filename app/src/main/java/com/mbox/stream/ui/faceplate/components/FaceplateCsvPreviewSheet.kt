package com.mbox.stream.ui.faceplate.components

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mbox.stream.csv.MboxCsvParseResult
import com.mbox.stream.ui.faceplate.theme.FaceplateThemeColors

data class CsvImportState(
    val uri: Uri,
    val defaultName: String,
    val parseResult: MboxCsvParseResult
)

fun getCleanFileName(context: Context, uri: Uri): String {
    var fileName = ""
    try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex != -1) {
                    fileName = cursor.getString(nameIndex) ?: ""
                }
            }
        }
    } catch (_: Exception) {}

    if (fileName.isBlank()) {
        fileName = uri.lastPathSegment ?: "Imported Playlist"
    }

    // Strip extensions and tags: .original.csv, .clean.csv, .csv, .txt, .original, .clean
    var clean = fileName
    if (clean.endsWith(".csv", ignoreCase = true)) clean = clean.dropLast(4)
    if (clean.endsWith(".txt", ignoreCase = true)) clean = clean.dropLast(4)
    if (clean.endsWith(".original", ignoreCase = true)) clean = clean.dropLast(9)
    if (clean.endsWith(".clean", ignoreCase = true)) clean = clean.dropLast(6)
    if (clean.endsWith(".original", ignoreCase = true)) clean = clean.dropLast(9)

    return clean.ifBlank { "Imported Playlist" }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FaceplateCsvPreviewSheet(
    csvState: CsvImportState,
    onImport: (playlistName: String, skipDuplicates: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = FaceplateThemeColors
    val parseResult = csvState.parseResult

    var playlistNameInput by remember { mutableStateOf(csvState.defaultName) }
    var skipDuplicatesToggle by remember { mutableStateOf(parseResult.hasKeepColumn) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        scrimColor = Color.Black.copy(alpha = 0.6f),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(top = 8.dp, bottom = 32.dp)
        ) {
            Text(
                text = "IMPORT CSV PLAYLIST",
                fontFamily = FontFamily.Monospace,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = colors.text,
                letterSpacing = 0.5.sp,
                modifier = Modifier.padding(bottom = 16.dp)
            )

            // Name Field
            OutlinedTextField(
                value = playlistNameInput,
                onValueChange = { playlistNameInput = it },
                label = { Text("PLAYLIST NAME", fontFamily = FontFamily.Monospace, fontSize = 10.sp) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accent,
                    unfocusedBorderColor = colors.line,
                    focusedLabelColor = colors.accent,
                    unfocusedLabelColor = colors.textMuted,
                    focusedTextColor = colors.text,
                    unfocusedTextColor = colors.text
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
            )

            // Summary row
            val summaryText = buildString {
                append("${parseResult.totalRows} SONGS IN CSV")
                if (parseResult.hasKeepColumn) {
                    append(" · ${parseResult.duplicateCount} DUPLICATES MARKED")
                }
                if (parseResult.skippedNoIdCount > 0) {
                    append(" · ${parseResult.skippedNoIdCount} NOT FOUND")
                }
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = colors.surfaceRaised,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
            ) {
                Text(
                    text = summaryText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.accent,
                    modifier = Modifier.padding(12.dp)
                )
            }

            // Skip duplicates toggle
            if (parseResult.hasKeepColumn) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SKIP DUPLICATES (keep = no)",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.text
                        )
                        Text(
                            text = "Excludes ${parseResult.duplicateCount} duplicate marked tracks",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = colors.textMuted
                        )
                    }

                    Switch(
                        checked = skipDuplicatesToggle,
                        onCheckedChange = { skipDuplicatesToggle = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.inkOnAccent,
                            checkedTrackColor = colors.accent,
                            uncheckedThumbColor = colors.textMuted,
                            uncheckedTrackColor = colors.surfaceRaised
                        )
                    )
                }
            }

            // Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text(
                        "CANCEL",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = colors.textSub
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Button(
                    onClick = {
                        val name = playlistNameInput.trim().ifBlank { csvState.defaultName }
                        onImport(name, skipDuplicatesToggle)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        "IMPORT",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = colors.inkOnAccent
                    )
                }
            }
        }
    }
}
