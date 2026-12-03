package space.nullvpn.app

import java.net.URI
import java.net.URLDecoder
import java.util.Base64
import java.util.UUID
import java.security.MessageDigest
import java.util.Locale

const val MAX_IMPORT = 2 * 1024 * 1024
const val PROBE_URL = "https://www.gstatic.com/generate_204"

data class Link(val name: String, val protocol: String, val host: String, val port: Int, val credential: String, val params: Map<String,String>, val country: String?)
fun decode(s: String) = URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
fun b64(s: String): String {
    val clean = s.filterNot(Char::isWhitespace)
    require(clean.length <= MAX_IMPORT * 2)
    return Base64.getDecoder().decode(clean.replace('-', '+').replace('_', '/')).toString(Charsets.UTF_8)
}
fun fingerprint(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
fun countryOf(name: String): String? {
    val flag = name.codePoints().toArray().asList().zipWithNext().firstOrNull { (a,b) -> a in 0x1F1E6..0x1F1FF && b in 0x1F1E6..0x1F1FF }
    if (flag != null) return "${('A'.code + flag.first - 0x1F1E6).toChar()}${('A'.code + flag.second - 0x1F1E6).toChar()}".takeIf { it in Locale.getISOCountries() }
    return null // no invented location from a hostname
}
fun flag(code: String?): String = if (code == null || code.length != 2) "🌐" else code.uppercase(Locale.ROOT).map { String(Character.toChars(0x1F1E6 + it.code - 'A'.code)) }.joinToString("")
fun parseUri(raw: String): Link {
    val scheme = raw.substringBefore(":").lowercase(Locale.ROOT)
    require(scheme in setOf("vless", "trojan")) { "Unsupported URI protocol" }
    val uri = URI(raw.substringBefore('#'))
    require(uri.rawUserInfo != null && uri.host != null && uri.port in 1..65535) { "Missing address, port or credentials" }
    val user = decode(uri.rawUserInfo)
    if (scheme == "vless") require(runCatching { UUID.fromString(user).toString().equals(user, true) }.getOrDefault(false)) { "Invalid UUID" } else require(user.isNotBlank())
    val p = linkedMapOf<String,String>()
    uri.rawQuery?.split('&')?.filter { it.isNotBlank() }?.forEach { val k = decode(it.substringBefore('=')); require(!p.containsKey(k)); p[k] = decode(it.substringAfter('=', "")) }
    val supported = setOf("type","security","sni","fp","pbk","sid","spx","flow","encryption","host","path","serviceName","mode","alpn","headerType","authority","extra","allowInsecure")
    val unknown = p.keys.filterNot { it in supported }
    if (unknown.isNotEmpty()) {
        val names = unknown.take(8).map { if (it.matches(Regex("[A-Za-z][A-Za-z0-9_-]{0,31}"))) it else "[unknown]" }
        throw IllegalArgumentException("Unsupported URI parameters: " + names.joinToString(", "))
    }
    require(p["allowInsecure"] in listOf(null,"0","false")) { "Unsafe TLS setting" }
    require(p["headerType"] in listOf(null,"none")) { "Unsupported header type" }
    require(p["security"] in listOf(null,"none","tls","reality")) { "Unsupported security" }
    require(p["type"] in listOf(null,"tcp","raw","ws","grpc","xhttp","httpupgrade")) { "Unsupported transport" }
    require(p["flow"] in listOf(null,"","xtls-rprx-vision")) { "Unsupported flow" }
    if (p["security"] == "reality") require(!p["pbk"].isNullOrBlank() && !p["sni"].isNullOrBlank() && !p["fp"].isNullOrBlank()) { "Incomplete REALITY configuration" }
    val name = raw.substringAfter('#', "").let(::decode).take(120).ifBlank { scheme.uppercase() }
    return Link(name, scheme, uri.host.removeSurrounding("[", "]"), uri.port, user, p, countryOf(name))
}
