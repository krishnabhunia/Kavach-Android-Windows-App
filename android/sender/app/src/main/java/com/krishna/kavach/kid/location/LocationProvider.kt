package com.krishna.kavach.kid.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource

/** Fetches a single fresh GPS fix on demand. */
class LocationProvider(context: Context) {

    private val client = LocationServices.getFusedLocationProviderClient(context)

    @SuppressLint("MissingPermission")
    fun currentLocation(onResult: (Location?) -> Unit) {
        val cts = CancellationTokenSource()
        runCatching {
            client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                .addOnSuccessListener { onResult(it) }
                .addOnFailureListener { onResult(null) }
        }.onFailure { onResult(null) }
    }

    @SuppressLint("MissingPermission")
    fun lastLocation(onResult: (Location?) -> Unit) {
        runCatching {
            client.lastLocation
                .addOnSuccessListener { onResult(it) }
                .addOnFailureListener { onResult(null) }
        }.onFailure { onResult(null) }
    }
}
