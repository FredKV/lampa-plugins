package ua.znyzhky.app
import org.junit.Test
class LiveTiming {
    @Test fun timing() {
        if (System.getenv("LIVE") == null) return
        val t0 = System.currentTimeMillis()
        val jobs = listOf(
            "silpo" to { Sources.silpo(Chains.silpoBranches[0].first, 12) }, "atb" to { Sources.atb() },
            "metro" to { Sources.zakaz(Chains.METRO, 12) }, "tavria" to { Sources.zakaz(Chains.TAVRIA, 12) },
            "wine" to { Sources.zakaz(Chains.WINETIME, 12) }, "avrora" to { Sources.avrora(6) }, "epic" to { Sources.epicentr(6) })
            .map { (n, f) -> n to Sources.pool.submit<Int> { val s = System.currentTimeMillis(); val r = f().size; println("$n: $r за ${System.currentTimeMillis() - s} мс"); r } }
        jobs.forEach { Sources.await(it.second) }
        println("ВСЬОГО: ${System.currentTimeMillis() - t0} мс")
    }
}
