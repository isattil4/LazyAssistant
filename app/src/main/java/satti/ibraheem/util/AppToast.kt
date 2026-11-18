package satti.ibraheem.util

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/**
 * Displays single-active system Toasts rendered in Android's top window layer so
 * notifications always appear above any Activity, Dialog, BottomSheet, or overlay.
 */
object AppToast {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeToast: Toast? = null

    fun show(
        context: Context,
        message: String,
        isError: Boolean = false,
        duration: Int = if (isError) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
    ) {
        if (message.isBlank()) return
        val appContext = context.applicationContext
        val display = {
            try {
                activeToast?.cancel()
                val toast = Toast.makeText(appContext, message, duration)
                activeToast = toast
                toast.show()
            } catch (_: Exception) {
                // Ignore if window token/toast service is unavailable in unit tests
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            display()
        } else {
            mainHandler.post(display)
        }
    }
}
