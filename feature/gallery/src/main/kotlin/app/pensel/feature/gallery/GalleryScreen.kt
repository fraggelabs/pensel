@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.pensel.feature.gallery

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import app.pensel.core.model.ProjectSort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pensel.core.designsystem.icon.PenselIcons
import app.pensel.core.designsystem.component.ThemePanelButton
import app.pensel.core.designsystem.component.ExpandingPanelHost
import app.pensel.core.designsystem.component.ExpandingPanelState
import app.pensel.core.designsystem.component.ExpandingToolButton
import app.pensel.core.designsystem.component.PanelPlacement
import app.pensel.core.designsystem.component.ChoiceGroup
import app.pensel.core.designsystem.component.SelectionColors
import app.pensel.core.designsystem.theme.Radii
import app.pensel.core.designsystem.theme.Spacing
import app.pensel.core.model.ProjectId
import app.pensel.core.model.ProjectSummary

/** Paper tone behind thumbnails and empty drawings. Artwork colour, not a theme colour. */
private val ThumbnailPaper = Color(0xFFFBF8F3)

@Composable
fun GalleryRoute(
    viewModel: GalleryViewModel,
    onOpenProject: (ProjectId) -> Unit,
    onExportDrawing: (ProjectSummary) -> Unit = {},
    onBackupAction: (BackupAction) -> Unit = {},
    backupBusy: Boolean = false,
    backupMessage: String? = null,
    onBackupMessageShown: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val newName = stringResource(R.string.gallery_new_project_name, state.projects.size + 1)
    val copySuffix = stringResource(R.string.gallery_copy_suffix)
    GalleryScreen(
        state = state,
        onCreate = { viewModel.create(newName, onOpenProject) },
        onOpen = onOpenProject,
        onRename = viewModel::rename,
        onDuplicate = { viewModel.duplicate(it.id, "${it.name} $copySuffix") },
        onExportDrawing = onExportDrawing,
        onDelete = viewModel::requestDelete,
        onUndoDelete = viewModel::undoDelete,
        onCommitDelete = viewModel::commitDelete,
        onSort = viewModel::setSort,
        onBackupAction = onBackupAction,
        backupBusy = backupBusy,
        backupMessage = backupMessage,
        onBackupMessageShown = onBackupMessageShown,
    )
}

@Composable
fun GalleryScreen(
    state: GalleryUiState,
    onCreate: () -> Unit,
    onOpen: (ProjectId) -> Unit,
    onRename: (ProjectId, String) -> Unit,
    onDuplicate: (ProjectSummary) -> Unit,
    onExportDrawing: (ProjectSummary) -> Unit = {},
    onDelete: (ProjectSummary) -> Unit,
    onUndoDelete: () -> Unit,
    onCommitDelete: () -> Unit,
    onSort: (ProjectSort) -> Unit,
    onBackupAction: (BackupAction) -> Unit = {},
    backupBusy: Boolean = false,
    backupMessage: String? = null,
    onBackupMessageShown: () -> Unit = {},
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbar = remember { SnackbarHostState() }
    // The theme panel grows out of its button like the canvas panels (ExpandingPanelHost around the whole screen).
    val panels = remember { ExpandingPanelState() }
    var renaming by remember { mutableStateOf<ProjectSummary?>(null) }

    val deletedMessage = stringResource(R.string.gallery_deleted)
    val undoLabel = stringResource(R.string.action_undo)
    LaunchedEffect(state.pendingDelete) {
        if (state.pendingDelete != null) {
            val result = snackbar.showSnackbar(deletedMessage, actionLabel = undoLabel, duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) onUndoDelete() else onCommitDelete()
        }
    }
    LaunchedEffect(backupMessage) {
        if (backupMessage != null) {
            snackbar.showSnackbar(backupMessage, duration = SnackbarDuration.Short)
            onBackupMessageShown()
        }
    }

    ExpandingPanelHost(panels) {
        Scaffold(
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                LargeTopAppBar(
                    title = {
                        Column {
                            Text(stringResource(R.string.gallery_title))
                            if (state.projects.isNotEmpty()) {
                                Text(
                                    pluralStringResource(R.plurals.gallery_drawing_count, state.projects.size, state.projects.size),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    actions = {
                        if (state.projects.size > 1) SortPanelButton(state.sort, onSort, panels)
                        BackupPanelButton(hasProjects = state.projects.isNotEmpty(), busy = backupBusy, onAction = onBackupAction, panels = panels)
                        ThemePanelButton(panels)
                    },
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                )
            },
            floatingActionButton = {
                if (state.projects.isNotEmpty()) {
                    ExtendedFloatingActionButton(
                        onClick = onCreate,
                        icon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                        text = { Text(stringResource(R.string.gallery_new_drawing)) },
                        shape = RoundedCornerShape(Radii.l),
                        // The app's one accent (the same as selections and "Start drawing"), not M3's tonal default.
                        containerColor = SelectionColors.container,
                        contentColor = SelectionColors.content,
                    )
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            AnimatedContent(targetState = state.loading to state.projects.isEmpty(), label = "galleryContent") { (loading, empty) ->
                when {
                    loading -> Box(Modifier.fillMaxSize())
                    empty -> EmptyGallery(onCreate, Modifier.padding(padding))
                    else -> LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 200.dp),
                        contentPadding = PaddingValues(
                            start = Spacing.xl, end = Spacing.xl,
                            top = padding.calculateTopPadding() + Spacing.s,
                            bottom = padding.calculateBottomPadding() + 96.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.l),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xl),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(state.projects, key = { it.id.value }) { project ->
                            ProjectCard(
                                project = project,
                                onOpen = { onOpen(project.id) },
                                onRename = { renaming = project },
                                onDuplicate = { onDuplicate(project) },
                                onExport = { onExportDrawing(project) },
                                onDelete = { onDelete(project) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                }
            }
        }
    }

    renaming?.let { project ->
        RenameDialog(
            initial = project.name,
            onDismiss = { renaming = null },
            onConfirm = { onRename(project.id, it); renaming = null },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProjectCard(
    project: ProjectSummary,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val now = System.currentTimeMillis()
    val edited = if (now - project.modifiedAtMillis < DateUtils.MINUTE_IN_MILLIS) {
        stringResource(R.string.gallery_just_now)
    } else {
        DateUtils.getRelativeTimeSpanString(project.modifiedAtMillis, now, DateUtils.MINUTE_IN_MILLIS).toString()
    }
    val layers = pluralStringResource(R.plurals.gallery_layer_count, project.layerCount, project.layerCount)
    Column(modifier) {
        Surface(
            shape = RoundedCornerShape(Radii.xl),
            color = ThumbnailPaper,
            tonalElevation = 0.dp,
            shadowElevation = 1.dp,
            // The paper is close to light backgrounds: a hairline keeps every card distinct in any theme.
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .combinedClickable(onClick = onOpen, onLongClick = { menuOpen = true }, onClickLabel = stringResource(R.string.gallery_open))
                .semantics { contentDescription = "${project.name}, $edited" },
        ) {
            val thumbnail = rememberThumbnail(project.thumbnailPath, project.thumbnailVersion)
            if (thumbnail != null) {
                Image(thumbnail, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                DotPaper(Modifier.fillMaxSize())
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = Spacing.xs, top = Spacing.s)) {
            Column(Modifier.weight(1f)) {
                Text(project.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "$edited · $layers",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.gallery_more_actions, project.name))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, shape = RoundedCornerShape(Radii.m)) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.gallery_rename)) },
                        leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) },
                        onClick = { menuOpen = false; onRename() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.gallery_duplicate)) },
                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                        onClick = { menuOpen = false; onDuplicate() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.gallery_export_file)) },
                        leadingIcon = { Icon(Icons.Rounded.UploadFile, null) },
                        onClick = { menuOpen = false; onExport() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.gallery_delete)) },
                        leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                        onClick = { menuOpen = false; onDelete() },
                    )
                }
            }
        }
    }
}

