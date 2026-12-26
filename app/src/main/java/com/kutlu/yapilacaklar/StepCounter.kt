package com.kutlu.yapilacaklar

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.fitness.FitnessLocal
import com.google.android.gms.fitness.LocalRecordingClient
import com.google.android.gms.fitness.data.LocalDataType
import com.google.android.gms.fitness.request.LocalDataReadRequest
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** Google Play hizmetlerinin telefonda, hesapsız tuttuğu adım sayısını okur. */
object StepCounter {
    /** Play hizmetleri veriyi en çok 10 gün saklar. */
    private const val DAYS = 7L

    fun permitted(ctx: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    fun supported(ctx: Context): Boolean = GoogleApiAvailability.getInstance()
        .isGooglePlayServicesAvailable(ctx, LocalRecordingClient.LOCAL_RECORDING_CLIENT_MIN_VERSION_CODE) == ConnectionResult.SUCCESS

    /** Kaydı açık tutar, son günlerin adımlarını saklar ve [onSteps] ile gün → adım haritasını verir. */
    @SuppressLint("MissingPermission")
    fun sync(ctx: Context, onSteps: (Map<String, Int>) -> Unit = {}) {
        if (!permitted(ctx) || !supported(ctx)) return
        val client = FitnessLocal.getLocalRecordingClient(ctx)
        client.subscribe(LocalDataType.TYPE_STEP_COUNT_DELTA).addOnSuccessListener {
            val zone = ZoneId.systemDefault()
            val first = LocalDate.now().minusDays(DAYS - 1)
            val request = LocalDataReadRequest.Builder()
                .aggregate(LocalDataType.TYPE_STEP_COUNT_DELTA)
                .bucketByTime(1, TimeUnit.DAYS)
                .setTimeRange(first.atStartOfDay(zone).toEpochSecond(), System.currentTimeMillis() / 1000, TimeUnit.SECONDS)
                .build()
            client.readData(request).addOnSuccessListener { response ->
                val steps = TrackStore.loadMap(ctx, SportStore.STEPS).toMutableMap()
                response.buckets.forEach { bucket ->
                    val day = TrackStore.dayKey(bucket.getStartTime(TimeUnit.MILLISECONDS))
                    val count = bucket.dataSets.flatMap { it.dataPoints }
                        .sumOf { point -> point.dataType.fields.sumOf { point.getValue(it).asInt() } }
                    steps[day] = maxOf(steps[day] ?: 0, count)
                }
                TrackStore.saveMap(ctx, SportStore.STEPS, steps)
                onSteps(steps)
            }
        }
    }
}
