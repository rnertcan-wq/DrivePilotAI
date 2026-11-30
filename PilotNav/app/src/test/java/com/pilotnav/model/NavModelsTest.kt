package com.pilotnav.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavModelsTest {
    @Test
    fun routePreferencesUseSupportedValhallaCostings() {
        assertEquals(
            setOf("auto", "motorcycle", "truck"),
            RoutePreference.entries.map { it.costing }.toSet()
        )
    }

    @Test
    fun specialistVehicleProfilesAreNotMappedToCarRouting() {
        assertEquals("motorcycle", RoutePreference.MOTORCYCLE.costing)
        assertEquals("truck", RoutePreference.TRUCK.costing)
    }

    @Test
    fun allCommunityReportTypesHavePositiveExpiryWindows() {
        assertTrue(ReportType.entries.all { it.lifetimeMinutes > 0 })
    }

    @Test
    fun communityReportConfidenceReflectsConfirmationsAndDismissals() {
        val report = CommunityReport(
            id = "test-report",
            type = ReportType.ACCIDENT,
            point = GeoPoint(38.4, 27.1),
            bearing = null,
            createdAtEpochSeconds = 100L,
            expiresAtEpochSeconds = 200L,
            confirmations = 2,
            dismissals = 1,
            isLocalOnly = false
        )

        assertEquals(2.0 / 3.0, report.confidence, 0.0001)
    }

    @Test
    fun reportWithNoVotesHasZeroConfidence() {
        val report = CommunityReport(
            id = "test-report-empty",
            type = ReportType.HAZARD,
            point = GeoPoint(38.4, 27.1),
            bearing = null,
            createdAtEpochSeconds = 100L,
            expiresAtEpochSeconds = 200L,
            confirmations = 0,
            dismissals = 0,
            isLocalOnly = true
        )

        assertEquals(0.0, report.confidence, 0.0)
    }
}
