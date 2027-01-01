package com.librestatic.lightforge.core.mediastore

import org.junit.Assert.assertThrows
import org.junit.Test

class VerifiedMoveProofTest {
    private val proof = VerifiedMoveProof(
        id = "00000000-0000-0000-0000-000000000001", targetVolume = "external_primary", targetId = 7, targetKind = "Image",
        sourceUri = "content://media/external_primary/images/media/7",
        destinationUri = "content://docs/document/a", treeUri = "content://docs/tree/t",
        bytes = 1, sha256 = "0".repeat(64), generationAdded = 1, generationModified = 1,
    )

    /** A move of a mislabelled file is recorded with where Android filed it; what told that may be gone later. */
    @Test fun aRecordStaysValidWhicheverCollectionItsSourceWasIn() {
        proof.validated()
        proof.copy(sourceUri = "content://media/external_primary/video/media/7").validated()
    }

    @Test fun anotherItemOrVolumeIsStillRefused() {
        listOf(
            "content://media/external_primary/video/media/8",
            "content://media/external/video/media/7",
            "content://media/external_primary/audio/media/7",
        ).forEach { assertThrows(IllegalArgumentException::class.java) { proof.copy(sourceUri = it).validated() } }
    }
}
