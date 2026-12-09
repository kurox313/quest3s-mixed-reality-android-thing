package io.github.kurox313.roomtop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kurox313.roomtop.BuildConfig
import io.github.kurox313.roomtop.Roomtop
import io.github.kurox313.roomtop.data.Hand
import io.github.kurox313.roomtop.data.KeyboardMode
import kotlin.math.roundToInt

/** Every change here is saved the moment you make it. */
@Composable
fun SettingsScreen(roomtop: Roomtop, windowId: () -> String) {
    val s by roomtop.settings.flow.collectAsState()
    val layouts by roomtop.layouts.flow.collectAsState()
    val update = roomtop.settings::update

    RoomtopTheme(s.accentArgb) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 36.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Settings", fontSize = 34.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            Text("Changes save instantly.", color = Color(0xAAFFFFFF), fontSize = 15.sp)

            Section("Look")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Accent", Modifier.width(220.dp))
                accentChoices.forEach { c ->
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color(c.toInt()))
                            .border(if (c == s.accentArgb) 3.dp else 0.dp, Color.White, CircleShape)
                            .clickable { update { it.copy(accentArgb = c) } },
                    )
                }
            }
            SliderRow("Window glass", "${(s.glassOpacity * 100).roundToInt()}%", s.glassOpacity, 0.15f..1f) { v -> update { it.copy(glassOpacity = v) } }

            Section("Windows")
            SliderRow("Home distance", "%.1f m".format(s.homeDistance), s.homeDistance, 0.6f..2.5f) { v -> update { it.copy(homeDistance = v) } }
            ToggleRow("Snap to walls and desks", s.snapToSurfaces) { v -> update { it.copy(snapToSurfaces = v) } }
            ToggleRow("Reopen my windows when Roomtop starts", s.reopenWindowsOnStart) { v -> update { it.copy(reopenWindowsOnStart = v) } }
            ActionRow("Bring all windows in front of me") { roomtop.panels.recallAll() }

            Section("Room layouts")
            val room = roomtop.panels.currentRoomUuid
            val profiles = layouts.profiles.filter { it.roomUuid == room }
            val activeId = roomtop.panels.currentProfileId
            profiles.forEach { p ->
                ChoiceRow(
                    label = p.name + "  ·  ${p.panels.size} windows",
                    selected = p.id == activeId,
                    onSelect = { roomtop.panels.switchProfile(p.id) },
                    trailing = if (profiles.size > 1) ("Delete" to { roomtop.layouts.delete(p.id); if (p.id == activeId) roomtop.panels.switchProfile(roomtop.layouts.activeProfile(room).id) }) else null,
                )
            }
            var newName by remember { mutableStateOf("") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoomtopTextField(newName, { newName = it }, "New layout name, like Desk or Bed", roomtop.keyboard, windowId(), Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                Pill("Save current as new") {
                    roomtop.panels.saveNow()
                    val created = roomtop.layouts.create(room, newName.ifBlank { "Layout ${profiles.size + 1}" }, copyFrom = activeId)
                    newName = ""
                    roomtop.panels.switchProfile(created.id)
                }
            }

            Section("Palm menu")
            ToggleRow("Open the menu by showing your palm", s.palmMenuEnabled) { v -> update { it.copy(palmMenuEnabled = v) } }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Hand", Modifier.width(220.dp))
                Hand.entries.forEach { h -> Chip(h.name.lowercase().replaceFirstChar { it.uppercase() }, s.palmMenuHand == h) { update { it.copy(palmMenuHand = h) } } }
            }
            ToggleRow("It opens with the back of my hand (flip)", s.palmMenuFlipped) { v -> update { it.copy(palmMenuFlipped = v) } }
            Text("With controllers, press the menu button on the left controller.", color = Color(0xAAFFFFFF), fontSize = 14.sp)

            Section("Keyboard")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Chip("Roomtop keyboard", s.keyboardMode == KeyboardMode.BUILT_IN) { update { it.copy(keyboardMode = KeyboardMode.BUILT_IN) } }
                Chip("System keyboard", s.keyboardMode == KeyboardMode.SYSTEM) { update { it.copy(keyboardMode = KeyboardMode.SYSTEM) } }
            }

            Section("Cinema mode")
            SliderRow("Dim the room", "${(s.cinemaDim * 100).roundToInt()}%", s.cinemaDim, 0f..1f) { v -> update { it.copy(cinemaDim = v) } }

            Section("Battery and speed")
            SliderRow(
                "Pause unseen windows after",
                if (s.sleepAfterSeconds == 0) "never" else "${s.sleepAfterSeconds} s",
                s.sleepAfterSeconds.toFloat(), 0f..30f,
            ) { v -> update { it.copy(sleepAfterSeconds = v.roundToInt()) } }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Label("Refresh rate", Modifier.width(220.dp))
                listOf(72, 90, 120).forEach { hz -> Chip("$hz Hz", s.refreshRate == hz) { update { it.copy(refreshRate = hz) } } }
            }
            Text("72 Hz lasts longest on battery.", color = Color(0xAAFFFFFF), fontSize = 14.sp)

            Section("Websites")
            ToggleRow("Ask for desktop versions of sites", s.desktopWebsites) { v -> update { it.copy(desktopWebsites = v) } }

            Section("About")
            Text("Roomtop ${BuildConfig.VERSION_NAME}. Free software under the GPL-3.0 license.", color = Color.White, fontSize = 15.sp)
            Text("Report bugs and share plugins on GitHub: kurox313/quest3s-mixed-reality-android-thing", color = Color(0xAAFFFFFF), fontSize = 14.sp)
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(14.dp))
    Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun Label(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Color.White, fontSize = 17.sp, modifier = modifier)
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onChange(!checked) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SliderRow(label: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label(label, Modifier.width(220.dp))
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f))
        Text(valueText, color = Color.White, fontSize = 15.sp, modifier = Modifier.width(80.dp).padding(start = 12.dp))
    }
}

@Composable
private fun ActionRow(label: String, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label(label, Modifier.weight(1f))
        Pill("Do it", onClick)
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onSelect: () -> Unit, trailing: Pair<String, () -> Unit>?) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.3f) else Color(0x14FFFFFF))
            .clickable(onClick = onSelect)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label((if (selected) "✓  " else "") + label, Modifier.weight(1f))
        trailing?.let { (text, action) -> Pill(text, action) }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary else Color(0x22FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) { Text(label, color = Color.White, fontSize = 15.sp) }
}

@Composable
private fun Pill(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0x33FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) { Text(label, color = Color.White, fontSize = 15.sp) }
}
