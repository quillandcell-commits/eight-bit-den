package com.quillandcell.eightbitden.ui.library

import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quillandcell.eightbitden.covers.Covers
import com.quillandcell.eightbitden.data.db.GameEntity
import com.quillandcell.eightbitden.rom.NesHeader

/** Short, friendly labels for the library ("USA", "6-button"...). */
internal fun GameEntity.regionLabel(): String? =
    runCatching { NesHeader.DisplayRegion.valueOf(region ?: "") }.getOrNull()
        ?.takeIf { it != NesHeader.DisplayRegion.UNKNOWN }?.label

/** The badge: unsupported hardware first (so nobody wonders why it won't run), else a feature. */
internal fun GameEntity.chipLabel(): String? {
    return runCatching { NesHeader.Feature.valueOf(chip ?: "") }.getOrNull()?.label
}

/** "Cartridge · NES" / "Disk · FDS" / "Music · NSF": system and file format, for the list view. */
internal fun GameEntity.formatLabel(): String {
    val kind = runCatching { NesHeader.Kind.valueOf(mapMode ?: "") }.getOrNull()?.label ?: "Game"
    return "$kind · ${fileName.substringAfterLast('.', "").uppercase()}"
}

/** The app's cover art (set in DenApp). Null in previews: tiles then show the generated art. */
val LocalCovers = compositionLocalOf<Covers?> { null }

// The Den palette (Theme.kt): tiles for games without art use these, never a broken picture.
private val TileNight = Color(0xFF121218)
private val TileCharcoal = Color(0xFF2B2B33)
private val TileCream = Color(0xFFFFF4E0)
private val TileAccents = listOf(Color(0xFFFF6B5E), Color(0xFF9FB7FF), Color(0xFFFFC857), Color(0xFF7FD6B0))

/**
 * A game's cover: the player's own picture, a local image, downloaded box art, or (when there
 * is none) a generated tile with the title in the app's colours. [aspect] is width / height:
 * 3:4 for library tiles (box art), 4:3 for the "continue playing" row (screenshots).
 */
