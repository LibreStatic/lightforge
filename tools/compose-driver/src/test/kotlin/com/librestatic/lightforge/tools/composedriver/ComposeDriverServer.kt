package com.librestatic.lightforge.tools.composedriver

import android.os.Handler
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.jdemeulenaere.compose.driver.startComposeDriverServer
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val DEFAULT_QUALIFIERS = "w412dp-h915dp-420dpi"

/**
 * Serves the composable named by `compose.driver.composable` until the process is killed. A no-op
 * when that property is absent, so a plain test run of this module finishes immediately.
 *
 * The default viewport approximates a Pixel 8 (412 x 915 dp at 420 dpi). `compose.driver.qualifiers`
 * applies Robolectric qualifiers; a leading `+` layers them over the default (`+w360dp-h640dp-night`),
 * without it they replace the whole configuration, density included.
 *
 * `GET /configure?qualifiers=…&fontScale=…` changes both on the running server, always starting again
 * from the default viewport; follow it with `/reset` so the content is composed under the new
 * configuration.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = DEFAULT_QUALIFIERS)
class ComposeDriverServer {
    @Test
    fun serve() {
        val composable = System.getProperty("compose.driver.composable")
        Assume.assumeTrue("compose.driver.composable is not set", composable != null)
        configure(System.getProperty("compose.driver.qualifiers"), System.getProperty("compose.driver.fontScale")?.toFloat())
        val port = System.getProperty("compose.driver.port")?.toInt() ?: 8137
        println("Compose Driver serving $composable on http://localhost:$port")
        startComposeDriverServer(
            contentComposableFullyQualifiedName = composable!!,
            port = port,
            additionalModuleConfiguration = {
                routing {
                    get("/configure") {
                        val fontScale = call.request.queryParameters["fontScale"]?.takeIf(String::isNotEmpty)
                        val parsedScale = fontScale?.toFloatOrNull()
                        if (fontScale != null && parsedScale == null) {
                            call.respondText("fontScale is not a number: $fontScale", status = HttpStatusCode.BadRequest)
                            return@get
                        }
                        val qualifiers = call.request.queryParameters["qualifiers"]?.takeIf(String::isNotEmpty)
                        // Robolectric only lets the main thread change the configuration, and that thread
                        // only runs its looper while the driver serves a request, so queue the change
                        // and nudge it with the driver's own /waitForIdle.
                        val applied = CompletableFuture<Unit>()
                        Handler(Looper.getMainLooper()).post {
                            runCatching { configure(qualifiers, parsedScale) }
                                .fold({ applied.complete(Unit) }, applied::completeExceptionally)
                        }
                        val failure = withContext(Dispatchers.IO) {
                            runCatching {
                                val idle = URI("http://localhost:$port/waitForIdle").toURL().openConnection() as HttpURLConnection
                                // The body names what the UI threw while it handled the change.
                                if (idle.responseCode >= 400) error(idle.errorStream?.reader()?.readText().orEmpty())
                                applied.get(10, TimeUnit.SECONDS)
                            }.exceptionOrNull()
                        }
                        if (failure == null) {
                            call.respondText("ok")
                        } else {
                            val cause = (failure as? ExecutionException)?.cause ?: failure
                            call.respondText("configure failed: $cause", status = HttpStatusCode.BadRequest)
                        }
                    }
                }
            },
        )
    }

    private fun configure(qualifiers: String?, fontScale: Float?) {
        // Back to the default first, so a rejected variant leaves a known state behind.
        RuntimeEnvironment.setQualifiers(DEFAULT_QUALIFIERS)
        RuntimeEnvironment.setFontScale(1f)
        qualifiers?.let(RuntimeEnvironment::setQualifiers)
        fontScale?.let(RuntimeEnvironment::setFontScale)
    }
}
