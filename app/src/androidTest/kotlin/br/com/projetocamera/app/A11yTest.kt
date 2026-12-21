package br.com.projetocamera.app

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.projetocamera.ui.IsPrimaryAction
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/**
 * P4.1 / P4.7 on the emulator, on Início, Estúdio, Fotos, Galeria and Mais:
 * every touchable thing has a label for TalkBack, is at least 48 dp, and each screen has at most
 * one highlight (primaryAction).
 */
@RunWith(AndroidJUnit4::class)
class A11yTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() { override fun before() = Shots.prepareApp() }).around(compose)
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private fun str(id: Int) = ctx.getString(id)

    private fun audit(screen: String): List<String> {
        compose.waitForIdle()
        val minPx = (48 * ctx.resources.displayMetrics.density).toInt() - 1
        val out = ArrayList<String>()
        fun labelOf(n: androidx.compose.ui.semantics.SemanticsNode): String {
            val desc = n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString().orEmpty()
            val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
            return (desc + " " + text + " " + n.children.joinToString(" ") { labelOf(it) }).trim()
        }
        for (n in compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick), useUnmergedTree = true).fetchSemanticsNodes()) {
            // not on screen (scrolled away, collapsed): nothing to touch
            if (n.boundsInRoot.height <= 0f || n.boundsInRoot.width <= 0f) continue
            val label = labelOf(n)
            if (label.isBlank()) out += "$screen: elemento tocável sem rótulo em ${n.boundsInRoot}"
            // the area a finger can hit: Compose extends small elements to the 48 dp minimum touch target
            val t = n.touchBoundsInRoot
            if (t.width < minPx || t.height < minPx) out += "$screen: alvo menor que 48 dp ('$label', ${t.width.toInt()}×${t.height.toInt()} px)"
        }
        val highlights = compose.onAllNodes(SemanticsMatcher.keyIsDefined(IsPrimaryAction)).fetchSemanticsNodes().size
        if (highlights > 1) out += "$screen: $highlights destaques"
        return out
    }

    private fun tab(label: Int) { compose.onAllNodesWithText(str(label)).onFirst().performClick(); compose.waitForIdle() }

    @Test fun mainScreensAreAccessible() {
        compose.waitUntil(20_000) { compose.onAllNodes(hasText(str(R.string.home_tagline))).fetchSemanticsNodes().isNotEmpty() }
        val problems = ArrayList<String>()
        problems += audit("Início")
        tab(R.string.nav_studio); problems += audit("Estúdio")
        tab(R.string.nav_photo); problems += audit("Fotos")
        tab(R.string.nav_gallery); problems += audit("Galeria")
        tab(R.string.nav_more); problems += audit("Mais")
        problems.forEach { android.util.Log.e("ProjetoCameraTest", "acessibilidade: $it") }
        assertTrue("problemas de acessibilidade:\n" + problems.joinToString("\n"), problems.isEmpty())
    }
}

/** P4.1: with the system font at 200 %, tab labels and screen titles are not cut (screenshots in the artefact). */
@RunWith(AndroidJUnit4::class)
class FontScaleTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("settings put system font_scale 2.0").close()
            Thread.sleep(1500)
            Shots.prepareApp()
        }
        override fun after() { InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("settings put system font_scale 1.0").close() }
    }).around(compose)
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private fun str(id: Int) = ctx.getString(id)

    /** Text nodes with [text]; [tabTag] keeps only the label inside that bottom-bar item (not the Home card of the same name). */
    private fun overflow(text: String, topHalfOnly: Boolean = false, tabTag: String? = null): Boolean {
        val matcher = if (tabTag != null) hasText(text) and hasAnyAncestor(hasTestTag(tabTag)) else hasText(text)
        return compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes()
            .filter { !topHalfOnly || it.boundsInRoot.top < ctx.resources.displayMetrics.heightPixels / 2 }.any { n ->
                val results = ArrayList<TextLayoutResult>()
                n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
                results.filter { it.hasVisualOverflow }.onEach {
                    android.util.Log.e("ProjetoCameraTest", "fonte 200%: '$text' layout=${it.size} limites=${it.layoutInput.constraints} " +
                        "fonte=${it.layoutInput.style.fontSize} largura=${it.didOverflowWidth} altura=${it.didOverflowHeight} nó=${n.boundsInRoot}")
                }.isNotEmpty()
            }
    }

    @Test fun twoHundredPercentFont() {
        compose.waitUntil(20_000) { compose.onAllNodes(hasText(str(R.string.nav_studio))).fetchSemanticsNodes().isNotEmpty() }
        val cut = ArrayList<String>()
        listOf(R.string.nav_studio to "aba_estudio", R.string.nav_photo to "aba_fotos", R.string.nav_gallery to "aba_galeria", R.string.nav_more to "aba_mais")
            .map { (id, tag) -> str(id) to tag }.filter { (label, tag) -> overflow(label, tabTag = tag) }.forEach { (label, _) -> cut += "aba '$label'" }
        Shots.take("20_fonte200_inicio")
        for ((tabId, titleId, shot) in listOf(
            Triple(R.string.nav_studio, br.com.projetocamera.studio.R.string.studio_title, "21_fonte200_estudio"),
            Triple(R.string.nav_photo, br.com.projetocamera.photo.R.string.dev_title, "22_fonte200_fotos"),
            Triple(R.string.nav_gallery, br.com.projetocamera.gallery.R.string.gal_title, "23_fonte200_galeria"),
            Triple(R.string.nav_more, R.string.more_title, "24_fonte200_mais"),
        )) {
            compose.onAllNodes(hasText(str(tabId))).onFirst().performClick(); compose.waitForIdle()
            if (overflow(str(titleId), topHalfOnly = true)) cut += "título '${str(titleId)}'"
            Shots.take(shot)
        }
        cut.forEach { android.util.Log.e("ProjetoCameraTest", "fonte 200%: cortado $it") }
        assertTrue("textos cortados com fonte 200%: $cut", cut.isEmpty())
    }
}
