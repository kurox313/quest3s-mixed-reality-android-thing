package io.github.kurox313.roomtop.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kurox313.roomtop.Roomtop
import io.github.kurox313.roomtop.apps.InstalledApp
import io.github.kurox313.roomtop.data.Favorite
import io.github.kurox313.roomtop.plugins.LauncherExtensions
import io.github.kurox313.roomtop.spatial.RoomAnchors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private enum class HomeTab(val label: String) { APPS("Apps"), WEBSITES("Websites"), WIDGETS("Widgets") }

@Composable
fun HomeScreen(roomtop: Roomtop, windowId: () -> String) {
    val settings by roomtop.settings.flow.collectAsState()
    val roomStatus by roomtop.rooms.status.collectAsState()
    var tab by remember { mutableStateOf(HomeTab.APPS) }
    var query by remember { mutableStateOf("") }
    var refreshKey by remember { mutableStateOf(0) }

    val apps by produceState(initialValue = emptyList<InstalledApp>(), refreshKey) {
        value = withContext(Dispatchers.IO) { roomtop.apps.load() }
    }

    RoomtopTheme(settings.accentArgb) {
        Column(Modifier.fillMaxSize().padding(horizontal = 36.dp, vertical = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Clock()
                Spacer(Modifier.weight(1f))
                RoomChip(roomStatus) { roomtop.rooms.requestScan() }
                Spacer(Modifier.width(12.dp))
                RoundIconButton(onClick = { roomtop.actions.openSettings() }) {
                    Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = Color.White)
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SegmentedTabs(tab) { tab = it; refreshKey++ }
                Spacer(Modifier.width(20.dp))
                RoomtopTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = when (tab) {
                        HomeTab.APPS -> "Search apps"
                        HomeTab.WEBSITES -> "Search or type a website"
                        HomeTab.WIDGETS -> "Search widgets"
                    },
                    keyboard = roomtop.keyboard,
                    windowId = windowId(),
                    modifier = Modifier.weight(1f),
                    onSubmit = {
                        if (tab == HomeTab.WEBSITES && query.isNotBlank()) {
                            roomtop.actions.openWebsite(query, query)
                            query = ""
                        }
                    },
                )
            }
            Spacer(Modifier.height(24.dp))
            when (tab) {
                HomeTab.APPS -> AppGrid(roomtop, apps, query, settings.pinnedApps, settings.hiddenApps)
                HomeTab.WEBSITES -> WebsiteGrid(roomtop, settings.favorites, query)
                HomeTab.WIDGETS -> WidgetGrid(query)
            }
        }
    }
}

@Composable
private fun Clock() {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            delay(15_000)
        }
    }
    Column {
        Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(now), fontSize = 44.sp, fontWeight = FontWeight.Light, color = Color.White)
        Text(SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(now), fontSize = 16.sp, color = Color(0xCCFFFFFF))
    }
}

@Composable
private fun RoomChip(status: RoomAnchors.Status, onScan: () -> Unit) {
    val (label, needsAction) = when (status) {
        is RoomAnchors.Status.Ready -> "Windows stay in this room" to false
        RoomAnchors.Status.Loading -> "Finding your room…" to false
        RoomAnchors.Status.NoPermission -> "Allow room access to keep windows in place" to false
        RoomAnchors.Status.NoScan -> "Scan your room so windows stay put" to true
        is RoomAnchors.Status.Failed -> "Room not found. Tap to scan again" to true
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (needsAction) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else Color(0x22FFFFFF))
            .clickable(enabled = needsAction, onClick = onScan)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(label, color = Color.White, fontSize = 14.sp)
    }
}

