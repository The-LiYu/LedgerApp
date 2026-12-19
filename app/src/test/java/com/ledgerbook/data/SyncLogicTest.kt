package com.ledgerbook.data

import com.ledgerbook.model.Tx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncLogicTest {
    private fun tx(id: Long, updatedAt: Long, dirty: Int = 0) = Tx(
        id = id,
        uuid = "u$id",
        updatedAt = updatedAt,
        dirty = dirty
    )

    @Test fun mergeInsertsWhenLocalMissing() {
        assertEquals(MergeAction.INSERT, decideRemoteMerge(null, tx(1, 100)))
    }

    @Test fun mergeSkipsWhenLocalDirty() {
        val local = tx(1, 50, dirty = 1)
        val remote = tx(1, 100)
        assertEquals(MergeAction.SKIP, decideRemoteMerge(local, remote))
    }

    @Test fun mergeUpdatesWhenRemoteNewer() {
        assertEquals(MergeAction.UPDATE, decideRemoteMerge(tx(1, 50), tx(1, 100)))
    }

    @Test fun mergeSkipsWhenRemoteSameOrOlder() {
        assertEquals(MergeAction.SKIP, decideRemoteMerge(tx(1, 100), tx(1, 100)))
        assertEquals(MergeAction.SKIP, decideRemoteMerge(tx(1, 100), tx(1, 50)))
    }

    @Test fun syncModeUnknownFallsBackToRest() {
        assertEquals(SyncMode.REST, SyncMode.of(null))
        assertEquals(SyncMode.REST, SyncMode.of("builtin"))
        assertEquals(SyncMode.WEBDAV, SyncMode.of("webdav"))
    }

    @Test fun configRequiresAddressAndCredentials() {
        assertFalse(SyncConfig().configured())
        assertTrue(SyncConfig(restBase = "https://example.com/api", restToken = "t").configured())
        assertTrue(
            SyncConfig(mode = SyncMode.WEBDAV, davUrl = "https://dav.example.com", davUser = "u")
                .configured()
        )
        assertFalse(SyncConfig(mode = SyncMode.WEBDAV, davUrl = "https://dav.example.com").configured())
    }

    @Test fun signatureIgnoresTrailingSlashAndWhitespace() {
        val a = SyncConfig(restBase = "https://example.com/api/", restToken = " t ")
        val b = SyncConfig(restBase = "https://example.com/api", restToken = "t")
        assertEquals(a.signature(), b.signature())
    }

    @Test fun signatureChangesWhenBackendChanges() {
        val a = SyncConfig(restBase = "https://a.example.com", restToken = "t")
        val b = SyncConfig(restBase = "https://b.example.com", restToken = "t")
        assertFalse(a.signature() == b.signature())
    }

    @Test fun totalsBalance() {
        assertEquals(500L, Totals(expenseCents = 1000, incomeCents = 1500).balanceCents)
        assertEquals(-200L, Totals(expenseCents = 200, incomeCents = 0).balanceCents)
    }
}