@Composable
fun GameCover(game: GameEntity, modifier: Modifier = Modifier, aspect: Float = 3f / 4f, showTitle: Boolean = true, showBadges: Boolean = true) {
    val covers = LocalCovers.current
    val version by (covers?.version ?: kotlinx.coroutines.flow.MutableStateFlow(0)).collectAsState()
    val picture by produceState<ImageBitmap?>(null, game.id, game.coverPath, game.localCoverUri, game.crc32, version) {
        value = covers?.picture(game)
    }
    val accent = TileAccents[((game.crc32 and 0xFFFFFFFFL) % TileAccents.size).toInt()]
    Box(
        modifier
            .aspectRatio(aspect)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.verticalGradient(listOf(TileCharcoal, TileNight))),
    ) {
        val img = picture
        if (img != null) {
            // Box art fills the tile; a landscape screenshot is shown whole on the tile colour.
            val portraitish = img.width <= img.height * aspect * 1.25f
            Image(
                img, contentDescription = null,
                contentScale = if (portraitish) ContentScale.Crop else ContentScale.Fit,
                filterQuality = if (img.width < 300) FilterQuality.None else FilterQuality.Medium,
                modifier = Modifier.fillMaxSize(),
            )
            if (showTitle && !portraitish) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))))
                Text(
                    game.displayTitle, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
                )
            }
        } else {
            PlaceholderArt(game.displayTitle, accent, showTitle)
        }
        if (showBadges) game.chipLabel()?.let { chip ->
            Surface(
                color = Color.Black.copy(alpha = 0.55f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
            ) {
                Text(chip, color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }
        if (showBadges && game.isFavorite) {
            Icon(
                Icons.Filled.Favorite, contentDescription = "Favorite", tint = Color(0xFFF2B8C6),
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(18.dp),
            )
        }
    }
}

/** Generated tile: accent stripe, big faint initial, cartridge glyph and the title in cream. */
@Composable
private fun PlaceholderArt(title: String, accent: Color, showTitle: Boolean) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val small = maxWidth < 90.dp
        val density = LocalDensity.current
        Box(Modifier.fillMaxWidth().height(if (small) 4.dp else 6.dp).background(accent))
        Text(
            title.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?",
            color = accent.copy(alpha = if (small) 0.5f else 0.22f),
            fontSize = with(density) { (maxWidth * 0.55f).toSp() },
            fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.Center).padding(bottom = if (small) 0.dp else 24.dp),
        )
        if (!small) Icon(
            CartridgeGlyph, contentDescription = null, tint = accent.copy(alpha = 0.9f),
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 10.dp).size(20.dp),
        )
        if (showTitle && !small) {
            Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                Box(Modifier.width(24.dp).height(3.dp).background(accent))
                Text(
                    title, color = TileCream, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                    maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/** Grid tile: tap to play, ⋮ (or long-press) for details and cover options. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GameCard(game: GameEntity, onPlay: () -> Unit, onDetails: () -> Unit, modifier: Modifier = Modifier) {
    Card(modifier.fillMaxWidth().combinedClickable(onClickLabel = "Play", onLongClickLabel = "Game details and cover", onClick = onPlay, onLongClick = onDetails)) {
        Column {
            GameCover(game, Modifier.fillMaxWidth(), showTitle = false)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(start = 10.dp, top = 6.dp, bottom = 8.dp)) {
                    Text(game.displayTitle, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(game.regionLabel(), game.fileName.substringAfterLast('.').uppercase()).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDetails) { Icon(Icons.Filled.MoreVert, contentDescription = "Details for ${game.displayTitle}") }
            }
        }
    }
}

/** List row: small cover, title, system / format and when it was last played. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GameListRow(game: GameEntity, onPlay: () -> Unit, onDetails: () -> Unit, modifier: Modifier = Modifier) {
    Card(modifier.fillMaxWidth().combinedClickable(onClickLabel = "Play", onLongClickLabel = "Game details and cover", onClick = onPlay, onLongClick = onDetails)) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GameCover(game, Modifier.height(72.dp), showTitle = false, showBadges = false)
            Column(Modifier.weight(1f)) {
                Text(game.displayTitle, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(game.formatLabel(), game.regionLabel()).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    game.lastPlayedAt?.let { "Last played " + DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) }
                        ?: "Not played yet",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDetails) { Icon(Icons.Filled.MoreVert, contentDescription = "Details for ${game.displayTitle}") }
        }
    }
}

/** Compact card for the "Continue playing" row. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecentGameCard(game: GameEntity, onPlay: () -> Unit, onDetails: () -> Unit) {
    Column(
        Modifier.width(150.dp).clip(RoundedCornerShape(12.dp)).combinedClickable(onClickLabel = "Play", onLongClickLabel = "Game details", onClick = onPlay, onLongClick = onDetails),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        GameCover(game, Modifier.fillMaxWidth(), aspect = 4f / 3f)
        Text(formatPlayTime(game.playTimeSeconds), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun formatPlayTime(seconds: Long): String = when {
    seconds < 60 -> "Just started"
    seconds < 3600 -> "${seconds / 60} min played"
    else -> "%.1f h played".format(seconds / 3600.0)
}

// ---- small icons (material-icons-core has no grid / sort / cartridge icons) ----

internal val GridViewIcon: ImageVector by lazy {
    ImageVector.Builder("GridView", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(3f, 3f); horizontalLineTo(11f); verticalLineTo(11f); horizontalLineTo(3f); close()
            moveTo(13f, 3f); horizontalLineTo(21f); verticalLineTo(11f); horizontalLineTo(13f); close()
            moveTo(3f, 13f); horizontalLineTo(11f); verticalLineTo(21f); horizontalLineTo(3f); close()
            moveTo(13f, 13f); horizontalLineTo(21f); verticalLineTo(21f); horizontalLineTo(13f); close()
        }
    }.build()
}

internal val ListViewIcon: ImageVector by lazy {
    ImageVector.Builder("ListView", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            for (y in listOf(4f, 10.5f, 17f)) {
                moveTo(3f, y); horizontalLineTo(7f); verticalLineTo(y + 3f); horizontalLineTo(3f); close()
                moveTo(9f, y); horizontalLineTo(21f); verticalLineTo(y + 3f); horizontalLineTo(9f); close()
            }
        }
    }.build()
}

internal val SortIcon: ImageVector by lazy {
    ImageVector.Builder("Sort", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(3f, 5f); horizontalLineTo(21f); verticalLineTo(7.5f); horizontalLineTo(3f); close()
            moveTo(3f, 10.75f); horizontalLineTo(15f); verticalLineTo(13.25f); horizontalLineTo(3f); close()
            moveTo(3f, 16.5f); horizontalLineTo(9f); verticalLineTo(19f); horizontalLineTo(3f); close()
        }
    }.build()
}

private val CartridgeGlyph: ImageVector by lazy {
    ImageVector.Builder("Cartridge", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            moveTo(4f, 3f); horizontalLineTo(20f); verticalLineTo(18f); horizontalLineTo(18f); verticalLineTo(21f)
            horizontalLineTo(6f); verticalLineTo(18f); horizontalLineTo(4f); close()
            moveTo(7f, 6f); verticalLineTo(12f); horizontalLineTo(17f); verticalLineTo(6f); close()
        }
    }.build()
}
