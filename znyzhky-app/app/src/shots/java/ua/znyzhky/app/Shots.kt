package ua.znyzhky.app

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.json.JSONArray
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class Shots {
    private fun seed() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(ctx)
        val src = File(System.getProperty("shots.deals") ?: "/tmp/deals.json").readText()
        File(ctx.filesDir, "deals.json").writeText(src)
        File(ctx.filesDir, "watch.json").writeText(JSONArray(listOf("кава", "сир", "памперси")).toString())
        Prefs(ctx).apply { lastUpdate = System.currentTimeMillis(); auto = false }
    }

    private fun shot(tab: Int, name: String, night: Boolean = false) {
        seed()
        val out = System.getProperty("shots.out") ?: "/tmp"
        val i = android.content.Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java).putExtra("tab", tab)
        ActivityScenario.launch<MainActivity>(i).use { sc ->
            sc.onActivity { a ->
                if (night) Prefs(a).theme = 0
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                a.window.decorView.captureRoboImage("$out/$name.png")
            }
        }
    }

    @Test fun deals() = shot(0, "1_deals")
    @Test fun watch() = shot(1, "2_watch")
    @Test fun stores() = shot(2, "3_stores")
    @Test fun settings() = shot(3, "4_settings")
    @Config(qualifiers = "w411dp-h914dp-night-xxhdpi") @Test fun dealsDark() = shot(0, "5_deals_dark")
}
