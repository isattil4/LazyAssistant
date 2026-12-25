package satti.ibraheem

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.model.PcProfile
import satti.ibraheem.network.CompanionHttpHelper
import satti.ibraheem.ui.components.QrShareDialog
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.util.CanonicalManifestJson

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp-mdpi")
class HardeningRegressionsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun companionHttpHelper_preservesNonGetMethodWhenBodyIsNull() {
        val capturedMethods = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    capturedMethods.add(req.method)
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("{}".toResponseBody("application/json".toMediaType()))
                        .build()
                }
            )
            .build()

        val postRes = CompanionHttpHelper.executeRequest(
            client = client,
            host = "192.168.1.5",
            port = 5000,
            useHttps = false,
            method = "POST",
            path = "/noop",
            jsonBody = null,
            onSuccess = { _, _ -> Unit }
        )
        val deleteRes = CompanionHttpHelper.executeRequest(
            client = client,
            host = "192.168.1.5",
            port = 5000,
            useHttps = false,
            method = "DELETE",
            path = "/item/1",
            jsonBody = null,
            onSuccess = { _, _ -> Unit }
        )

        assertTrue(postRes.isSuccess)
        assertTrue(deleteRes.isSuccess)
        assertEquals(listOf("POST", "DELETE"), capturedMethods)
    }

    @Test
    fun canonicalManifestJson_sortsNestedKeysConsistently() {
        val unsorted = """{"z":1,"signature":"abc","a":{"d":4,"b":2},"sig":"xyz"}"""
        val alreadySorted = """{"a":{"b":2,"d":4},"z":1}"""
        val outA = CanonicalManifestJson.canonicalPayloadBytesExcludingSignature(unsorted)
        val outB = CanonicalManifestJson.canonicalPayloadBytesExcludingSignature(alreadySorted)
        assertArrayEquals(outB, outA)
        assertEquals("""{"a":{"b":2,"d":4},"z":1}""", String(outA, Charsets.UTF_8))
    }

    @Test
    fun qrShareDialog_showsOfflineRetryAndEnablesCopyAfterServerMint() {
        var attempts = 0
        val samplePayload = """{"type":"lazyass_connection","v":1,"server_id":"s1","host":"192.168.1.10","port":5000,"role":"guest","ts":123456,"sig":"deadbeef"}"""

        composeRule.setContent {
            LazyAssTheme {
                QrShareDialog(
                    profile = PcProfile(id = 1L, name = "Studio PC", host = "192.168.1.10"),
                    onDismiss = {},
                    onFetchInviteQr = { _, _ ->
                        attempts++
                        if (attempts == 1) {
                            Result.failure(RuntimeException("offline"))
                        } else {
                            Result.success(samplePayload)
                        }
                    }
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 3_000L) {
            attempts >= 1
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("copy_qr_payload_button").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("qr_share_retry_button").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            attempts >= 2
        }
        composeRule.waitForIdle()
        assertEquals(2, attempts)
        composeRule.onNodeWithTag("copy_qr_payload_button").performScrollTo().assertIsEnabled()
    }
}
