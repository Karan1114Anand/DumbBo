package com.dumbbo.data

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.dumbbo.domain.StepsResult
import com.dumbbo.domain.StepsSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZonedDateTime

const val READ_STEPS_PERMISSION = "android.permission.health.READ_STEPS"

/** Null means Health Connect is available and the caller should go on and read. */
internal fun mapSdkStatus(status: Int): StepsResult? = when (status) {
    HealthConnectClient.SDK_AVAILABLE -> null
    else -> StepsResult.Unavailable // SDK_UNAVAILABLE, SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED, anything newer
}

/** No step records today is zero steps, not an error. */
internal fun mapAggregate(total: Long?): StepsResult = StepsResult.Count(total ?: 0L)

class HealthConnectSteps(
    context: Context,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : StepsSource {
    private val appContext = context.applicationContext

    override fun permission(): String = READ_STEPS_PERMISSION

    override suspend fun today(now: ZonedDateTime): StepsResult = withContext(dispatcher) {
        try {
            mapSdkStatus(HealthConnectClient.getSdkStatus(appContext))?.let { return@withContext it }
            val client = HealthConnectClient.getOrCreate(appContext)
            if (READ_STEPS_PERMISSION !in client.permissionController.getGrantedPermissions()) {
                return@withContext StepsResult.NeedsPermission
            }
            val startOfDay = now.toLocalDate().atStartOfDay(now.zone)
            val response = client.aggregate(
                AggregateRequest(
                    metrics = setOf(StepsRecord.COUNT_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(startOfDay.toInstant(), now.toInstant()),
                ),
            )
            mapAggregate(response[StepsRecord.COUNT_TOTAL])
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            StepsResult.NeedsPermission
        } catch (e: Exception) {
            StepsResult.Failed
        } catch (e: LinkageError) {
            StepsResult.Failed
        }
    }
}
