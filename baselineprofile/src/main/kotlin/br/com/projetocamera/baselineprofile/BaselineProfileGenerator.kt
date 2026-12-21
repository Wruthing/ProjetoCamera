package br.com.projetocamera.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import br.com.projetocamera.baselineprofile.Journeys.all
import br.com.projetocamera.baselineprofile.Journeys.grant
import br.com.projetocamera.baselineprofile.Journeys.skipTutorial
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Baseline + Startup Profile (P1.2): startup, the four tabs, a video in the Studio, sliders, a photo, the Gallery. */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = TARGET, includeInStartupProfile = true) {
        grant()
        pressHome()
        startActivityAndWait()
        skipTutorial()
        all()
    }
}
