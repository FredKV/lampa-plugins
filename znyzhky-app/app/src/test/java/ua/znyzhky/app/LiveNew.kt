package ua.znyzhky.app
import org.junit.Test
class LiveNew {
    @Test fun newChains() {
        if (System.getenv("LIVE") == null) return
        val s = Sources.simi(); println("simi: ${s.size} ${s.take(2)}")
        val t0 = System.currentTimeMillis()
        val c = Sources.citrus(6); println("citrus: ${c.size} за ${System.currentTimeMillis() - t0} мс ${c.take(2)}")
    }
}
