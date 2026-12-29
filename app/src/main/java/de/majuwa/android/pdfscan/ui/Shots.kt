package de.majuwa.android.pdfscan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.majuwa.android.pdfscan.R
import de.majuwa.android.pdfscan.draft.Page

/** The page as the outline view shows it for the shot [index]: its photo and its outline. */
internal fun Page.shown(index: Int): Page {
    val shot = shots.getOrNull(index - 1) ?: return this
    // A shot without an outline starts with the one of the page.
    return copy(photo = shot.photo, outline = shot.outline ?: outline, id = "$id/${shot.photo}")
}

/** Chooses the shot whose outline is shown, adds one and removes a further one. */
@Composable
internal fun ShotRow(
    page: Page,
    selected: Int,
    onSelect: (Int) -> Unit,
    onCamera: () -> Unit,
    onPhotos: () -> Unit,
    onRemove: (String) -> Unit,
) {
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    FlowRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (page.shots.isNotEmpty()) {
            page.photos.indices.forEach { index ->
                FilterChip(
                    selected = index == selected,
                    onClick = { onSelect(index) },
                    label = { Text(stringResource(R.string.shot_number, index + 1)) },
                )
            }
        }
        if (page.hasRoomForShot) {
            Box {
                TextButton(onClick = { adding = true }) { Text(stringResource(R.string.shot_add)) }
                DropdownMenu(expanded = adding, onDismissRequest = { adding = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.shot_from_camera)) },
                        onClick = {
                            adding = false
                            onCamera()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.shot_from_photos)) },
                        onClick = {
                            adding = false
                            onPhotos()
                        },
                    )
                }
            }
        }
        val shot = page.shots.getOrNull(selected - 1)
        if (shot != null) {
            TextButton(onClick = { removing = shot.photo }) { Text(stringResource(R.string.shot_remove)) }
        }
    }
    removing?.let { photo ->
        ConfirmDialog(
            title = stringResource(R.string.shot_remove_title),
            text = stringResource(R.string.shot_remove_text),
            confirm = stringResource(R.string.shot_remove),
            onConfirm = { onRemove(photo) },
            onDismiss = { removing = null },
        )
    }
}

@Composable
internal fun MergeLine.text(): String =
    when (this) {
        is MergeLine.Replaced -> pluralStringResource(R.plurals.merge_replaced, areas, areas)
        is MergeLine.Single -> stringResource(R.string.merge_single, shot)
        MergeLine.NotNeeded -> stringResource(R.string.merge_not_needed)
        is MergeLine.Unmatched -> stringResource(R.string.merge_unmatched, shot)
        MergeLine.Advice -> stringResource(R.string.merge_advice)
    }
