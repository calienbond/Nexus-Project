package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.os.Build
import android.widget.ImageView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.engine.OfflineCommsState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRoleAccents
import java.io.File

private val BANNER_PALETTES = listOf(
    listOf(Color(0xFF0E2B3E), Color(0xFF195866)),
    listOf(Color(0xFF1F1D3A), Color(0xFF473773)),
    listOf(Color(0xFF142E24), Color(0xFF28634B)),
    listOf(Color(0xFF3A1E24), Color(0xFF703B3D)),
    listOf(Color(0xFF2E2614), Color(0xFF6B5326)),
    listOf(Color(0xFF1A222B), Color(0xFF384A5E))
)

private val QUICK_EMOJIS = listOf("✨", "🌿", "🌊", "🔥", "⚡", "🛰️", "🌙", "🎧", "🤝", "💫")

data class OptionalProfileUpdate(
    val displayName: String,
    val bannerMessage: String,
    val bannerEmoji: String,
    val bio: String,
    val pronouns: String,
    val locationLabel: String,
    val interests: String,
    val links: String,
    val themeHue: Int
)

/**
 * Rich, customizable local-only Banner + Avatar Profile card.
 * Supports photos, animated GIFs (via native Android ImageDecoder on API 28+), banner messages,
 * mood emojis, theme palettes, and detailed profile fields — ALL strictly optional.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BannerProfileCard(
    commsState: OfflineCommsState,
    localPeerId: String,
    localCoarseGeohash: String,
    isLanMeshRunning: Boolean,
    onSaveProfile: (OptionalProfileUpdate) -> Unit,
    onPickAvatarUri: (Uri) -> Unit,
    onPickAvatarCamera: (Bitmap) -> Unit,
    onPickBannerUri: (Uri) -> Unit,
    onPickBannerCamera: (Bitmap) -> Unit,
    onClearBanner: () -> Unit,
    onToggleLanMesh: () -> Unit,
    onShareInvite: () -> Unit,
    onImportInvite: () -> Unit,
    onPingNearby: () -> Unit,
    onNotify: (String) -> Unit
) {
    val accents = LocalRoleAccents.current
    var editorExpanded by remember { mutableStateOf(false) }

    var nameDraft by remember(commsState.localDisplayName) { mutableStateOf(commsState.localDisplayName) }
    var bannerMsgDraft by remember(commsState.localBannerMessage) { mutableStateOf(commsState.localBannerMessage) }
    var emojiDraft by remember(commsState.localBannerEmoji) { mutableStateOf(commsState.localBannerEmoji) }
    var bioDraft by remember(commsState.localBio) { mutableStateOf(commsState.localBio) }
    var pronounsDraft by remember(commsState.localPronouns) { mutableStateOf(commsState.localPronouns) }
    var locationDraft by remember(commsState.localLocationLabel) { mutableStateOf(commsState.localLocationLabel) }
    var interestsDraft by remember(commsState.localInterests) { mutableStateOf(commsState.localInterests) }
    var linksDraft by remember(commsState.localLinks) { mutableStateOf(commsState.localLinks) }
    var themeHue by remember(commsState.localThemeHue) { mutableIntStateOf(commsState.localThemeHue) }

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onPickAvatarUri(uri)
    }
    val avatarCamera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) onPickAvatarCamera(bmp)
    }
    val bannerPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onPickBannerUri(uri)
    }
    val bannerCamera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) onPickBannerCamera(bmp)
    }

    val palette = BANNER_PALETTES[themeHue.coerceIn(0, BANNER_PALETTES.lastIndex)]
    val hasOptionalMeta = commsState.localBio.isNotBlank() ||
        commsState.localPronouns.isNotBlank() ||
        commsState.localLocationLabel.isNotBlank() ||
        commsState.localInterests.isNotBlank() ||
        commsState.localLinks.isNotBlank()

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accents.custom.copy(alpha = 0.48f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Banner + Overlapping Avatar PFP
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
            ) {
                // Banner Background (photo, animated GIF, or rich gradient)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(114.dp)
                        .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                        .background(Brush.linearGradient(palette))
                        .clickable {
                            bannerPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                ) {
                    BannerMediaRenderer(
                        bannerPath = commsState.localBannerPath,
                        modifier = Modifier.fillMaxSize()
                    )
                    // Subtle bottom scrim so optional banner message & emoji stay crisp
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Black.copy(alpha = 0.08f), Color.Black.copy(alpha = 0.52f))
                                )
                            )
                    )
                    // Optional Emoji & Banner Message centered-right above avatar
                    if (commsState.localBannerEmoji.isNotBlank() || commsState.localBannerMessage.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.Black.copy(alpha = 0.45f),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                if (commsState.localBannerEmoji.isNotBlank()) {
                                    Text(commsState.localBannerEmoji, style = MaterialTheme.typography.titleMedium)
                                }
                                if (commsState.localBannerMessage.isNotBlank()) {
                                    Text(
                                        commsState.localBannerMessage,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    // Edit / Customize Banner button
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.48f),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                    ) {
                        IconButton(
                            onClick = { editorExpanded = !editorExpanded },
                            modifier = Modifier.testTag("profile_toggle_editor_button")
                        ) {
                            Icon(
                                if (editorExpanded) Icons.Filled.Close else Icons.Filled.Edit,
                                contentDescription = "Customize banner and profile",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Overlapping circular Avatar PFP
                val avatarBmp = remember(commsState.localAvatarPath) {
                    commsState.localAvatarPath?.let { path ->
                        runCatching {
                            val f = File(path)
                            if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
                        }.getOrNull()
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 14.dp)
                        .size(70.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .border(3.dp, MaterialTheme.colorScheme.surfaceContainer, CircleShape)
                        .clickable {
                            avatarPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (avatarBmp != null) {
                        Image(
                            bitmap = avatarBmp.asImageBitmap(),
                            contentDescription = "Profile avatar",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (commsState.localDisplayName.isNotBlank()) {
                        Text(
                            commsState.localDisplayName.take(1).uppercase(),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    } else {
                        Icon(Icons.Filled.Person, contentDescription = "Profile avatar", tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }

            // Profile Info Summary (only shows optional fields user entered)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                commsState.localDisplayName.ifBlank { "Nexus Node" },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (commsState.localPronouns.isNotBlank()) {
                                Text(
                                    commsState.localPronouns,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = "ID: ${localPeerId.ifBlank { "local" }} · ${if (localCoarseGeohash.isNotBlank()) "cell#$localCoarseGeohash" else "offline-first"}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { editorExpanded = !editorExpanded },
                        modifier = Modifier.testTag("profile_customize_button")
                    ) {
                        Text(if (editorExpanded) "Done" else "Edit", style = MaterialTheme.typography.labelSmall)
                    }
                }

                if (hasOptionalMeta) {
                    if (commsState.localBio.isNotBlank()) {
                        Text(commsState.localBio, style = MaterialTheme.typography.bodySmall)
                    }
                    val metaParts = listOfNotNull(
                        commsState.localLocationLabel.takeIf { it.isNotBlank() },
                        commsState.localInterests.takeIf { it.isNotBlank() }?.let { "Interests: $it" }
                    )
                    if (metaParts.isNotEmpty()) {
                        Text(
                            metaParts.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = accents.custom
                        )
                    }
                    if (commsState.localLinks.isNotBlank()) {
                        Text(
                            commsState.localLinks,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = accents.coder,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Expandable Full Optional Banner + Profile Editor
                AnimatedVisibility(visible = editorExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "CUSTOMIZE BANNER & PROFILE (ALL OPTIONAL)",
                            style = MaterialTheme.typography.labelSmall,
                            color = accents.custom
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    bannerPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.weight(1f).testTag("banner_pick_media_button")
                            ) {
                                Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Banner / GIF", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    runCatching { bannerCamera.launch(null) }
                                        .onFailure { onNotify("No camera app available — pick a photo or GIF") }
                                },
                                modifier = Modifier.weight(1f).testTag("banner_camera_button")
                            ) {
                                Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Snap Banner", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                        if (!commsState.localBannerPath.isNullOrBlank()) {
                            OutlinedButton(onClick = onClearBanner, modifier = Modifier.fillMaxWidth()) {
                                Text("Remove Banner Image / GIF", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    avatarPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.weight(1f).testTag("comms_avatar_photo_button")
                            ) {
                                Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Pick Avatar", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    runCatching { avatarCamera.launch(null) }
                                        .onFailure { onNotify("No camera app available — use Pick Avatar") }
                                },
                                modifier = Modifier.weight(1f).testTag("comms_avatar_camera_button")
                            ) {
                                Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Snap Avatar", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }

                        // Banner Theme Palette Swatches
                        Text("Banner Accent Theme (Optional)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BANNER_PALETTES.forEachIndexed { idx, colors ->
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(Brush.linearGradient(colors))
                                        .border(
                                            width = if (themeHue == idx) 3.dp else 1.dp,
                                            color = if (themeHue == idx) accents.custom else Color.White.copy(alpha = 0.25f),
                                            shape = CircleShape
                                        )
                                        .clickable { themeHue = idx }
                                )
                            }
                        }

                        // Quick Emoji Mood Chips
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            QUICK_EMOJIS.forEach { emo ->
                                FilterChip(
                                    selected = emojiDraft == emo,
                                    onClick = { emojiDraft = if (emojiDraft == emo) "" else emo },
                                    label = { Text(emo, style = MaterialTheme.typography.bodyMedium) }
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = emojiDraft,
                                onValueChange = { emojiDraft = it.take(8) },
                                label = { Text("Emoji") },
                                singleLine = true,
                                modifier = Modifier.width(88.dp)
                            )
                            OutlinedTextField(
                                value = bannerMsgDraft,
                                onValueChange = { bannerMsgDraft = it.take(90) },
                                label = { Text("Banner message (optional)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("banner_message_input")
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = nameDraft,
                                onValueChange = { nameDraft = it.take(28) },
                                label = { Text("Display Name") },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("comms_local_name_input")
                            )
                            OutlinedTextField(
                                value = pronounsDraft,
                                onValueChange = { pronounsDraft = it.take(20) },
                                label = { Text("Pronouns") },
                                singleLine = true,
                                modifier = Modifier.width(116.dp)
                            )
                        }
                        OutlinedTextField(
                            value = bioDraft,
                            onValueChange = { bioDraft = it.take(220) },
                            label = { Text("Bio (optional)") },
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth().testTag("profile_bio_input")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = locationDraft,
                                onValueChange = { locationDraft = it.take(40) },
                                label = { Text("Area / Vibe") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = interestsDraft,
                                onValueChange = { interestsDraft = it.take(80) },
                                label = { Text("Interests") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedTextField(
                            value = linksDraft,
                            onValueChange = { linksDraft = it.take(120) },
                            label = { Text("Link / Room (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                onSaveProfile(
                                    OptionalProfileUpdate(
                                        displayName = nameDraft.trim(),
                                        bannerMessage = bannerMsgDraft.trim(),
                                        bannerEmoji = emojiDraft.trim(),
                                        bio = bioDraft.trim(),
                                        pronouns = pronounsDraft.trim(),
                                        locationLabel = locationDraft.trim(),
                                        interests = interestsDraft.trim(),
                                        links = linksDraft.trim(),
                                        themeHue = themeHue
                                    )
                                )
                                editorExpanded = false
                            },
                            modifier = Modifier.fillMaxWidth().testTag("comms_save_name_button")
                        ) { Text("Save Profile Locally") }
                    }
                }

                // Quick Mesh & Friend Ping Actions
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onToggleLanMesh,
                        modifier = Modifier.weight(1f).testTag("comms_toggle_lan_button")
                    ) {
                        Text(if (isLanMeshRunning) "LAN Mesh ON" else "Start LAN Mesh", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onShareInvite,
                        modifier = Modifier.weight(1f).testTag("comms_share_invite_button")
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Share Invite", maxLines = 1)
                    }
                }
                OutlinedButton(
                    onClick = onImportInvite,
                    modifier = Modifier.fillMaxWidth().testTag("comms_import_invite_button")
                ) {
                    Text("Import Friend Invite / Relay (.nexus.json)", style = MaterialTheme.typography.labelSmall)
                }
                Button(
                    onClick = onPingNearby,
                    modifier = Modifier.fillMaxWidth().testTag("comms_ping_nearby_button")
                ) {
                    Icon(Icons.Filled.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Ping Nearby to Add Friend", maxLines = 1)
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun BannerMediaRenderer(bannerPath: String?, modifier: Modifier = Modifier) {
    if (bannerPath.isNullOrBlank()) return
    val file = remember(bannerPath) { File(bannerPath) }
    if (!file.exists()) return
    val isGif = remember(bannerPath) { bannerPath.endsWith(".gif", ignoreCase = true) }

    if (isGif && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                }
            },
            update = { view ->
                runCatching {
                    val src = ImageDecoder.createSource(file)
                    val drawable = ImageDecoder.decodeDrawable(src)
                    view.setImageDrawable(drawable)
                    if (drawable is AnimatedImageDrawable) drawable.start()
                }.onFailure {
                    val bmp = BitmapFactory.decodeFile(file.absolutePath)
                    if (bmp != null) view.setImageBitmap(bmp)
                }
            }
        )
    } else {
        val bmp = remember(bannerPath) {
            runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        }
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Profile banner",
                contentScale = ContentScale.Crop,
                modifier = modifier
            )
        }
    }
}
