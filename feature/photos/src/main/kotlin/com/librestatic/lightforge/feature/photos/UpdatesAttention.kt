package com.librestatic.lightforge.feature.photos

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/** What puts a dot on the Updates bell, in the order it is read out. */
internal enum class UpdatesProblem(val message: Int) {
    PhotoAccess(R.string.photos_updates_access),
    LibraryError(R.string.photos_updates_library_error),
    InterruptedSaves(R.string.photos_updates_interrupted),
}

internal fun updatesProblems(engineState: LibraryUiState, hasInterruptedSaves: Boolean): List<UpdatesProblem> = buildList {
    if (engineState == LibraryUiState.PermissionRequired) add(UpdatesProblem.PhotoAccess)
    if (engineState == LibraryUiState.Error) add(UpdatesProblem.LibraryError)
    if (hasInterruptedSaves) add(UpdatesProblem.InterruptedSaves)
}

/** The bell's label: its name alone, or its name followed by each problem as its own sentence. */
@Composable
internal fun updatesDescription(problems: List<UpdatesProblem>): String {
    val name = stringResource(R.string.photos_updates)
    if (problems.isEmpty()) return name
    return "$name. " + problems.map { stringResource(it.message) }.joinToString(" ")
}