/** The drawing's thumbnail, decoded off the main thread; reloaded when [version] changes. Null while loading or absent. */
@Composable
private fun rememberThumbnail(path: String?, version: Long): ImageBitmap? {
    val image by produceState<ImageBitmap?>(null, path, version) {
        value = if (path == null) null else withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
        }
    }
    return image
}

/**
 * The sort button: it grows into a panel with the sort order as a choice group, like the theme and sync panels.
 * The panel stays open while choosing; tapping outside closes it.
 */
@Composable
private fun SortPanelButton(sort: ProjectSort, onSort: (ProjectSort) -> Unit, panels: ExpandingPanelState) {
    ExpandingToolButton(
        key = SortPanelKey,
        state = panels,
        contentDescription = stringResource(R.string.gallery_sort),
        placement = PanelPlacement.Below,
        panelContent = {
            Column(Modifier.padding(Spacing.l)) {
                Text(
                    stringResource(R.string.gallery_sort),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = Spacing.s, bottom = Spacing.s),
                )
                ChoiceGroup(ProjectSort.entries, sort, onSort, label = { it.label() })
            }
        },
    ) {
        Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null)
    }
}

private object SortPanelKey

@Composable
private fun ProjectSort.label(): String = stringResource(
    when (this) {
        ProjectSort.Modified -> R.string.gallery_sort_modified
        ProjectSort.Created -> R.string.gallery_sort_created
        ProjectSort.Name -> R.string.gallery_sort_name
    },
)

@Composable
private fun DotPaper(modifier: Modifier) {
    Canvas(modifier) {
        val step = 18.dp.toPx()
        val r = 1.dp.toPx()
        val dot = Color(0x22000000)
        var y = step / 2
        while (y < size.height) {
            var x = step / 2
            while (x < size.width) {
                drawCircle(dot, r, Offset(x, y))
                x += step
            }
            y += step
        }
    }
}

@Composable
private fun EmptyGallery(onCreate: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = MaterialShapes.Cookie9Sided.toShape(),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(168.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(PenselIcons.Scribble, contentDescription = null, modifier = Modifier.size(84.dp))
            }
        }
        Spacer(Modifier.height(Spacing.xl))
        Text(
            stringResource(R.string.gallery_empty_title),
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Spacing.s))
        Text(
            stringResource(R.string.gallery_empty_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        Spacer(Modifier.height(Spacing.xl))
        Button(onClick = onCreate, modifier = Modifier.height(56.dp), contentPadding = PaddingValues(horizontal = Spacing.xl)) {
            Icon(Icons.Rounded.Edit, contentDescription = null)
            Spacer(Modifier.size(Spacing.s))
            Text(stringResource(R.string.gallery_start_drawing), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun RenameDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.gallery_rename)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text(stringResource(R.string.gallery_name)) },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
