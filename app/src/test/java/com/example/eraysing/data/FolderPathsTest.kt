package com.example.eraysing.data

import org.junit.Assert.*
import org.junit.Test

class FolderPathsTest {
    private val root = "/storage/emulated/0"

    @Test fun primaryStorage() {
        assertEquals("/storage/emulated/0/Download/midi_data/midi",
            FolderPaths.docIdToPath("primary:Download/midi_data/midi", root))
    }

    @Test fun primaryRootItself() {
        assertEquals(root, FolderPaths.docIdToPath("primary:", root))
    }

    @Test fun sdCardVolume() {
        assertEquals("/storage/1A2B-3C4D/노래/midi", FolderPaths.docIdToPath("1A2B-3C4D:노래/midi", root))
    }

    @Test fun trailingSlashAndCaseAreHandled() {
        assertEquals("/storage/emulated/0/Music", FolderPaths.docIdToPath("PRIMARY:Music/", "/storage/emulated/0/"))
    }

    @Test fun invalidIdsReturnNull() {
        assertNull(FolderPaths.docIdToPath("raw", root))
        assertNull(FolderPaths.docIdToPath(":Music", root))
        assertNull(FolderPaths.docIdToPath("", root))
    }
}