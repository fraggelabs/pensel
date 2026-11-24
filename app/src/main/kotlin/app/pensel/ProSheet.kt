package app.pensel

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.pensel.core.billing.ProManager
import app.pensel.core.billing.ProState
import app.pensel.core.designsystem.theme.Accent
import app.pensel.core.designsystem.theme.Radii
import app.pensel.core.designsystem.theme.Spacing
import app.pensel.core.designsystem.theme.swatch
import kotlinx.coroutines.launch

/**
 * What Pensel Pro gives and the button to buy it (decision 0011). A bottom sheet below 600 dp, a dialog above.
 * Opening it asks Play again, so the price and a purchase made on another device show up.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProSheet(pro: ProManager, developerBuild: Boolean, onDismiss: () -> Unit) {
    val state by pro.state.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val noneFound = stringResource(R.string.pro_restore_none)
    LaunchedEffect(Unit) { pro.refresh() }

    val content: @Composable () -> Unit = {
        ProContent(
            state = state,
            developerBuild = developerBuild,
            onBuy = { (context as? Activity)?.let { activity -> scope.launch { pro.purchase(activity) } } },
            onRestore = {
                scope.launch { if (!pro.refresh()) Toast.makeText(context, noneFound, Toast.LENGTH_LONG).show() }
            },
            onDeveloperUnlock = pro::setDeveloperUnlock,
            onClose = onDismiss,
        )
    }
    BoxWithConstraints {
        if (maxWidth < 600.dp) {
            ModalBottomSheet(onDismissRequest = onDismiss) { content() }
        } else {
            Dialog(onDismissRequest = onDismiss) {
                Surface(shape = RoundedCornerShape(Radii.xl), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Box(Modifier.widthIn(max = 440.dp).padding(top = Spacing.l)) { content() }
                }
            }
        }
    }
}

@Composable
private fun ProContent(
    state: ProState,
    developerBuild: Boolean,
    onBuy: () -> Unit,
    onRestore: () -> Unit,
    onDeveloperUnlock: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.xl).padding(bottom = Spacing.l)
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.pro_title), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(Spacing.xs))
        Text(
            stringResource(R.string.pro_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Spacing.l))
        Feature(Icons.Rounded.Cloud, R.string.pro_sync_title, R.string.pro_sync_body)
        Spacer(Modifier.height(Spacing.m))
        Feature(Icons.Rounded.Palette, R.string.pro_accents_title, R.string.pro_accents_body) {
            val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
            Row(Modifier.padding(top = Spacing.s), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Accent.entries.filter { it.pro }.forEach { accent ->
                    Box(Modifier.size(20.dp).background(accent.swatch(dark), CircleShape))
                }
            }
        }
        Spacer(Modifier.height(Spacing.xl))
        when {
            state.unlocked && !state.developerUnlock -> Text(
                stringResource(R.string.pro_unlocked),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            state.pending -> Text(
                stringResource(R.string.pro_pending),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            else -> {
                Button(onClick = onBuy, enabled = state.price != null, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text(state.price?.let { stringResource(R.string.pro_buy, it) } ?: stringResource(R.string.pro_buy_no_price))
                }
                if (state.price == null) {
                    Text(
                        stringResource(R.string.pro_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = Spacing.s),
                    )
                }
                TextButton(onClick = onRestore) { Text(stringResource(R.string.pro_restore)) }
            }
        }
        if (developerBuild) {
            Row(Modifier.fillMaxWidth().padding(top = Spacing.m), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.pro_developer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = state.developerUnlock, onCheckedChange = onDeveloperUnlock)
            }
        }
        TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.pro_close)) }
    }
}

@Composable
private fun Feature(icon: ImageVector, title: Int, body: Int, extra: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth()) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 2.dp))
        Spacer(Modifier.width(Spacing.m))
        Column {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            extra()
        }
    }
}
