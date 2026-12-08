package ua.sut.app

import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract

/** Номери телефонів: з імені відправника, з тексту повідомлення або з контактів телефону. */
object Phones {
    data class Num(val number: String, val who: String)

    private val rx = Regex("""(?<![\d+])(?:\+?\s*3\s*8\s*)?\(?0\d{2}\)?[\s\-.]?\d{3}[\s\-.]?\d{2}[\s\-.]?\d{2}(?!\d)""")

    /** +380XXXXXXXXX або null, якщо це не український номер. */
    fun normalize(s: String): String? {
        val d = s.filter { it.isDigit() }
        return when {
            d.length == 12 && d.startsWith("380") -> "+$d"
            d.length == 10 && d.startsWith("0") -> "+38$d"
            d.length in 11..15 && s.trim().startsWith("+") -> "+$d"
            else -> null
        }
    }

    /** Відправник — це сам номер (так WhatsApp показує незбережені контакти). */
    fun fromSender(sender: String): String? {
        val t = sender.trim().removePrefix("~").trim()
        return if (t.isNotEmpty() && t.all { it.isDigit() || it in "+ -()." }) normalize(t) else null
    }

    fun fromText(text: String): List<String> = rx.findAll(text).mapNotNull { normalize(it.value) }.distinct().toList()

    /** +380 67 123 45 67 */
    fun pretty(n: String): String {
        if (!n.startsWith("+380") || n.length != 13) return n
        val d = n.substring(3)
        return "+38 ${d.substring(0, 3)} ${d.substring(3, 6)} ${d.substring(6, 8)} ${d.substring(8)}"
    }

    fun canReadContacts(ctx: Context) =
        ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Номери контакту з таким іменем у телефонній книзі. */
    fun lookup(ctx: Context, name: String): List<String> {
        val n = name.trim().removePrefix("~").trim()
        if (n.length < 2 || !canReadContacts(ctx)) return emptyList()
        val out = LinkedHashSet<String>()
        try {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} = ?", arrayOf(n), null,
            )?.use { c -> while (c.moveToNext()) c.getString(0)?.let { out += normalize(it) ?: it } }
        } catch (_: Exception) {}
        return out.toList()
    }

    /** Усі номери для події: відправник, контакти, текст. */
    fun forEvent(ctx: Context, e: Event): List<Num> {
        val out = ArrayList<Num>()
        val who = e.sender.trim().removePrefix("~").trim()
        fromSender(e.sender)?.let { out += Num(it, "") }
        if (out.isEmpty()) lookup(ctx, e.sender).forEach { out += Num(it, who) }
        fromText(e.text).forEach { n -> if (out.none { it.number == n }) out += Num(n, "з повідомлення") }
        return out
    }
}
