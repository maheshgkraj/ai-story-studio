package com.aistorystudio.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class SceneKind { VIDEO, IMAGE }

data class CharacterCard(
    val id: Long,
    val name: String,
    val lookAndWardrobe: String,
    val continuityRules: String
)

data class SceneItem(
    val id: Long,
    val uri: Uri,
    val kind: SceneKind,
    val durationSec: Float = 5f,
    val kenBurnsZoom: Boolean = true,
    val captionText: String = "",
    val characterId: Long? = null,
    val settingAndAction: String = "",
    val cameraAndLighting: String = "35mm anamorphic vertical 9:16, dramatic rim light, shallow depth of field",
    val negativeConstraints: String = "no text overlays, no extra limbs, no morphing face or costume"
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                StoryAssemblerScreen()
            }
        }
    }
}

private const val PREFS_NAME = "ai_story_studio_vault_v1_1_1"
private const val KEY_CHARACTERS_JSON = "characters_json"
private const val KEY_EPISODE_TITLE = "episode_title"
private const val KEY_BURN_CAPTIONS = "burn_captions"

private fun defaultCharacters(): List<CharacterCard> = listOf(
    CharacterCard(
        id = 1L,
        name = "Lead 01",
        lookAndWardrobe = "30s expressive lead, dark jacket, clean silhouette",
        continuityRules = "consistent facial structure, hairstyle, and signature prop across all shots"
    )
)

private fun loadCharactersFromPrefs(context: Context): List<CharacterCard> {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val raw = prefs.getString(KEY_CHARACTERS_JSON, null) ?: return defaultCharacters()
    return try {
        val arr = JSONArray(raw)
        val result = mutableListOf<CharacterCard>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val name = obj.optString("name").trim()
            val look = obj.optString("look").trim()
            val rules = obj.optString("rules").trim()
            val id = obj.optLong("id", System.nanoTime() + i)
            if (name.isNotEmpty() && look.isNotEmpty()) {
                result.add(
                    CharacterCard(
                        id = id,
                        name = name,
                        lookAndWardrobe = look,
                        continuityRules = rules.ifEmpty {
                            "exact same face, costume, and lighting across shots"
                        }
                    )
                )
            }
        }
        if (result.isEmpty()) defaultCharacters() else result
    } catch (_: Exception) {
        defaultCharacters()
    }
}

private fun saveCharactersToPrefs(context: Context, cards: List<CharacterCard>) {
    val arr = JSONArray()
    cards.forEach { card ->
        val obj = JSONObject().apply {
            put("id", card.id)
            put("name", card.name)
            put("look", card.lookAndWardrobe)
            put("rules", card.continuityRules)
        }
        arr.put(obj)
    }
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_CHARACTERS_JSON, arr.toString())
        .apply()
}

private fun loadPrefsMeta(context: Context): Pair<String, Boolean> {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val title = prefs.getString(KEY_EPISODE_TITLE, "Episode 01 - 9:16 Cut") ?: "Episode 01 - 9:16 Cut"
    val burn = prefs.getBoolean(KEY_BURN_CAPTIONS, true)
    return title to burn
}

private fun savePrefsMeta(context: Context, title: String, burnCaptions: Boolean) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_EPISODE_TITLE, title)
        .putBoolean(KEY_BURN_CAPTIONS, burnCaptions)
        .apply()
}

private fun buildContinuityPrompt(scene: SceneItem, character: CharacterCard?): String {
    val parts = mutableListOf<String>()
    parts.add("Format: 9:16 vertical (1080x1920).")
    if (character != null) {
        parts.add("Character (${character.name}): ${character.lookAndWardrobe}.")
        if (character.continuityRules.isNotBlank()) {
            parts.add("Lock identity/props: ${character.continuityRules}.")
        }
    }
    if (scene.settingAndAction.isNotBlank()) {
        parts.add("Scene/Action: ${scene.settingAndAction}.")
    }
    if (scene.cameraAndLighting.isNotBlank()) {
        parts.add("Camera/Lighting: ${scene.cameraAndLighting}.")
    }
    if (scene.negativeConstraints.isNotBlank()) {
        parts.add("Avoid: ${scene.negativeConstraints}.")
    }
    return parts.joinToString(" ")
}

