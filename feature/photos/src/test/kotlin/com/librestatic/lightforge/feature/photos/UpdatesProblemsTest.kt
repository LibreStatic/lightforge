package com.librestatic.lightforge.feature.photos

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdatesProblemsTest {
    @Test fun missingPhotoAccessAloneDoesNotMentionInterruptedSaves() {
        assertEquals(listOf(UpdatesProblem.PhotoAccess), updatesProblems(LibraryUiState.PermissionRequired, false))
    }

    @Test fun interruptedSavesAloneDoNotMentionPhotoAccess() {
        assertEquals(listOf(UpdatesProblem.InterruptedSaves), updatesProblems(LibraryUiState.Ready, true))
    }

    @Test fun bothProblemsAreNamed() {
        assertEquals(
            listOf(UpdatesProblem.PhotoAccess, UpdatesProblem.InterruptedSaves),
            updatesProblems(LibraryUiState.PermissionRequired, true),
        )
    }

    @Test fun aLibraryThatCouldNotBeOpenedIsNamed() {
        assertEquals(listOf(UpdatesProblem.LibraryError), updatesProblems(LibraryUiState.Error, false))
    }

    @Test fun aHealthyLibraryHasNoProblems() {
        listOf(LibraryUiState.Starting, LibraryUiState.Indexing, LibraryUiState.Ready).forEach {
            assertEquals(emptyList<UpdatesProblem>(), updatesProblems(it, false))
        }
    }
}
