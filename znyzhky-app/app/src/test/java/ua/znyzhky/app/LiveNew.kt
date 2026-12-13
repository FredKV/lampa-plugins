package ua.znyzhky.app
import org.junit.Test
class LiveNew {
    @Test fun newChains() {
        if (System.getenv("LIVE") == null) return
        val s = Sources.simi(); println("simi: ${s.size} ${s.take(2)}")
    }
}
