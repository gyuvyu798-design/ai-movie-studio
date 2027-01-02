package com.raj.aimoviestudio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val RajYellow = Color(0xFFFFD400)
private val RajPanel = Color(0xFF17191F)
private val RajTrack = Color(0xFF252832)

/**
 * Interactive clip-lane panel. The parent owns the source list so the exact same
 * ordering is consumed by preview and export. This first editor iteration exposes
 * real reorder/delete actions while later iterations add source-time handles and
 * independently timed audio/text/effect segments.
 */
@Composable
fun EditorTimelinePanel(
    clipNames: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onDelete: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF101115), RoundedCornerShape(18.dp))
            .border(1.dp, Color(0xFF30333B), RoundedCornerShape(18.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("TIMELINE", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Spacer(Modifier.weight(1f))
            Text("${clipNames.size} clips", color = RajYellow, fontSize = 12.sp)
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("00:00", "00:05", "00:10", "00:15", "00:20", "00:25", "00:30").forEach {
                Text(it, color = Color(0xFF8D929D), fontSize = 10.sp, modifier = Modifier.width(76.dp))
            }
        }
        TimelineLaneLabel("VIDEO", "video")
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (clipNames.isEmpty()) {
                Text("Import video clips to begin", color = Color.LightGray, fontSize = 12.sp)
            } else {
                clipNames.forEachIndexed { index, name ->
                    Surface(
                        onClick = { onSelect(index) },
                        color = if (selectedIndex == index) Color(0xFF514400) else Color(0xFF293D36),
                        shape = RoundedCornerShape(8.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            if (selectedIndex == index) 2.dp else 1.dp,
                            if (selectedIndex == index) RajYellow else Color(0xFF477A65)
                        ),
                        modifier = Modifier.width(116.dp).height(54.dp)
                    ) {
                        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.SpaceBetween) {
                            Text("CLIP ${index + 1}", color = RajYellow, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            Text(name, color = Color.White, fontSize = 10.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
        TimelineLaneLabel("AUDIO", "audio")
        TimelineEmptyLane("Add or generate audio in the Audio tools")
        TimelineLaneLabel("VOICE / DUB", "voice")
        TimelineEmptyLane("AI narration track appears after voice generation")
        TimelineLaneLabel("TEXT / SUBTITLE", "text")
        TimelineEmptyLane("Subtitle track appears after caption generation")
        if (selectedIndex in clipNames.indices) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Selected clip ${selectedIndex + 1}", color = Color.White, fontSize = 11.sp)
                Spacer(Modifier.weight(1f))
                OutlinedButton(
                    enabled = selectedIndex > 0,
                    onClick = { onMove(selectedIndex, selectedIndex - 1) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                ) { Text("← Move", color = RajYellow, fontSize = 11.sp) }
                OutlinedButton(
                    enabled = selectedIndex < clipNames.lastIndex,
                    onClick = { onMove(selectedIndex, selectedIndex + 1) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                ) { Text("Move →", color = RajYellow, fontSize = 11.sp) }
                TextButton(onClick = { onDelete(selectedIndex) }) { Text("Delete", color = Color(0xFFFF7777), fontSize = 11.sp) }
            }
        }
    }
}

@Composable
private fun TimelineLaneLabel(title: String, icon: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = RajYellow, fontWeight = FontWeight.SemiBold, fontSize = 10.sp)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f).height(1.dp).background(Color(0xFF343741)))
    }
}

@Composable
private fun TimelineEmptyLane(hint: String) {
    Box(
        Modifier.fillMaxWidth().height(34.dp)
            .background(RajTrack, RoundedCornerShape(6.dp))
            .border(1.dp, Color(0xFF343741), RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(hint, color = Color(0xFF9297A2), fontSize = 10.sp)
    }
}
