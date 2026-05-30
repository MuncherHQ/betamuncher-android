package com.betamuncher.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

class BetaStatusParsingTest {

    @Test
    fun toBetaStatusOrUnknown_validStatus_returnsEnum() {
        assertEquals(BetaStatus.OPEN, "OPEN".toBetaStatusOrUnknown())
        assertEquals(BetaStatus.ENROLLED, "ENROLLED".toBetaStatusOrUnknown())
    }

    @Test
    fun toBetaStatusOrUnknown_invalidStatus_returnsUnknown() {
        assertEquals(BetaStatus.UNKNOWN, "NOT_A_STATUS".toBetaStatusOrUnknown())
        assertEquals(BetaStatus.UNKNOWN, "".toBetaStatusOrUnknown())
    }
}
