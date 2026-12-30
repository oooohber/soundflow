package com.soundflow.remote.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundflow.remote.model.MediaState
import com.soundflow.remote.ui.decodeThumbnailBitmap
import com.soundflow.remote.ui.theme.FluidSurface
import com.soundflow.remote.ui.theme.StudioColors
import com.soundflow.remote.ui.theme.TactilePressContainer

private fun badgeColor(label: String): Color {
    val l = label.lowercase()
    return when {
        l.contains("spotify") -> Color(0xFF1DB954)
        l.contains("yt") || l.contains("youtube") -> Color(0xFFFF4D6A)
        else -> StudioColors.Cyan
    }
}

@Composable
fun MediaBar(
    media: MediaState,
    onAction: (String) -> Unit,
    onOpenLyrics: () -> Unit = {},
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    accent: Color = StudioColors.Mint,
) {
    val bitmap = remember(media.thumbnailB64) {
        decodeThumbnailBitmap(media.thumbnailB64)?.asImageBitmap()
    }

    val badgeTint = badgeColor(media.sourceLabel)
    val artCorner = if (compact) 7.dp else 10.dp
    val artSize = if (compact) 30.dp else 42.dp

    FluidSurface(
        modifier = modifier.then(if (compact) Modifier else Modifier.fillMaxWidth()),
        radius = if (compact) 12.dp else 16.dp,
        containerColor = Color.White.copy(alpha = 0.055f),
        rimColor = Color.Transparent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (compact) 6.dp else 10.dp,
                    vertical = if (compact) 4.dp else 8.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 10.dp),
        ) {
            // Album art + track info (tactile open Lyrics)
            TactilePressContainer(
                onClick = onOpenLyrics,
                modifier = Modifier.weight(1f),
                pressScale = 0.975f,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 10.dp),
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(artSize)
                                .clip(RoundedCornerShape(artCorner)),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(artSize)
                                .background(Color.White.copy(alpha = 0.07f), RoundedCornerShape(artCorner)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = StudioColors.Dim,
                                modifier = Modifier.size(if (compact) 15.dp else 20.dp),
                            )
                        }
                    }

                    if (compact) {
                        Text(
                            text = if (media.available && media.title.isNotBlank()) media.title else "Spotify / YT Music",
                            color = StudioColors.Text,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (media.available && media.sourceLabel.isNotBlank()) {
                                    Text(
                                        text = media.sourceLabel,
                                        color = badgeTint,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        modifier = Modifier
                                            .background(
                                                badgeTint.copy(alpha = 0.14f),
                                                RoundedCornerShape(5.dp),
                                            )
                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                    )
                                }
                                Text(
                                    text = if (media.available && media.title.isNotBlank()) media.title else "Spotify / YT Music",
                                    color = StudioColors.Text,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = if (media.available && media.artist.isNotBlank()) media.artist else "Aguardando Spotify ou navegador",
                                color = StudioColors.Muted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Borderless subtle transport controls with tactile press scale
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 3.dp),
            ) {
                TactilePressContainer(
                    onClick = onOpenLyrics,
                    pressScale = 0.90f,
                    modifier = Modifier
                        .size(if (compact) 28.dp else 32.dp)
                        .clip(CircleShape),
                ) {
                    Box(
                        modifier = Modifier.matchParentSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Default.Lyrics,
                            contentDescription = "Letras",
                            tint = StudioColors.Cyan,
                            modifier = Modifier.size(if (compact) 15.dp else 17.dp),
                        )
                    }
                }

                TactilePressContainer(
                    onClick = { onAction("previous") },
                    pressScale = 0.90f,
                    modifier = Modifier
                        .size(if (compact) 28.dp else 32.dp)
                        .clip(CircleShape),
                ) {
                    Box(
                        modifier = Modifier.matchParentSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Default.SkipPrevious,
                            contentDescription = "Anterior",
                            tint = StudioColors.Text,
                            modifier = Modifier.size(if (compact) 16.dp else 19.dp),
                        )
                    }
                }

                TactilePressContainer(
                    onClick = { onAction("play_pause") },
                    pressScale = 0.92f,
                    modifier = Modifier
                        .size(if (compact) 30.dp else 34.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.20f), CircleShape),
                ) {
                    Box(
                        modifier = Modifier.matchParentSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (media.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play/Pause",
                            tint = accent,
                            modifier = Modifier.size(if (compact) 17.dp else 20.dp),
                        )
                    }
                }

                TactilePressContainer(
                    onClick = { onAction("next") },
                    pressScale = 0.90f,
                    modifier = Modifier
                        .size(if (compact) 28.dp else 32.dp)
                        .clip(CircleShape),
                ) {
                    Box(
                        modifier = Modifier.matchParentSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Default.SkipNext,
                            contentDescription = "Próxima",
                            tint = StudioColors.Text,
                            modifier = Modifier.size(if (compact) 16.dp else 19.dp),
                        )
                    }
                }
            }
        }
    }
}
