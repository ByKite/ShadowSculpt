package com.bykite.shadowsculpt.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text

/**
 * Museum Spotlight Gallery visual design language for ShadowSculpt.
 *
 * Distinct from cyber/neon dark-blue panels: warm obsidian plaster, champagne gold accents,
 * museum alabaster typography, and celadon cool spotlight counterpoint.
 */
object GalleryPalette {
    val ObsidianBg = Color(0xFF121114)
    val GalleryCard = Color(0xFF1C1A1F)
    val GalleryCardElevated = Color(0xFF252228)
    val HairlineBorder = Color(0xFF35303A)

    val AlabasterText = Color(0xFFF7F2E8)
    val MutedStoneText = Color(0xFFC2BAB0)
    val DimStoneText = Color(0xFFA0988E)

    val ChampagneGold = Color(0xFFE8BE70)
    val ChampagneGoldSoft = Color(0x33E8BE70)
    val WarmAmberGlow = Color(0xFFF7E0B2)

    val CeladonJade = Color(0xFF68CFC5)
    val CeladonSoft = Color(0x3368CFC5)

    val LunarSilver = Color(0xFF9FB2DF)
    val LunarSoft = Color(0x339FB2DF)

    val TerracottaAlert = Color(0xFFE5785B)
    val TerracottaSoft = Color(0x33E5785B)

    val EmeraldValid = Color(0xFF78C79B)
    val EmeraldSoft = Color(0x2E78C79B)
}

@Composable
fun GalleryPanelScaffold(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val bgBrush = Brush.verticalGradient(
        colors = listOf(Color(0xFF18161B), GalleryPalette.ObsidianBg)
    )
    Box(
        modifier = modifier
            .background(bgBrush, RoundedCornerShape(24.dp))
            .border(1.dp, GalleryPalette.HairlineBorder, RoundedCornerShape(24.dp))
            .padding(16.dp)
    ) {
        content()
    }
}

@Composable
fun GalleryPillButton(
    label: String,
    selected: Boolean,
    accent: Color = GalleryPalette.ChampagneGold,
    enabled: Boolean = true,
    semanticId: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg = if (selected && enabled) accent.copy(alpha = 0.22f) else GalleryPalette.GalleryCardElevated
    val borderColor = if (selected && enabled) accent else GalleryPalette.HairlineBorder
    val textColor = if (selected && enabled) GalleryPalette.AlabasterText else GalleryPalette.MutedStoneText

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.36f)
            .then(if (semanticId != null) Modifier.semantics { contentDescription = semanticId } else Modifier)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 12.sp,
            fontWeight = if (selected && enabled) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * High-contrast dark-surface pill chip designed for PICO OS's light-frosted floating [Toolbar].
 */
@Composable
fun GalleryToolbarChip(
    label: String,
    selected: Boolean,
    accent: Color = GalleryPalette.ChampagneGold,
    primaryFilled: Boolean = false,
    enabled: Boolean = true,
    semanticId: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg = when {
        primaryFilled -> accent
        selected -> Color(0xFF1A171F)
        else -> Color(0xFF232028)
    }
    val borderColor = when {
        primaryFilled -> accent
        selected -> accent
        else -> Color(0xFF474150)
    }
    val textColor = when {
        primaryFilled -> Color(0xFF15120E)
        selected -> accent
        else -> GalleryPalette.AlabasterText
    }
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.36f)
            .then(if (semanticId != null) Modifier.semantics { contentDescription = semanticId } else Modifier)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(if (selected || primaryFilled) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 13.sp,
            fontWeight = if (selected || primaryFilled) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun GalleryActionButton(
    label: String,
    accent: Color = GalleryPalette.ChampagneGold,
    filled: Boolean = false,
    enabled: Boolean = true,
    semanticId: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg = if (filled) accent else accent.copy(alpha = 0.16f)
    val fg = if (filled) Color(0xFF15120E) else accent
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.36f)
            .then(if (semanticId != null) Modifier.semantics { contentDescription = semanticId } else Modifier)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.dp, accent.copy(alpha = if (filled) 1f else 0.55f), RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun MatchProgressBar(
    label: String,
    ratio: Float,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val pct = (ratio.coerceIn(0f, 1f) * 100f).toInt()
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, color = GalleryPalette.MutedStoneText, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(
                text = "$pct%",
                color = if (pct >= 90) GalleryPalette.ChampagneGold else accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(9.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Color(0xFF2F2A36))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(ratio.coerceIn(0.02f, 1f))
                    .height(9.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (pct >= 90) GalleryPalette.ChampagneGold else accent)
            )
        }
    }
}
