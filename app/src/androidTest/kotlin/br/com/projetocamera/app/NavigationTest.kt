package br.com.projetocamera.app

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToLog
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() { override fun before() = Shots.prepareApp() }).around(compose)

    private fun str(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun waitText(t: String) {
        try {
            compose.waitUntil(20_000) { compose.onAllNodes(hasText(t, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: Throwable) {
            // leave the screen's semantics in the log so the CI shows what was there
            runCatching { compose.onRoot().printToLog("ProjetoCameraTest") }
            android.util.Log.e("ProjetoCameraTest", "esperava: $t")
            Shots.take("falha_" + t.take(20).replace(Regex("[^A-Za-z0-9]"), "_"))
            throw e
        }
    }

    private fun tab(label: Int) = compose.onAllNodesWithText(str(label)).onFirst().performClick()


    @Test
    fun fourTabsAndRotation() {
        waitText(str(R.string.home_tagline)); Shots.take("01_inicio")
        tab(R.string.nav_studio); waitText(str(br.com.projetocamera.studio.R.string.studio_empty_title)); Shots.take("02_estudio")
        tab(R.string.nav_gallery); waitText(str(br.com.projetocamera.gallery.R.string.gal_title)); Shots.take("03_galeria")
        tab(R.string.nav_more); waitText(str(R.string.more_diag)); Shots.take("04_mais")
        tab(R.string.nav_photo); waitText(str(br.com.projetocamera.photo.R.string.dev_empty_title)); Shots.take("05_fotos")
        // rotation / recreation keeps the Studio's open tab (persisted preferences)
        tab(R.string.nav_studio)
        compose.onAllNodesWithText(str(br.com.projetocamera.studio.R.string.tab_adjust)).onFirst().performClick()
        waitText(str(br.com.projetocamera.studio.R.string.adj_reset))
        compose.activityRule.scenario.recreate()
        waitText(str(br.com.projetocamera.studio.R.string.adj_reset))
        Shots.take("07_estudio_ajustes")
        // P1.6: no disk or network access from our code on the main thread during the whole tour
        val bad = StrictModeLog.ours()
        bad.forEach { android.util.Log.e("ProjetoCameraTest", "StrictMode: $it") }
        org.junit.Assert.assertTrue("StrictMode na thread principal: ${bad.distinct()}", bad.isEmpty())
    }

    /** P0: a new APK has exactly the four v3 tabs (no camera tab can come back unnoticed). */
    @Test
    fun bottomBarHasExactlyTheFourTabs() {
        waitText(str(R.string.home_tagline))
        val tabs = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).fetchSemanticsNodes()
        val labels = tabs.map { n -> n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.joinToString("") { it.text } }
        assertEquals(listOf(R.string.nav_studio, R.string.nav_photo, R.string.nav_gallery, R.string.nav_more).map(::str), labels)
    }

    /** P0: Mais > Sobre shows the commit hash and the branch the APK was built from. */
    @Test
    fun aboutShowsHashAndBranch() {
        waitText(str(R.string.home_tagline))
        tab(R.string.nav_more); waitText(str(R.string.more_about))
        compose.onAllNodesWithText(str(R.string.more_about)).onFirst().performClick()
        waitText(BuildConfig.GIT_HASH)
        waitText(BuildConfig.GIT_BRANCH)
        Shots.take("08_sobre")
    }
}
