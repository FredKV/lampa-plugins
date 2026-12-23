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

    private fun act(name: String, f: (MainActivity) -> Unit) {
        seed()
        val out = System.getProperty("shots.out") ?: "/tmp"
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            sc.onActivity { a ->
                f(a)
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                com.github.takahirom.roborazzi.captureScreenRoboImage("$out/$name.png")
            }
        }
    }
    private fun MainActivity.set(field: String, v: Any?) = MainActivity::class.java.getDeclaredField(field).apply { isAccessible = true }.set(this, v)
    private fun MainActivity.call(m: String) = MainActivity::class.java.getDeclaredMethod(m).apply { isAccessible = true }.invoke(this)

    private fun MainActivity.store(k: String) = MainActivity::class.java.getDeclaredMethod("openStore", Chain::class.java)
        .apply { isAccessible = true }.invoke(this, Chains.withData.first { it.key == k })
    @Test fun filtersActive() = act("11_filters_active") { a -> a.set("chain", Chains.SILPO); a.set("cat", Cats.DAIRY); a.call("refilter") }
    @Test fun filtersSheet() = act("12_filters_sheet") { a -> a.set("chain", Chains.SILPO); a.set("cat", Cats.DAIRY); a.call("refilter"); a.call("openFilters") }
    @Test fun storeSilpo() = act("16_store_silpo") { a -> a.store(Chains.SILPO) }
    @Test fun storeMetro() = act("17_store_metro") { a -> a.store(Chains.METRO) }
    @Test fun swipes() = act("14_swipes") { a ->
        val ad = MainActivity::class.java.getDeclaredField("adapter").apply { isAccessible = true }.get(a) as DealGridAdapter
        val pg = MainActivity::class.java.getDeclaredField("page").apply { isAccessible = true }.get(a) as android.view.ViewGroup
        fun find(v: android.view.View): androidx.recyclerview.widget.RecyclerView? = when (v) {
            is androidx.recyclerview.widget.RecyclerView -> v
            is android.view.ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
            else -> null }
        val rv = find(pg)!!
        rv.measure(android.view.View.MeasureSpec.makeMeasureSpec(rv.width, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(rv.height, android.view.View.MeasureSpec.EXACTLY))
        rv.layout(rv.left, rv.top, rv.right, rv.bottom)
        val cb = SwipeDeals(Ui(a), ad) { _, _ -> }
        val a1 = rv.findViewHolderForAdapterPosition(1)!!; val a2 = rv.findViewHolderForAdapterPosition(4)!!
        val d1 = -a1.itemView.width * 0.45f; val d2 = a2.itemView.width * 0.3f
        a1.itemView.translationX = d1; a2.itemView.translationX = d2
        rv.addItemDecoration(object : androidx.recyclerview.widget.RecyclerView.ItemDecoration() {
            override fun onDraw(c: android.graphics.Canvas, p: androidx.recyclerview.widget.RecyclerView, st: androidx.recyclerview.widget.RecyclerView.State) {
                val t1 = a1.itemView.translationX; val t2 = a2.itemView.translationX
                cb.onChildDraw(c, p, a1, d1, 0f, androidx.recyclerview.widget.ItemTouchHelper.ACTION_STATE_SWIPE, false)
                cb.onChildDraw(c, p, a2, d2, 0f, androidx.recyclerview.widget.ItemTouchHelper.ACTION_STATE_SWIPE, false)
                a1.itemView.translationX = t1; a2.itemView.translationX = t2
            }
        })
    }
    @Test fun sortMenu() = act("15_sort") { a ->
        fun find(v: android.view.View): android.view.View? = when {
            v is android.widget.TextView && v.text.toString() == "За відсотком" -> v.parent as android.view.View
            v is android.view.ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
            else -> null }
        find(a.window.decorView)!!.performClick()
    }
    @Test fun brand0() = act("18_brand_a") { }
    @Test fun brand1() = act("19_brand_b") { a -> a.set("brandStyle", 1); MainActivity::class.java.getDeclaredMethod("show", Int::class.java).apply { isAccessible = true }.invoke(a, 0) }
    @Test fun pull() = act("20_pull") { a ->
        fun find(v: android.view.View): PullLayout? = when (v) {
            is PullLayout -> v
            is android.view.ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
            else -> null }
        val p = find(a.window.decorView)!!
        PullLayout::class.java.getDeclaredMethod("set", Float::class.java).apply { isAccessible = true }.invoke(p, a.resources.displayMetrics.density * 50f)
    }
    @Test fun pull2() = act("21_pull_armed") { a ->
        fun find(v: android.view.View): PullLayout? = when (v) {
            is PullLayout -> v
            is android.view.ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
            else -> null }
        val p = find(a.window.decorView)!!
        PullLayout::class.java.getDeclaredField("dragging").apply { isAccessible = true }.set(p, true)
        PullLayout::class.java.getDeclaredMethod("set", Float::class.java).apply { isAccessible = true }.invoke(p, a.resources.displayMetrics.density * 90f)
    }
    @Test fun dealSheet() = act("22_deal") { a ->
        val ds = Repo(a).deals()
        val d = ds.firstOrNull { it.chain == Chains.METRO } ?: ds.first()
        MainActivity::class.java.getDeclaredMethod("openDeal", Deal::class.java).apply { isAccessible = true }.invoke(a, d)
    }
    private fun seedBasket() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        System.getenv("SHOTS_BASKET")?.let { File(ctx.filesDir, "basket.json").writeText(File(it).readText()) }
    }
    @Test fun basket() { seedBasket(); shot(5, "23_basket") }
    @Test fun basketSheet() { seedBasket(); act("24_basket_sheet") { a ->
        a.set("tab", 5); MainActivity::class.java.getDeclaredMethod("show", Int::class.java).apply { isAccessible = true }.invoke(a, 5)
        val b = BasketRepo(a).all().first { it.query == "оливки" }
        MainActivity::class.java.getDeclaredMethod("openBasketItem", BasketItem::class.java).apply { isAccessible = true }.invoke(a, b)
    } }
    @Config(qualifiers = "w411dp-h2600dp-xxhdpi") @Test fun basketTall() { seedBasket(); shot(5, "25_basket_tall") }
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