private fun buildFullEpisodePromptPack(
    episodeTitle: String,
    scenes: List<SceneItem>,
    characters: List<CharacterCard>
): String {
    val sb = StringBuilder()
    sb.appendLine("=== $episodeTitle · Continuity Shot Pack ===")
    scenes.forEachIndexed { idx, scene ->
        val linked = characters.find { it.id == scene.characterId }
        sb.appendLine("Shot ${idx + 1}: ${buildContinuityPrompt(scene, linked)}")
        if (scene.captionText.isNotBlank()) {
            sb.appendLine("Caption: ${scene.captionText}")
        }
        sb.appendLine()
    }
    return sb.toString().trim()
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

@OptIn(ExperimentalMaterial3Api::class, UnstableApi::class)
@Composable
fun StoryAssemblerScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val initialMeta = remember { loadPrefsMeta(context) }
    val characters = remember {
        mutableStateListOf<CharacterCard>().apply {
            addAll(loadCharactersFromPrefs(context))
        }
    }
    var newCharName by remember { mutableStateOf("") }
    var newCharLook by remember { mutableStateOf("") }
    var newCharRules by remember { mutableStateOf("") }

    val scenes = remember { mutableStateListOf<SceneItem>() }
    var audioUri by remember { mutableStateOf<Uri?>(null) }
    var burnCaptions by remember { mutableStateOf(initialMeta.second) }
    var episodeTitle by remember { mutableStateOf(initialMeta.first) }
    var isExporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }
    var statusMessage by remember { mutableStateOf("Vault loaded from device. Add clips or stills.") }

    LaunchedEffect(characters.size, characters.toList()) {
        if (characters.isNotEmpty()) {
            saveCharactersToPrefs(context, characters.toList())
        }
    }

    LaunchedEffect(episodeTitle, burnCaptions) {
        savePrefsMeta(context, episodeTitle, burnCaptions)
    }

    val visualPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val defaultCharId = characters.firstOrNull()?.id
            uris.forEachIndexed { idx, uri ->
                val mime = context.contentResolver.getType(uri) ?: ""
                val kind = if (mime.startsWith("video")) SceneKind.VIDEO else SceneKind.IMAGE
                scenes.add(
                    SceneItem(
                        id = System.nanoTime() + idx,
                        uri = uri,
                        kind = kind,
                        durationSec = if (kind == SceneKind.IMAGE) 4f else 5f,
                        kenBurnsZoom = kind == SceneKind.IMAGE,
                        captionText = "Scene ${scenes.size + 1}",
                        characterId = defaultCharId,
                        settingAndAction = ""
                    )
                )
            }
            statusMessage = "${scenes.size} scene(s) loaded."
        }
    }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            audioUri = uri
            statusMessage = "Voiceover/audio track attached."
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("AI Story Studio", fontWeight = FontWeight.Bold)
                        Text(
                            "v1.1.1 · Saved Vault & 9:16 Assembler",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Character & Continuity Vault (${characters.size})",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        characters.forEach { card ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(card.name, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${card.lookAndWardrobe} · ${card.continuityRules}",
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (characters.size > 1) {
                                    IconButton(
                                        onClick = {
                                            characters.removeAll { it.id == card.id }
                                            saveCharactersToPrefs(context, characters.toList())
                                            statusMessage = "Removed ${card.name} from vault."
                                        },
                                        enabled = !isExporting
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete Character")
                                    }
                                }
                            }
                            HorizontalDivider()
                        }

                        OutlinedTextField(
                            value = newCharName,
                            onValueChange = { newCharName = it },
                            label = { Text("Character Name") },
                            singleLine = true,
                            enabled = !isExporting,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = newCharLook,
                            onValueChange = { newCharLook = it },
                            label = { Text("Visual Look, Age & Wardrobe") },
                            enabled = !isExporting,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = newCharRules,
                            onValueChange = { newCharRules = it },
                            label = { Text("Continuity Locks (face, hair, prop, palette)") },
                            enabled = !isExporting,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                if (newCharName.isNotBlank() && newCharLook.isNotBlank()) {
                                    val added = CharacterCard(
                                        id = System.nanoTime(),
                                        name = newCharName.trim(),
                                        lookAndWardrobe = newCharLook.trim(),
                                        continuityRules = newCharRules.trim().ifBlank {
                                            "exact same face, costume, and lighting across shots"
                                        }
                                    )
                                    characters.add(added)
                                    saveCharactersToPrefs(context, characters.toList())
                                    newCharName = ""
                                    newCharLook = ""
                                    newCharRules = ""
                                    statusMessage = "Saved ${added.name} permanently to device vault."
                                }
                            },
                            enabled = !isExporting,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.PersonAdd, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Save Character Card")
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = episodeTitle,
                    onValueChange = { episodeTitle = it },
                    label = { Text("Episode Output Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            visualPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        },
                        enabled = !isExporting,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Add Clips / Stills")
                    }

                    OutlinedButton(
                        onClick = { audioPicker.launch(arrayOf("audio/*")) },
                        enabled = !isExporting
                    ) {
                        Icon(Icons.Default.MusicNote, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(if (audioUri == null) "Audio" else "Audio ✓")
                    }
                }
            }

            if (scenes.size > 1) {
                item {
                    OutlinedButton(
                        onClick = {
                            val pack = buildFullEpisodePromptPack(
                                episodeTitle = episodeTitle,
                                scenes = scenes.toList(),
                                characters = characters.toList()
                            )
                            copyToClipboard(context, "Full Episode Prompt Pack", pack)
                            statusMessage = "Copied all ${scenes.size} shot prompts to clipboard."
                        },
                        enabled = !isExporting,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Copy All ${scenes.size} Shot Prompts")
                    }
                }
            }

            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Burn Scene Captions", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Supports Kannada, Hindi & English lines in 9:16 safe zone",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Switch(
                            checked = burnCaptions,
                            onCheckedChange = { burnCaptions = it },
                            enabled = !isExporting
                        )
                    }
                }
            }

            itemsIndexed(scenes, key = { _, item -> item.id }) { index, scene ->
                val linkedCharacter = characters.find { it.id == scene.characterId }
                SceneCard(
                    index = index,
                    total = scenes.size,
                    scene = scene,
                    characters = characters,
                    linkedCharacter = linkedCharacter,
                    enabled = !isExporting,
                    onMoveUp = {
                        if (index > 0) {
                            val item = scenes.removeAt(index)
                            scenes.add(index - 1, item)
                        }
                    },
                    onMoveDown = {
                        if (index < scenes.lastIndex) {
                            val item = scenes.removeAt(index)
                            scenes.add(index + 1, item)
                        }
                    },
                    onRemove = { scenes.removeAt(index) },
                    onChangeCaption = { updatedText ->
                        scenes[index] = scene.copy(captionText = updatedText)
                    },
                    onSelectCharacter = { charId ->
                        scenes[index] = scene.copy(characterId = charId)
                    },
                    onChangeAction = { actionText ->
                        scenes[index] = scene.copy(settingAndAction = actionText)
                    },
                    onCopyPrompt = {
                        val prompt = buildContinuityPrompt(scene, linkedCharacter)
                        copyToClipboard(context, "Shot ${index + 1} Prompt", prompt)
                        statusMessage = "Copied Shot ${index + 1} continuity prompt to clipboard."
                    },
                    onToggleZoom = {
                        scenes[index] = scene.copy(kenBurnsZoom = !scene.kenBurnsZoom)
                    },
                    onAdjustDuration = { delta ->
                        val nextSec = (scene.durationSec + delta).coerceIn(2f, 10f)
                        scenes[index] = scene.copy(durationSec = nextSec)
                    }
                )
            }

            item {
                if (isExporting) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { exportProgress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "Rendering 1080x1920 MP4... ${(exportProgress * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                } else {
                    Button(
                        onClick = {
                            if (scenes.isEmpty()) {
                                statusMessage = "Please add at least one clip or image first."
                                return@Button
                            }
                            scope.launch {
                                isExporting = true
                                exportProgress = 0f
                                statusMessage = "Preparing 9:16 composition..."
                                run916Export(
                                    context = context,
                                    title = episodeTitle,
                                    scenes = scenes.toList(),
                                    audioUri = audioUri,
                                    burnCaptions = burnCaptions,
                                    onProgress = { exportProgress = it },
                                    onStatus = { statusMessage = it }
                                )
                                isExporting = false
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Icon(Icons.Default.Movie, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Export 9:16 Episode (1080x1920)")
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun SceneCard(
    index: Int,
    total: Int,
    scene: SceneItem,
    characters: List<CharacterCard>,
    linkedCharacter: CharacterCard?,
    enabled: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    onChangeCaption: (String) -> Unit,
    onSelectCharacter: (Long?) -> Unit,
    onChangeAction: (String) -> Unit,
    onCopyPrompt: () -> Unit,
    onToggleZoom: () -> Unit,
    onAdjustDuration: (Float) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .width(34.dp)
                            .aspectRatio(9f / 16f)
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (scene.kind == SceneKind.VIDEO) "VID" else "IMG",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Shot ${index + 1}", fontWeight = FontWeight.Bold)
                        Text(
                            scene.uri.lastPathSegment ?: "Media item",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                Row {
                    IconButton(onClick = onMoveUp, enabled = enabled && index > 0) {
                        Icon(Icons.Default.ArrowUpward, contentDescription = "Move Up")
                    }
                    IconButton(onClick = onMoveDown, enabled = enabled && index < total - 1) {
                        Icon(Icons.Default.ArrowDownward, contentDescription = "Move Down")
                    }
                    IconButton(onClick = onRemove, enabled = enabled) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove")
                    }
                }
            }

            if (characters.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = scene.characterId == null,
                        onClick = { onSelectCharacter(null) },
                        enabled = enabled,
                        label = { Text("No Lock") }
                    )
                    characters.forEach { card ->
                        FilterChip(
                            selected = scene.characterId == card.id,
                            onClick = { onSelectCharacter(card.id) },
                            enabled = enabled,
                            label = { Text(card.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = scene.settingAndAction,
                onValueChange = onChangeAction,
                label = { Text("Shot Action & Setting (for AI video/image prompt)") },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = scene.captionText,
                onValueChange = onChangeCaption,
                label = { Text("Caption / Narration Line") },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onCopyPrompt,
                    enabled = enabled,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (linkedCharacter != null) "Copy ${linkedCharacter.name} Prompt" else "Copy Shot Prompt",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (scene.kind == SceneKind.IMAGE) {
                    FilterChip(
                        selected = scene.kenBurnsZoom,
                        onClick = onToggleZoom,
                        enabled = enabled,
                        label = { Text("Zoom") }
                    )
                }
            }

            if (scene.kind == SceneKind.IMAGE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Still Duration: ${scene.durationSec.toInt()}s",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onAdjustDuration(-1f) },
                            enabled = enabled && scene.durationSec > 2f,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text("-1s")
                        }
                        OutlinedButton(
                            onClick = { onAdjustDuration(1f) },
                            enabled = enabled && scene.durationSec < 10f,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text("+1s")
                        }
                    }
                }
            }
        }
    }
}

@UnstableApi
private suspend fun run916Export(
    context: Context,
    title: String,
    scenes: List<SceneItem>,
    audioUri: Uri?,
    burnCaptions: Boolean,
    onProgress: (Float) -> Unit,
    onStatus: (String) -> Unit
) = withContext(Dispatchers.Main) {
    val tempOutFile = File(context.cacheDir, "export_${System.currentTimeMillis()}.mp4")
    val editedItems = mutableListOf<EditedMediaItem>()

    scenes.forEach { scene ->
        val effectsList = mutableListOf<Effect>()
        effectsList.add(Presentation.createForWidthAndHeight(1080, 1920, Presentation.LAYOUT_SCALE_TO_FIT))

        if (scene.kind == SceneKind.IMAGE && scene.kenBurnsZoom) {
            effectsList.add(ScaleAndRotateTransformation.Builder().setScale(1.12f, 1.12f).build())
        }

        if (burnCaptions && scene.captionText.isNotBlank()) {
            val overlayBitmap = createCaptionBitmap(scene.captionText)
            val bitmapOverlay = object : BitmapOverlay() {
                override fun getBitmap(presentationTimeUs: Long): Bitmap = overlayBitmap
            }
            val overlays: ImmutableList<TextureOverlay> = ImmutableList.of(bitmapOverlay)
            effectsList.add(OverlayEffect(overlays))
        }

        val mediaItem = if (scene.kind == SceneKind.IMAGE) {
            MediaItem.Builder()
                .setUri(scene.uri)
                .setImageDurationMs((scene.durationSec * 1000L).toLong())
                .build()
        } else {
            MediaItem.fromUri(scene.uri)
        }

        val builder = EditedMediaItem.Builder(mediaItem)
            .setEffects(Effects(emptyList(), effectsList))
        if (scene.kind == SceneKind.IMAGE) {
            builder.setFrameRate(30)
        }
        editedItems.add(builder.build())
    }

    val videoSequence = EditedMediaItemSequence(editedItems)
    val sequences = mutableListOf(videoSequence)

    if (audioUri != null) {
        val audioItem = EditedMediaItem.Builder(MediaItem.fromUri(audioUri)).build()
        sequences.add(EditedMediaItemSequence(audioItem))
    }

    val composition = Composition.Builder(sequences).build()

    var finished = false
    var errorMessage: String? = null

    val transformer = Transformer.Builder(context)
        .setVideoMimeType(MimeTypes.VIDEO_H264)
        .setAudioMimeType(MimeTypes.AUDIO_AAC)
        .addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                finished = true
            }

            override fun onError(
                composition: Composition,
                exportResult: ExportResult,
                exportException: ExportException
            ) {
                errorMessage = exportException.message ?: "Export error"
                finished = true
            }
        })
        .build()

    transformer.start(composition, tempOutFile.absolutePath)

    val progressHolder = ProgressHolder()
    while (!finished) {
        val state = transformer.getProgress(progressHolder)
        if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
            onProgress((progressHolder.progress / 100f).coerceIn(0f, 1f))
        }
        delay(200)
    }

    if (errorMessage != null) {
        onStatus("Export failed: $errorMessage")
        tempOutFile.delete()
        return@withContext
    }

    val savedUri = withContext(Dispatchers.IO) {
        saveMp4ToGallery(context, tempOutFile, sanitizeFileName(title))
    }
    tempOutFile.delete()

    if (savedUri != null) {
        onProgress(1f)
        onStatus("Saved 9:16 video to Movies/AIStoryStudio!")
    } else {
        onStatus("Rendered file, but saving to gallery failed.")
    }
}