@Composable
private fun SegmentedTabs(selected: HomeTab, onSelect: (HomeTab) -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(26.dp))
            .background(Color(0x22FFFFFF))
            .padding(4.dp),
    ) {
        HomeTab.entries.forEach { t ->
            val on = t == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(22.dp))
                    .background(if (on) Color(0x55FFFFFF) else Color.Transparent)
                    .clickable { onSelect(t) }
                    .padding(horizontal = 22.dp, vertical = 10.dp),
            ) {
                Text(t.label, color = Color.White, fontSize = 17.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppGrid(
    roomtop: Roomtop,
    apps: List<InstalledApp>,
    query: String,
    pinned: List<String>,
    hidden: List<String>,
) {
    val shown = apps
        .filter { it.packageName !in hidden }
        .filter { query.isBlank() || it.label.contains(query, ignoreCase = true) }
        .sortedWith(compareBy<InstalledApp> { val i = pinned.indexOf(it.packageName); if (i < 0) Int.MAX_VALUE else i }.thenBy { it.label.lowercase() })

    if (shown.isEmpty()) {
        Text(
            if (apps.isEmpty()) "Loading apps…" else "No apps match \"$query\"",
            color = Color(0xCCFFFFFF), fontSize = 18.sp,
        )
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(132.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(shown, key = { it.packageName }) { app ->
            var menu by remember { mutableStateOf(false) }
            val icon by produceState<ImageBitmap?>(initialValue = null, app.packageName) {
                value = withContext(Dispatchers.IO) { roomtop.apps.icon(app.packageName)?.asImageBitmap() }
            }
            Box {
                Tile(
                    label = app.label,
                    badge = if (app.isVr) "VR" else null,
                    pinned = app.packageName in pinned,
                    onClick = { roomtop.actions.launchApp(app.packageName) },
                    onLongClick = { menu = true },
                ) {
                    icon?.let { Image(it, contentDescription = null, modifier = Modifier.size(84.dp).clip(CircleShape)) }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    val isPinned = app.packageName in pinned
                    DropdownMenuItem(
                        text = { Text(if (isPinned) "Unpin" else "Pin to top") },
                        onClick = {
                            menu = false
                            roomtop.settings.update {
                                it.copy(pinnedApps = if (isPinned) it.pinnedApps - app.packageName else it.pinnedApps + app.packageName)
                            }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Hide from home") },
                        onClick = {
                            menu = false
                            roomtop.settings.update { it.copy(hiddenApps = it.hiddenApps + app.packageName) }
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WebsiteGrid(roomtop: Roomtop, favorites: List<Favorite>, query: String) {
    var adding by remember { mutableStateOf(false) }
    val shown = favorites.filter { query.isBlank() || it.title.contains(query, true) || it.url.contains(query, true) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(132.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(shown, key = { it.url }) { fav ->
            var menu by remember { mutableStateOf(false) }
            Box {
                Tile(
                    label = fav.title,
                    badge = null,
                    pinned = false,
                    onClick = { roomtop.actions.openWebsite(fav.url, fav.title) },
                    onLongClick = { menu = true },
                ) {
                    LetterIcon(fav.title)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Remove") },
                        onClick = {
                            menu = false
                            roomtop.settings.update { s -> s.copy(favorites = s.favorites.filter { it.url != fav.url }) }
                        },
                    )
                }
            }
        }
        item(key = "add") {
            Tile(label = "Add website", badge = null, pinned = false, onClick = { adding = true }, onLongClick = {}) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
            }
        }
    }
    if (adding) AddWebsiteDialog(roomtop) { adding = false }
}

@Composable
private fun WidgetGrid(query: String) {
    val widgets by LauncherExtensions.widgets.collectAsState()
    val browse by LauncherExtensions.browse.collectAsState()
    val shown = widgets.filter { query.isBlank() || it.title.contains(query, true) || it.subtitle.contains(query, true) }
    if (shown.isEmpty() && browse == null) {
        Text(
            if (widgets.isEmpty()) "No widgets yet. Plugins add them here." else "No widgets match \"$query\"",
            color = Color(0xCCFFFFFF), fontSize = 18.sp,
        )
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(132.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(shown, key = { it.id }) { widget ->
            val icon by produceState<ImageBitmap?>(initialValue = null, widget.id) {
                value = withContext(Dispatchers.IO) { runCatching { widget.icon?.invoke()?.asImageBitmap() }.getOrNull() }
            }
            Tile(label = widget.title, badge = null, pinned = false, onClick = widget.onAdd, onLongClick = {}) {
                val bmp = icon
                if (bmp != null) Image(bmp, contentDescription = null, modifier = Modifier.size(64.dp)) else LetterIcon(widget.title)
            }
        }
        browse?.let { open ->
            item(key = "browse") {
                Tile(label = "Get plugins", badge = null, pinned = false, onClick = open, onLongClick = {}) {
                    Icon(Icons.Filled.Extension, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
                }
            }
        }
    }
}

@Composable
private fun AddWebsiteDialog(roomtop: Roomtop, onDone: () -> Unit) {
    var title by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Add a website") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                RoomtopTextField(title, { title = it }, "Name", roomtop.keyboard, null)
                RoomtopTextField(url, { url = it }, "Address, like example.com", roomtop.keyboard, null)
            }
        },
        confirmButton = {
            TextButton(
                enabled = url.isNotBlank(),
                onClick = {
                    val full = io.github.kurox313.roomtop.web.WebPanelView.toUrl(url)
                    roomtop.settings.update { it.copy(favorites = it.favorites + Favorite(title.ifBlank { url }, full)) }
                    roomtop.keyboard.hide()
                    onDone()
                },
            ) { Text("Add") }
        },
        dismissButton = {
            TextButton(onClick = {
                roomtop.keyboard.hide()
                onDone()
            }) { Text("Cancel") }
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(
    label: String,
    badge: String?,
    pinned: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    Column(
        Modifier
            .clip(RoundedCornerShape(24.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(96.dp).clip(CircleShape).background(Color(0x33FFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            icon()
            if (badge != null) {
                Text(
                    badge,
                    fontSize = 11.sp,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            (if (pinned) "• " else "") + label,
            color = Color.White,
            fontSize = 15.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(120.dp),
        )
    }
}

@Composable
private fun LetterIcon(title: String) {
    Box(
        Modifier.size(84.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center,
    ) {
        if (title.isBlank()) {
            Icon(Icons.Filled.Language, contentDescription = null, tint = Color.White)
        } else {
            Text(title.take(1).uppercase(), fontSize = 36.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun RoundIconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(52.dp).clip(CircleShape).background(Color(0x33FFFFFF)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}
