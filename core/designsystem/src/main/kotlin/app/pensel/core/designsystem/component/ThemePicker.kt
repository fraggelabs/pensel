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

/** An icon button with a menu of the three theme modes (for app bars). */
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
                    onClick = { open = false; choice.onChange(mode) },
                )
            }
            if (systemColorsAvailable) {
                HorizontalDivider()
                ColorSource.entries.forEach { source ->
                    DropdownMenuItem(
                        text = { Text(source.menuLabel()) },
                        trailingIcon = { if (source == choice.colors) Icon(Icons.Rounded.Check, contentDescription = null) },
                        onClick = { open = false; choice.onColorsChange(source) },
                    )
                }
            }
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
