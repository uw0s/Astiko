package app.astiko.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.astiko.R
import app.astiko.data.limitStopName
import app.astiko.data.model.City
import app.astiko.data.model.Stop
import app.astiko.util.hasLocationPermission
import app.astiko.util.isAcrossRoad

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StopsScreen(
    city: City,
    onStopClick: (Stop) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: StopsViewModel =
        viewModel(
            key = "stops-${city.name}",
            factory = StopsViewModel.factory(city),
        ),
) {
    val nearby by viewModel.nearby.collectAsState()
    val favorites by viewModel.favoriteStops.collectAsState()
    val favoriteRows by viewModel.favoriteRows.collectAsState()
    val favoriteNames by viewModel.favoriteNames.collectAsState()
    var editing by remember { mutableStateOf<Stop?>(null) }
    var chooser by remember { mutableStateOf<List<Stop>?>(null) }
    val context = LocalContext.current

    // Clusters computed outside the LazyColumn DSL (remember needs a composable scope)
    val clusters =
        remember(nearby) {
            (nearby as? StopsViewModel.NearbyState.Ready)
                ?.let { clusterStops(it.stops) }
                ?: emptyList()
        }

    // Rows sharing a name show the stop code, the name alone cannot tell
    // them apart. Favorites always show theirs.
    val nearbyDuplicates = remember(clusters) { duplicatedClusterLabels(clusters) }

    // Requested only on demand (the permission card in "Κοντά μου"), never
    // on screen open, so a manual city choice stays permission-free. The card
    // swaps its button for an app-settings shortcut once the system stops
    // offering the dialog.
    var permanentlyDenied by remember { mutableStateOf(false) }
    val requestLocationPermission =
        rememberLocationPermissionRequest { result ->
            permanentlyDenied = result.permanentlyDenied
            viewModel.onLocationPermissionResult(result.allowed)
        }

    // On open, load nearby immediately if permission is already granted.
    // Never auto-ask, the card's button does that. FINE or COARSE counts,
    // since Android 12+ "Approximate location" grants only COARSE.
    LaunchedEffect(city) {
        if (hasLocationPermission(context)) viewModel.onLocationPermissionResult(true)
    }

    LazyColumn(modifier = modifier.fillMaxSize()) {
        item { SectionHeader(stringResource(R.string.favorites)) }

        when {
            // The DataStore is warmed at app start and the ViewModel seeds
            // from its current value, so the section is correct on the first
            // frame. Onboarding users have no favorites by definition, and
            // returning users' list is already in memory.
            favorites.isEmpty() -> {
                item {
                    EmptyState(
                        icon = Icons.Filled.FavoriteBorder,
                        title = stringResource(R.string.no_favorites),
                    )
                }
            }

            favoriteRows.isEmpty() -> {
                // Rows are emitted only with their badges (one-time fetch,
                // then persisted). Don't flash a badge-less list.
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }

            else -> {
                // Same card as the nearby list. A favorite is a
                // single-stop cluster (same title style, badges). Unfavorite
                // happens on the arrivals screen (top-bar heart).
                items(favoriteRows, key = { it.provider.name + it.id }) { stop ->
                    StopClusterRow(
                        cluster = listOf(stop),
                        onClick = { onStopClick(stop) },
                        modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                        code = stop.id,
                        customName = favoriteNames[stop.id],
                        onRename = { editing = stop },
                    )
                }
            }
        }

        item { Spacer(Modifier.height(8.dp)) }

        item {
            SectionHeader(stringResource(R.string.nearby)) {
                IconButton(onClick = { viewModel.refreshNearby(force = true) }) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.refresh),
                    )
                }
            }
        }

        when (val state = nearby) {
            is StopsViewModel.NearbyState.Loading -> {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }

            is StopsViewModel.NearbyState.NeedsPermission -> {
                item {
                    PermissionCard(
                        onRequest = requestLocationPermission,
                        onOpenSettings = if (permanentlyDenied) context::openAppSettings else null,
                    )
                }
            }

            is StopsViewModel.NearbyState.Error -> {
                item {
                    EmptyState(
                        icon = Icons.Filled.Warning,
                        title = stringResource(R.string.load_stops_failed),
                        body = state.message ?: stringResource(R.string.unknown_error),
                        error = true,
                    )
                }
            }

            is StopsViewModel.NearbyState.Ready -> {
                when {
                    state.locationUnavailable -> {
                        item {
                            // No GPS fix. Show a hint, not a fake "nearby"
                            // list from the city center. Styled like the
                            // permission card, same failure family, same card
                            // style. The button jumps to the system location
                            // settings (master switch), and GPS tracking picks the
                            // fix up automatically on return.
                            LocationStateCard(
                                icon = Icons.Filled.LocationOn,
                                title = stringResource(R.string.location_unavailable),
                                body = stringResource(R.string.location_unavailable_hint),
                                actionLabel = stringResource(R.string.open_location_settings),
                                onAction = {
                                    context.startActivity(
                                        Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS),
                                    )
                                },
                            )
                        }
                    }

                    clusters.isEmpty() -> {
                        item {
                            EmptyState(
                                icon = Icons.Filled.LocationOn,
                                title = stringResource(R.string.no_stops_nearby),
                            )
                        }
                    }

                    else -> {
                        items(clusters, key = { it.first().id }) { cluster ->
                            StopClusterRow(
                                cluster = cluster,
                                onClick = {
                                    if (cluster.size == 1) {
                                        onStopClick(cluster.first())
                                    } else {
                                        chooser = cluster
                                    }
                                },
                                modifier =
                                    Modifier.animateItem(
                                        fadeInSpec = null,
                                        fadeOutSpec = null,
                                    ),
                                code = rowStopCode(cluster, nearbyDuplicates),
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    editing?.let { stop ->
        RenameStopDialog(
            stop = stop,
            current = favoriteNames[stop.id].orEmpty(),
            onDismiss = { editing = null },
            onSave = { name ->
                viewModel.renameFavorite(stop, name)
                editing = null
            },
        )
    }

    // Chooser: same-name / same-place stops, pick the direction you want.
    // Opened content-sized (skipPartiallyExpanded). A 5+ stop cluster is
    // taller than the sheet's half-screen resting position, so opening
    // partially would clip the last rows until the user drags.
    chooser?.let { cluster ->
        ModalBottomSheet(
            onDismissRequest = { chooser = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            StopChooserSheet(
                cluster = cluster,
                favorites = favorites,
                onToggleFavorite = viewModel::toggleFavorite,
                onPick = {
                    onStopClick(it)
                    chooser = null
                },
            )
        }
    }
}

@Composable
private fun RenameStopDialog(
    stop: Stop,
    current: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var name by remember {
        mutableStateOf(TextFieldValue(current, TextRange(current.length)))
    }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { CodeSubtitle(stop.id, stop.name, MaterialTheme.typography.titleMedium) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { edit ->
                    val limited = limitStopName(edit.text)
                    if (limited == edit.text) {
                        name = edit
                    } else if (edit.selection.start == edit.text.length && limited.isNotEmpty()) {
                        name = edit.copy(text = limited)
                    }
                },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                label = { Text(stringResource(R.string.custom_stop_name)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSave(name.text) }),
                trailingIcon = {
                    if (name.text.isNotEmpty()) {
                        IconButton(onClick = { name = TextFieldValue() }) {
                            Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.clear))
                        }
                    }
                },
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name.text) }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/**
 * One row per "place": one stop, or a group of twins across the road.
 * Shows a stop code tag when the caller passes one, distances and route
 * badges. Tapping a group opens the chooser. The heart lives in the
 * chooser (per stop) and on the arrivals screen, not in this row.
 */
@Composable
internal fun StopClusterRow(
    cluster: List<Stop>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    code: String? = null,
    customName: String? = null,
    onRename: (() -> Unit)? = null,
) {
    val count = cluster.size
    val badges = cluster.flatMap { it.servingLines }.distinct()

    TwoLineRow(
        onClick = onClick,
        onLongClick = onRename,
        onLongClickLabel = if (onRename != null) stringResource(R.string.rename_stop) else null,
        modifier = modifier,
        headline = {
            Text(
                customName ?: clusterLabel(cluster),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supporting = {
            Column {
                val countLabel = if (count > 1) pluralStringResource(R.plurals.stops_count, count, count) else null
                val subtitle = if (customName == null) clusterSubtitle(cluster, countLabel) else cluster.first().name
                CodeSubtitle(code, subtitle, MaterialTheme.typography.bodySmall)
                if (badges.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    RouteBadges(badges)
                }
            }
        },
        trailing = {
            RowChevron()
        },
    )
}

/**
 * Bottom sheet listing every stop of a cluster. Pick the one you mean,
 * or heart a specific direction. */
@Composable
internal fun StopChooserSheet(
    cluster: List<Stop>,
    favorites: List<Stop>,
    onToggleFavorite: (Stop) -> Unit,
    onPick: (Stop) -> Unit,
) {
    val sorted = cluster.sortedBy { it.distanceKm ?: Double.MAX_VALUE }
    val ref = sorted.first()

    Column(Modifier.fillMaxWidth().padding(bottom = 32.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                ref.name,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            SmallBadge(pluralStringResource(R.plurals.stops_count, sorted.size, sorted.size))
        }
        Text(
            stringResource(R.string.choose_direction_hint),
            Modifier.padding(horizontal = 24.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // Bounded scrollable list (same pattern as the line direction
        // sheet). A 5+-stop cluster must not push the sheet past its
        // partial height and clip the last rows, the list scrolls
        // internally instead.
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 600.dp)) {
            itemsIndexed(sorted, key = { index, stop -> "${stop.id}-$index" }) { index, stop ->
                val across = index > 0 && isAcrossRoad(ref, stop)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(ListRowShape)
                        .clickable { onPick(stop) }
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (stop.name != ref.name) stop.name else (stop.street ?: stop.name),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // Every row carries its code here. This sheet is
                        // what a cluster whose names repeat opens.
                        val subtitle =
                            listOfNotNull(
                                stop.distanceKm?.let(::formatDistance),
                                if (across) stringResource(R.string.across) else null,
                            ).joinToString(" · ")
                        CodeSubtitle(stop.id, subtitle, MaterialTheme.typography.labelMedium)
                        if (stop.servingLines.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            RouteBadges(stop.servingLines)
                        }
                    }
                    // Heart a specific stop (direction). The child clickable
                    // wins over the row's onPick.
                    val isFavorite = favorites.any { it.id == stop.id }
                    FavoriteIcon(
                        isFavorite = isFavorite,
                        onClick = { onToggleFavorite(stop) },
                    )
                }
            }
        }
    }
}

/**
 * A row's subtitle line: the code tag when there is a code, the dot only
 * when both parts are there, then the text. The list rows and the chooser
 * sheet render the same line, so the two cannot drift apart.
 */
@Composable
private fun CodeSubtitle(
    code: String?,
    text: String,
    style: TextStyle,
) {
    if (code == null && text.isEmpty()) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (code != null) {
            StopCodeBadge(code)
        }
        if (code != null && text.isNotEmpty()) {
            Text(
                "·",
                style = style,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        if (text.isNotEmpty()) {
            Text(
                text,
                style = style,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RouteBadges(
    shortNames: List<String>,
    max: Int = 5,
) {
    val shown = shortNames.take(max)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        shown.forEach { Badge(it) }
        if (shortNames.size > max) Badge("+${shortNames.size - max}")
    }
}

@Composable
private fun Badge(text: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(4.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
        )
    }
}

/** One card for the "Κοντά μου" location failures: explanation plus a
 *  filled action button, shared by the permission-needed and the
 *  location-off states so both look identical. */
@Composable
private fun LocationStateCard(
    icon: ImageVector,
    title: String,
    body: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth().padding(16.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(28.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}

/** "Κοντά μου" without location permission: explanation + an allow
 *  button (or an app-settings shortcut once "don't ask again" kicked in). */
@Composable
private fun PermissionCard(
    onRequest: () -> Unit,
    onOpenSettings: (() -> Unit)?,
) {
    val openSettings = onOpenSettings != null
    LocationStateCard(
        icon = Icons.Filled.LocationOn,
        title = stringResource(R.string.location_permission_title),
        body = stringResource(R.string.location_permission_body),
        actionLabel =
            stringResource(
                if (openSettings) R.string.open_settings else R.string.allow_location,
            ),
        onAction = if (openSettings) onOpenSettings else onRequest,
    )
}
