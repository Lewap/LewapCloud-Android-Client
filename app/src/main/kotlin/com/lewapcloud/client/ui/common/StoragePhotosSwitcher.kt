package com.lewapcloud.client.ui.common

import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Storage ⇄ Photos mode switch shown in the top app bar of both screens
 * (AGENTS.md §8, Phase 1). Two-segment single-choice row; the checkmark icon
 * is suppressed with an empty `icon` slot so the labels stay compact.
 *
 * @param photosSelected which segment is highlighted.
 * @param onStorageClick invoked when the user taps the Storage segment.
 * @param onPhotosClick invoked when the user taps the Photos segment.
 */
@Composable
fun StoragePhotosSwitcher(
    photosSelected: Boolean,
    onStorageClick: () -> Unit,
    onPhotosClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SingleChoiceSegmentedButtonRow(modifier = modifier) {
        SegmentedButton(
            selected = !photosSelected,
            onClick = onStorageClick,
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            icon = {},
            label = { Text("Storage") },
        )
        SegmentedButton(
            selected = photosSelected,
            onClick = onPhotosClick,
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            icon = {},
            label = { Text("Photos") },
        )
    }
}
