package io.github.kurox313.roomtop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kurox313.roomtop.Roomtop

/** The small menu that appears over your palm (or with the left controller's menu button). */
@Composable
fun PalmMenu(roomtop: Roomtop) {
    val s by roomtop.settings.flow.collectAsState()
    val cinema by roomtop.panels.cinemaPanelId.collectAsState()
    val open by roomtop.panels.openPanels.collectAsState()
    RoomtopTheme(s.accentArgb) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(36.dp))
                .background(Color(0xE61C1E26))
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MenuButton(Icons.Filled.Home, "Home") { roomtop.actions.openHome(); roomtop.actions.hidePalmMenu() }
                MenuButton(Icons.Filled.MyLocation, "Gather (${open.count { it.spec.movable }})") { roomtop.panels.recallAll(); roomtop.actions.hidePalmMenu() }
                if (cinema != null) {
                    MenuButton(Icons.Filled.Movie, "End cinema") { roomtop.panels.exitCinema(); roomtop.actions.hidePalmMenu() }
                }
                MenuButton(Icons.Filled.Settings, "Settings") { roomtop.actions.openSettings(); roomtop.actions.hidePalmMenu() }
                MenuButton(Icons.Filled.Close, "Close") { roomtop.actions.hidePalmMenu() }
            }
        }
    }
}

@Composable
private fun MenuButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(6.dp)) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(Color(0x40FFFFFF)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, color = Color.White, fontSize = 13.sp)
    }
}
