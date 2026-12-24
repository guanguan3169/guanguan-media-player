package com.github.tvbox.osc.mobile.ui.tmdb

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.util.TypedValue
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.github.tvbox.osc.mobile.R
import com.github.tvbox.osc.mobile.ui.theme.KoreplayTheme
import com.github.tvbox.osc.mobile.ui.theme.ThemeConfig
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import me.jessyan.autosize.AutoSize
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Real Android decoding and composition coverage for optional rating artwork. */
class TmdbRatingAssetsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val mounted = mutableStateOf(true)

    @Before fun setUp() {
        compose.activityRule.scenario.onActivity { AutoSize.cancelAdapt(it) }
    }

    @Test fun bundledRatingMarksDecodeAsSixSquareTiles() {
        val sprite = loadRatingMarks {
            instrumentation.targetContext.applicationContext.assets.open("tmdb-rating-marks.png")
        }
        assertNotNull("The bundled rating artwork must be readable.", sprite)
        assertTrue("The artwork must contain all six square tiles.", sprite!!.height > 0 && sprite.width >= sprite.height * 6)
    }

    @Test fun drawableRatingMarksDecodeAsSixSquareTiles() {
        val sprite = loadRatingMarks {
            instrumentation.targetContext.applicationContext.resources.openRawResource(R.drawable.tmdb_rating_marks)
        }
        assertNotNull("The standard drawable must preserve the original rating artwork.", sprite)
        assertTrue("The artwork must contain all six square tiles.", sprite!!.height > 0 && sprite.width >= sprite.height * 6)
    }

    @Test fun missingRatingMarksReturnNull() {
        assertNull(loadRatingMarks { throw FileNotFoundException("tmdb-rating-marks.png") })
    }

    @Test fun missingDrawableRatingMarksReturnNull() {
        assertNull(loadRatingMarks { throw Resources.NotFoundException("tmdb_rating_marks") })
    }

    @Test fun loadingFailureReturnsNull() {
        assertNull(loadRatingMarks { throw RuntimeException("AssetManager has been closed") })
    }

    @Test fun corruptRatingMarksReturnNull() {
        assertNull(loadRatingMarks { ByteArrayInputStream("not a PNG".toByteArray(Charsets.UTF_8)) })
    }

    @Test fun incompleteRatingMarksReturnNull() {
        val bitmap = Bitmap.createBitmap(80, 16, Bitmap.Config.ARGB_8888)
        val bytes = try {
            ByteArrayOutputStream().use { output ->
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
        assertNull(loadRatingMarks { ByteArrayInputStream(bytes) })
    }

    @Test fun style2RatingsKeepScoresVotesAndSourceNamesWhenMarksMissing() {
        withBootstrapAssets(null) {
            showWithoutRatingAssets {
                Style2HeroRatings(ratings(), tmdbVote = 8.6, landscape = false, compact = false)
            }

            listOf("imdb", "tmdb", "8.4", "86", "1 vote", "24 votes").forEach {
                compose.onNodeWithText(it).assertIsDisplayed()
            }
            screenshot("issue156-text-fallback.png")
        }
    }

    @Test fun sharedRatingsKeepScoresVotesAndSourceNamesWhenMarksMissing() {
        withBootstrapAssets(null) {
            showWithoutRatingAssets {
                MdbRatingsRow(ratings(), Color.White, Modifier, Alignment.Center, showVotes = true)
            }

            compose.onNodeWithContentDescription("IMDb 8.4/10，1 票").assertIsDisplayed()
            compose.onNodeWithContentDescription("TMDB 86/100，24 票").assertIsDisplayed()
        }
    }

    @Test fun mountedRatingMarksAreUsedWhenApplicationAssetsAreMissing() {
        withBootstrapAssets(instrumentation.targetContext.applicationContext.assets) {
            showWithoutRatingAssets {
                Style2HeroRatings(ratings(), tmdbVote = 8.6, landscape = false, compact = false)
            }

            assertStyle2RatingsUseArtwork()
        }
    }

    @Test fun drawableRatingMarksAreUsedWhenMountedAndApplicationAssetsAreMissing() {
        withBootstrapAssets(null) {
            showWithoutRatingAssets(allowDrawable = true) {
                Style2HeroRatings(ratings(), tmdbVote = 8.6, landscape = false, compact = false)
            }

            assertStyle2RatingsUseArtwork()
            screenshot("issue156-drawable.png")
        }
    }

    @Test fun missingMountedRatingMarksFallBackToApplicationAssets() {
        val missingAssets = instrumentation.context.assets
        assertThrows(FileNotFoundException::class.java) {
            missingAssets.open("tmdb-rating-marks.png").use { }
        }
        withBootstrapAssets(missingAssets) {
            show(ratingContext(compose.activity.applicationContext.assets)) {
                Style2HeroRatings(ratings(), tmdbVote = 8.6, landscape = false, compact = false)
            }

            assertStyle2RatingsUseArtwork()
        }
    }

    private fun ratings() = JSONArray()
        .put(JSONObject().put("source", "imdb").put("value", 8.4).put("votes", 1))
        .put(JSONObject().put("source", "tmdb").put("value", 86).put("votes", 24))

    private fun showWithoutRatingAssets(allowDrawable: Boolean = false, content: @Composable () -> Unit) {
        val missingAssetsContext = ratingContext(instrumentation.context.assets, allowDrawable)
        assertThrows(FileNotFoundException::class.java) {
            missingAssetsContext.applicationContext.assets.open("tmdb-rating-marks.png").use { }
        }
        show(missingAssetsContext, content)
    }

    @Suppress("DEPRECATION")
    private fun ratingContext(ratingAssets: AssetManager, allowDrawable: Boolean = false): Context {
        val actual = compose.activity.resources
        val ratingResources = if (allowDrawable) actual else object : Resources(actual.assets, actual.displayMetrics, actual.configuration) {
            override fun openRawResource(id: Int, value: TypedValue): InputStream {
                if (id == R.drawable.tmdb_rating_marks) throw Resources.NotFoundException("Rating drawable intentionally unavailable")
                return super.openRawResource(id, value)
            }
        }
        if (!allowDrawable) {
            assertThrows(Resources.NotFoundException::class.java) {
                ratingResources.openRawResource(R.drawable.tmdb_rating_marks).use { }
            }
        }
        // Override applicationContext as well, so the real Application cannot
        // hide the deliberately unavailable drawable and/or asset manager.
        return object : ContextWrapper(compose.activity) {
            override fun getApplicationContext(): Context = this
            override fun getAssets(): AssetManager = ratingAssets
            override fun getResources(): Resources = ratingResources
        }
    }

    private fun show(context: Context, content: @Composable () -> Unit) {
        compose.setContent {
            KoreplayTheme(ThemeConfig()) {
                CompositionLocalProvider(LocalContext provides context) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF11161B)), contentAlignment = Alignment.Center) {
                        if (mounted.value) content()
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun assertStyle2RatingsUseArtwork() {
        listOf("8.4", "86", "1 vote", "24 votes").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
        compose.onNodeWithText("imdb").assertDoesNotExist()
        compose.onNodeWithText("tmdb").assertDoesNotExist()
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        assertNotNull("The visible rating row must be captured.", bitmap)
        try {
            File(instrumentation.targetContext.cacheDir, name).outputStream().use {
                assertTrue(bitmap!!.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            bitmap?.recycle()
        }
    }

    // 全内置后无插件 assets 挂载层，assets 参数仅保留调用形态，内容直接执行。
    private fun withBootstrapAssets(assets: AssetManager?, block: () -> Unit) {
        try {
            block()
        } finally {
            instrumentation.runOnMainSync { mounted.value = false }
            compose.waitForIdle()
        }
    }
}
