package app.pensel.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.pensel.core.designsystem.R
import app.pensel.core.designsystem.theme.LocalThemeChoice
import app.pensel.core.designsystem.theme.LocalPro
import app.pensel.core.designsystem.theme.Accent
import app.pensel.core.designsystem.theme.swatch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.pensel.core.designsystem.theme.Radii
import app.pensel.core.designsystem.theme.ThemeMode
import app.pensel.core.designsystem.theme.ColorSource
import app.pensel.core.designsystem.theme.systemColorsAvailable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp

/** System / Light / Dark as a choice group, wired to the app's theme setting. */
@Composable
fun ThemeChoiceGroup(modifier: Modifier = Modifier) {
    val choice = LocalThemeChoice.current
    ChoiceGroup(ThemeMode.entries, choice.mode, choice.onChange, label = { it.label() }, modifier = modifier)
}

/** Pensel / System colours as a choice group (nothing where the system has no Material You colours). */
@Composable
fun ColorSourceChoiceGroup(modifier: Modifier = Modifier) {
    if (!systemColorsAvailable) return
    val choice = LocalThemeChoice.current
    Column(modifier) {
        ChoiceGroup(ColorSource.entries, choice.colors, choice.onColorsChange, label = { it.label() })
        if (choice.colors == ColorSource.System) {
            Text(
                stringResource(R.string.colors_system_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp, start = 4.dp),
            )
        }
    }
}

/**
 * An icon button with a menu of the theme modes, colour sources and accents (for app bars). It stays open while choosing,
 * so a theme, colours and an accent can be tried in one go; tapping outside closes it.
 */
@Composable
fun ThemeMenuButton(modifier: Modifier = Modifier) {
    val choice = LocalThemeChoice.current
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Rounded.Contrast, contentDescription = stringResource(R.string.theme_title))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, shape = RoundedCornerShape(Radii.m)) {
            ThemeMode.entries.forEach { mode ->
                DropdownMenuItem(
                    text = { Text(mode.label()) },
                    trailingIcon = { if (mode == choice.mode) Icon(Icons.Rounded.Check, contentDescription = null) },
                    onClick = { choice.onChange(mode) },
                )
            }
            if (systemColorsAvailable) {
                HorizontalDivider()
                ColorSource.entries.forEach { source ->
                    DropdownMenuItem(
                        text = { Text(source.menuLabel()) },
                        trailingIcon = { if (source == choice.colors) Icon(Icons.Rounded.Check, contentDescription = null) },
                        onClick = { choice.onColorsChange(source) },
                    )
                }
            }
            HorizontalDivider()
            Text(
                stringResource(R.string.accent_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, top = 8.dp, end = 12.dp),
            )
            AccentPicker(Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
        }
    }
}

@Composable
fun ThemeMode.label(): String = stringResource(
    when (this) {
        ThemeMode.System -> R.string.theme_system
        ThemeMode.Light -> R.string.theme_light
        ThemeMode.Dark -> R.string.theme_dark
    },
)

@Composable
fun ColorSource.label(): String = stringResource(
    when (this) {
        ColorSource.Pensel -> R.string.colors_pensel
        ColorSource.System -> R.string.colors_system
    },
)

@Composable
private fun ColorSource.menuLabel(): String = stringResource(
    when (this) {
        ColorSource.Pensel -> R.string.colors_pensel_menu
        ColorSource.System -> R.string.colors_system_menu
    },
)

/**
 * The accent colours as a row of swatches (decision 0011). Pro accents show a lock until Pro is unlocked; tapping one
 * then opens the Pro sheet. While the system's Material You colours are in use (they bring their own accent) the
 * swatches are greyed out; tapping one switches back to Pensel's colours with that accent.
 */
@Composable
fun AccentPicker(modifier: Modifier = Modifier) {
    val choice = LocalThemeChoice.current
    val inactive = choice.colors == ColorSource.System && systemColorsAvailable
    val pro = LocalPro.current
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    // As wide as the row of swatches, so the note below wraps instead of widening a menu or panel.
    Column(modifier.width(IntrinsicSize.Min)) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Accent.entries.forEach { accent ->
            val locked = accent.pro && !pro.unlocked
            val selected = accent == choice.accent && !inactive
            val name = if (locked) stringResource(R.string.accent_locked, accent.label()) else accent.label()
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .selectable(selected = selected, role = Role.RadioButton) {
                        when {
                            locked -> pro.onUnlock()
                            else -> {
                                if (inactive) choice.onColorsChange(ColorSource.Pensel)
                                choice.onAccentChange(accent)
                            }
                        }
                    }
                    .semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) {
                val ring = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent
                Box(
                    Modifier.size(40.dp).border(2.dp, ring, CircleShape).padding(4.dp).clip(CircleShape)
                        .alpha(if (inactive) InactiveAlpha else 1f)
                        .background(accent.swatch(dark)),
                    contentAlignment = Alignment.Center,
                ) {
                    val onSwatch = if (accent.swatch(dark).luminance() > 0.4f) Color.Black else Color.White
                    when {
                        locked -> Icon(Icons.Rounded.Lock, contentDescription = null, tint = onSwatch.copy(alpha = 0.8f), modifier = Modifier.size(14.dp))
                        selected -> Icon(Icons.Rounded.Check, contentDescription = null, tint = onSwatch, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
    if (inactive) {
        Text(
            stringResource(R.string.accent_system_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, start = 4.dp),
        )
    }
    }
}

/** Material's "disabled" emphasis: the swatches stay recognisable but clearly not in use. */
private const val InactiveAlpha = 0.38f

@Composable
fun Accent.label(): String = stringResource(
    when (this) {
        Accent.Turquoise -> R.string.accent_turquoise
        Accent.Indigo -> R.string.accent_indigo
        Accent.Petrol -> R.string.accent_petrol
        Accent.Forest -> R.string.accent_forest
        Accent.Violet -> R.string.accent_violet
        Accent.Amber -> R.string.accent_amber
        Accent.Graphite -> R.string.accent_graphite
    },
)
