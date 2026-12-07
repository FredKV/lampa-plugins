package ua.svitlo.monitor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import org.json.JSONObject

/**
 * Map of Ukraine by oblast (geometry © OpenStreetMap contributors, ODbL), painted by alert state.
 * Ivano-Frankivsk oblast is outlined; missiles / drones get a marker at the oblast centre.
 */
class UaMapView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    private class Region(val name: String, val path: Path, val centre: PointF)
    private class Geo(val w: Float, val h: Float, val regions: List<Region>, val kyiv: PointF)

    companion object {
        private var geo: Geo? = null

        private fun load(ctx: Context): Geo = geo ?: run {
            val txt = ctx.resources.openRawResource(R.raw.ua_map).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val o = JSONObject(txt)
            val regs = o.getJSONObject("regions")
            val list = ArrayList<Region>()
            for (k in regs.keys()) {
                val r = regs.getJSONObject(k)
                val c = r.getJSONArray("c")
                list += Region(r.getString("name"), parse(r.getString("d")),
                    PointF(c.getDouble(0).toFloat(), c.getDouble(1).toFloat()))
            }
            val kv = o.getJSONArray("kyiv")
            Geo(o.getDouble("W").toFloat(), o.getDouble("H").toFloat(), list,
                PointF(kv.getDouble(0).toFloat(), kv.getDouble(1).toFloat())).also { geo = it }
        }

        /** Only M, L and Z commands with absolute "x,y" pairs. */
        private fun parse(d: String): Path {
            val p = Path()
            var i = 0
            var cmd = 'M'
            while (i < d.length) {
                val ch = d[i]
                when {
                    ch == 'Z' -> { p.close(); i++ }
                    ch == 'M' || ch == 'L' -> { cmd = ch; i++ }
                    else -> {
                        var j = i
                        while (j < d.length && d[j] !in "MLZ") j++
                        val (x, y) = d.substring(i, j).split(',').map { it.toFloat() }
                        if (cmd == 'M') p.moveTo(x, y) else p.lineTo(x, y)
                        cmd = 'L'
                        i = j
                    }
                }
            }
            return p
        }
    }

    private val g = load(ctx)
    private val d = resources.displayMetrics.density
    private var states: Map<String, RegionState> = emptyMap()

    private val idle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.map_idle) }
    private val alert = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.alert_fill) }
    private val partial = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.alert_fill); alpha = 120 }
    private val shell = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.shell_fill) }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = ctx.col(R.color.map_stroke); strokeWidth = 1f * d
        strokeJoin = Paint.Join.ROUND
    }
    private val home = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = ctx.col(R.color.text); strokeWidth = 2f * d
        strokeJoin = Paint.Join.ROUND
    }
    private val marker = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.col(R.color.surface) }
    private val rocket = ContextCompat.getDrawable(ctx, R.drawable.ic_rocket)!!.mutate()
    private val drone = ContextCompat.getDrawable(ctx, R.drawable.ic_drone)!!.mutate()
    private val tmp = Path()
    private val m = Matrix()

    fun bind(states: Map<String, RegionState>) {
        this.states = states
        contentDescription = "Карта тривог: " + states.count { it.value.airRaid || it.value.partial } + " областей з тривогою"
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (w * g.h / g.w).toInt() + 1)
    }

    override fun onDraw(c: Canvas) {
        val pad = 2f * d
        val k = (width - 2 * pad) / g.w
        m.setScale(k, k); m.postTranslate(pad, pad)
        fun pt(p: PointF) = PointF(pad + p.x * k, pad + p.y * k)

        for (r in g.regions) {
            r.path.transform(m, tmp)
            val s = states[r.name]
            val fill = when {
                s == null -> idle
                s.airRaid -> alert
                s.partial -> partial
                s.shelling -> shell
                else -> idle
            }
            if (fill === partial) c.drawPath(tmp, idle)
            c.drawPath(tmp, fill)
            c.drawPath(tmp, stroke)
        }
        // Kyiv city is not a separate polygon: a small disc on top of Kyiv oblast
        states[Alerts.KYIV_CITY]?.let { s ->
            if (s.airRaid || s.partial) {
                val p = pt(g.kyiv)
                c.drawCircle(p.x, p.y, 4.5f * d, ring)
                c.drawCircle(p.x, p.y, 3.2f * d, alert)
            }
        }
        g.regions.firstOrNull { it.name == Alerts.IF_OBLAST }?.let { r ->
            r.path.transform(m, tmp); c.drawPath(tmp, home)
        }
        // threat markers
        val rad = 10f * d
        for (r in g.regions) {
            val th = states[r.name]?.threats.orEmpty()
            if (th.isEmpty()) continue
            val p = pt(r.centre)
            val list = th.sorted()
            list.forEachIndexed { i, t ->
                val x = p.x + (i - (list.size - 1) / 2f) * (rad * 2.2f)
                marker.color = context.col(if (t == Threat.MISSILE) R.color.missile else R.color.drone)
                c.drawCircle(x, p.y, rad + 1.5f * d, ring)
                c.drawCircle(x, p.y, rad, marker)
                val ic = if (t == Threat.MISSILE) rocket else drone
                val h = (rad * 0.62f).toInt()
                ic.setBounds((x - h).toInt(), (p.y - h).toInt(), (x + h).toInt(), (p.y + h).toInt())
                ic.draw(c)
            }
        }
    }
}