@Suppress("DEPRECATION")
private fun createCaptionBitmap(text: String): Bitmap {
    val width = 1080
    val height = 1920
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 48f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setShadowLayer(8f, 0f, 3f, Color.BLACK)
    }

    val maxWidth = width - 160
    val layout = StaticLayout(
        text,
        textPaint,
        maxWidth,
        Layout.Alignment.ALIGN_CENTER,
        1.15f,
        8f,
        false
    )

    val boxHeight = layout.height + 36f
    val boxTop = height - 340f - boxHeight
    val rect = RectF(
        70f,
        boxTop,
        (width - 70).toFloat(),
        boxTop + boxHeight
    )

    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(175, 15, 15, 20)
    }
    canvas.drawRoundRect(rect, 24f, 24f, bgPaint)

    canvas.save()
    canvas.translate(80f, boxTop + 18f)
    layout.draw(canvas)
    canvas.restore()

    return bitmap
}

private fun saveMp4ToGallery(context: Context, sourceFile: File, baseName: String): Uri? {
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, "${baseName}_${System.currentTimeMillis()}.mp4")
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/AIStoryStudio")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
    }

    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null

    resolver.openOutputStream(uri)?.use { out ->
        sourceFile.inputStream().use { input ->
            input.copyTo(out)
        }
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        values.clear()
        values.put(MediaStore.Video.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }
    return uri
}

private fun sanitizeFileName(raw: String): String {
    val cleaned = raw.trim().replace(Regex("[^a-zA-Z0-9_-]+"), "_")
    return if (cleaned.isBlank()) "story_episode" else cleaned.take(40)
}