package com.ledgerbook.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVersionTest {
    @Test fun newerPatchDetected() {
        assertTrue(isNewerVersion("v2.4.0", "2.3.2"))
        assertTrue(isNewerVersion("2.3.3", "2.3.2"))
    }

    @Test fun multiDigitSegmentsComparedNumerically() {
        assertTrue(isNewerVersion("v2.10.0", "v2.9.9"))
        assertFalse(isNewerVersion("v2.9.0", "v2.10.0"))
    }

    @Test fun sameOrOlderNotNewer() {
        assertFalse(isNewerVersion("v2.3.2", "2.3.2"))
        assertFalse(isNewerVersion("v2.3.1", "2.3.2"))
        assertFalse(isNewerVersion("v2.4", "2.4.0"))
    }

    @Test fun prereleaseSuffixIgnored() {
        assertFalse(isNewerVersion("v2.4.0-rc1", "2.4.0"))
        assertTrue(isNewerVersion("v2.4.1-rc1", "2.4.0"))
    }

    @Test fun compareVersionsOrdersCandidates() {
        assertTrue(compareVersions("v3.4.0", "3.3.9") > 0)
        assertTrue(compareVersions("3.3.0", "v3.4.0") < 0)
        assertEquals(0, compareVersions("v3.4", "3.4.0"))
    }
}
