package satti.ibraheem

import android.content.Context
import android.widget.Toast
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import satti.ibraheem.util.AppToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppToastTest {

    @Test
    fun show_displaysLatestToastAndReplacesPreviousActiveToast() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        ShadowToast.reset()

        AppToast.show(context, "First toast")
        assertEquals("First toast", ShadowToast.getTextOfLatestToast())

        AppToast.show(context, "Second urgent toast", isError = true)
        assertEquals("Second urgent toast", ShadowToast.getTextOfLatestToast())
        assertEquals(Toast.LENGTH_LONG, ShadowToast.getLatestToast().duration)
    }
}
