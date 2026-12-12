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
        // Зразки повідомлень лише для знімків екрана.
        val now = System.currentTimeMillis()
        PromoRepo(ctx).add(listOfNotNull(
            PromoText.make("sms", "EVA", "Тільки до 15.12 знижки до -40% на догляд за обличчям! Промокод WINTER25 дає ще 10%", now - 3600_000),
            PromoText.make("org.telegram.messenger", "Sinsay", "Зимовий розпродаж: куртки та светри зі знижкою 50% до 20 грудня", now - 7200_000),
            PromoText.make("com.viber.voip", "Аврора", "Новорічні прикраси -30%! Акція діє до 31.12 у всіх магазинах", now - 26 * 3600_000),
        ))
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
    @Test fun promos() = shot(1, "2_promos")
    @Test fun watch() = shot(2, "3_watch")
    @Test fun stores() = shot(3, "4_stores")
    @Test fun settings() = shot(4, "5_settings")
    @Config(qualifiers = "w411dp-h914dp-night-xxhdpi") @Test fun dealsDark() = shot(0, "6_deals_dark")
    @Config(qualifiers = "w411dp-h914dp-night-xxhdpi") @Test fun promosDark() = shot(1, "7_promos_dark")
    @Config(qualifiers = "w411dp-h914dp-night-xxhdpi") @Test fun watchDark() = shot(2, "8_watch_dark")
    @Config(qualifiers = "w411dp-h914dp-night-xxhdpi") @Test fun storesDark() = shot(3, "9_stores_dark")
    @Config(qualifiers = "w411dp-h2400dp-night-xxhdpi") @Test fun settingsDark() = shot(4, "10_settings_dark")
}
