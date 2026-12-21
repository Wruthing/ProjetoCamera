package br.com.projetocamera.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import br.com.projetocamera.baselineprofile.Journeys.grant
import br.com.projetocamera.baselineprofile.Journeys.scrollGallery
import br.com.projetocamera.baselineprofile.Journeys.skipTutorial
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Cold start and Gallery scrolling (P1.3). On the CI emulator the numbers do NOT represent the
 * S25 Ultra (software GPU, x86 emulation): they are informative only (D22).
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalMetricApi::class)
class Benchmarks {
    @get:Rule val rule = MacrobenchmarkRule()

    private fun startup(mode: CompilationMode) = rule.measureRepeated(
        packageName = TARGET, metrics = listOf(StartupTimingMetric()), compilationMode = mode,
        startupMode = StartupMode.COLD, iterations = 5,
        setupBlock = { grant(); pressHome() },
    ) { startActivityAndWait(); skipTutorial() }

    @Test fun startupWithoutCompilation() = startup(CompilationMode.None())

    @Test fun startupWithBaselineProfile() = startup(CompilationMode.Partial(BaselineProfileMode.UseIfAvailable))

    @Test fun galleryScroll() = rule.measureRepeated(
        packageName = TARGET, metrics = listOf(FrameTimingMetric()), compilationMode = CompilationMode.Partial(BaselineProfileMode.UseIfAvailable),
        startupMode = StartupMode.WARM, iterations = 3,
        setupBlock = { grant(); pressHome(); startActivityAndWait(); skipTutorial() },
    ) { scrollGallery() }
}
