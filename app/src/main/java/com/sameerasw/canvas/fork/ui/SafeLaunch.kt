package com.sameerasw.canvas.fork.ui

import android.content.ActivityNotFoundException
import androidx.activity.result.ActivityResultLauncher

/**
 * Starts a system picker or app (camera, files, photo picker) without crashing when the phone
 * has no app for it (e.g. a stripped-down ROM). Calls [onMissing] instead.
 */
fun <I> ActivityResultLauncher<I>.safeLaunch(input: I, onMissing: () -> Unit) {
    try {
        launch(input)
    } catch (_: ActivityNotFoundException) {
        onMissing()
    } catch (_: SecurityException) {
        onMissing()
    }
}
