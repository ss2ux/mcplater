package com.ss2ux.mplater

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrackListSheet(
    album: Album,
    nowId: String?,
    onPick: (Track) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E1E1E)
    ) {
        Text(
            album.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = PWhite,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
        )
        Text(
            "${album.artist} · ${album.tracks.size}곡", fontSize = 12.sp, color = PDim,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            items(album.tracks.size) { index ->
                val t = album.tracks[index]
                val isCurrent = nowId == t.id.toString()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(t) }
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${t.trackNo % 1000}", color = PDim, fontSize = 13.sp,
                        modifier = Modifier.size(width = 32.dp, height = 20.dp)
                    )
                    Text(
                        t.title, modifier = Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                        color = if (isCurrent) PWhite else LyricOtherColor
                    )
                    Text(formatTime(t.durationMs), color = PDim, fontSize = 12.sp)
                }
            }
        }
    }
}
