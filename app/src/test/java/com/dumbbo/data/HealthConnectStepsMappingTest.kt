package com.dumbbo.data

import androidx.health.connect.client.HealthConnectClient
import com.dumbbo.domain.StepsResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HealthConnectStepsMappingTest {
    @Test fun sdkUnavailable_mapsToUnavailable() {
        assertEquals(StepsResult.Unavailable, mapSdkStatus(HealthConnectClient.SDK_UNAVAILABLE))
    }

    @Test fun providerUpdateRequired_mapsToUnavailable() {
        assertEquals(StepsResult.Unavailable, mapSdkStatus(HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED))
    }

    @Test fun sdkAvailable_mapsToNull() {
        assertNull(mapSdkStatus(HealthConnectClient.SDK_AVAILABLE))
    }

    @Test fun aggregateNull_isZeroSteps_notError() {
        assertEquals(StepsResult.Count(0), mapAggregate(null))
    }

    @Test fun aggregateValue_isCount() {
        assertEquals(StepsResult.Count(4321), mapAggregate(4321L))
    }
}
