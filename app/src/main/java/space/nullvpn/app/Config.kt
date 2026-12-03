package space.nullvpn.app

import org.json.JSONObject
import org.json.JSONArray
import java.net.URI
import java.util.Locale
import java.util.UUID

data class Parsed(val name: String, val protocol: String, val country: String?, val outbound: String)
private fun obj(vararg values: Pair<String, Any?>) = JSONObject().apply { values.forEach { (k,v) -> if(v != null) put(k,v) } }
private fun arr(vararg values: Any) = JSONArray(values.toList())
private fun stream(p: Map<String,String>, defaultSecurity: String = "none"): JSONObject {
    val net = when(p["type"]) { null,"tcp","raw" -> "raw"; else -> p.getValue("type") }
    val sec = p["security"] ?: defaultSecurity
    val result = obj("network" to net,"security" to sec)
    when (sec) {
        "tls" -> result.put("tlsSettings", obj("serverName" to p["sni"], "fingerprint" to p["fp"], "alpn" to p["alpn"]?.split(',')?.let { JSONArray(it) }))
        "reality" -> result.put("realitySettings", obj("serverName" to p["sni"],"fingerprint" to p["fp"],"publicKey" to p["pbk"],"shortId" to (p["sid"] ?: ""),"spiderX" to p["spx"]))
        "none" -> Unit
        else -> error("Unsupported security")
    }
    when(net) {
        "raw" -> Unit
        "ws" -> result.put("wsSettings",obj("path" to (p["path"] ?: "/"),"host" to p["host"]))
        "grpc" -> result.put("grpcSettings",obj("serviceName" to (p["serviceName"] ?: ""),"authority" to p["authority"],"multiMode" to (p["mode"] == "multi")))
        "xhttp" -> result.put("xhttpSettings",obj("path" to (p["path"] ?: "/"),"host" to p["host"],"mode" to (p["mode"] ?: "auto"),"extra" to p["extra"]?.let { JSONObject(it) }))
        "httpupgrade" -> result.put("httpupgradeSettings",obj("path" to (p["path"] ?: "/"),"host" to p["host"]))
        else -> error("Unsupported transport")
    }
    return result
}
private fun fromLink(x: Link): Parsed {
    val p=x.params
    val settings=if(x.protocol=="vless") obj("vnext" to arr(obj("address" to x.host,"port" to x.port,"users" to arr(obj("id" to x.credential,"encryption" to (p["encryption"] ?: "none"),"flow" to p["flow"])))))
    else obj("servers" to arr(obj("address" to x.host,"port" to x.port,"password" to x.credential)))
    return Parsed(x.name,x.protocol,x.country,obj("tag" to "proxy","protocol" to x.protocol,"settings" to settings,"streamSettings" to stream(p,if(x.protocol=="trojan") "tls" else "none")).toString())
}
private fun vmess(raw: String): Parsed {
    val j=JSONObject(b64(raw.substringAfter("://")))
    val host=j.getString("add"); val port=j.getString("port").toInt(); require(host.isNotBlank() && port in 1..65535)
    val id=j.getString("id"); require(UUID.fromString(id).toString().equals(id,true))
    require(j.optString("type","none") in setOf("","none"))
    val name=j.optString("ps","VMess").take(120)
    val p=mapOf("type" to j.optString("net","tcp"),"security" to j.optString("tls").ifBlank { "none" },"sni" to j.optString("sni"),"path" to j.optString("path"),"host" to j.optString("host"),"serviceName" to j.optString("path"))
    val settings=obj("vnext" to arr(obj("address" to host,"port" to port,"users" to arr(obj("id" to id,"alterId" to j.optInt("aid",0),"security" to j.optString("scy","auto"))))))
    return Parsed(name,"vmess",countryOf(name),obj("tag" to "proxy","protocol" to "vmess","settings" to settings,"streamSettings" to stream(p)).toString())
}
private fun shadowsocks(raw: String): Parsed {
    val name=decode(raw.substringAfter('#',"Shadowsocks")).take(120)
    var body=raw.substringAfter("://").substringBefore('#'); require(!body.contains('?')) { "SS plugins not supported" }
    if(!body.contains('@')) body=b64(body)
    val auth=body.substringBeforeLast('@'); val endpoint=body.substringAfterLast('@').removeSuffix("/")
    val creds=if(auth.contains(':')) decode(auth) else b64(decode(auth))
    val method=creds.substringBefore(':'); val password=creds.substringAfter(':',""); require(method in setOf("aes-128-gcm","aes-256-gcm","chacha20-ietf-poly1305","2022-blake3-aes-128-gcm","2022-blake3-aes-256-gcm","2022-blake3-chacha20-poly1305") && password.isNotBlank())
    val uri=URI("ss://$endpoint"); require(uri.host!=null && uri.port in 1..65535)
    return Parsed(name,"shadowsocks",countryOf(name),obj("tag" to "proxy","protocol" to "shadowsocks","settings" to obj("servers" to arr(obj("address" to uri.host.removeSurrounding("[","]"),"port" to uri.port,"method" to method,"password" to password)))).toString())
}
// Deliberately limited JSON import: extract one proxy outbound, never execute untrusted inbounds/rules/log destinations.
private fun jsonProxy(raw:String): Parsed {
    val j=JSONObject(raw)
    require(j.optJSONArray("outbounds")?.length() == 1 || !j.has("outbounds")) { "Only one JSON outbound supported" }
    val o=j.optJSONArray("outbounds")?.getJSONObject(0) ?: j
    require(o.keys().asSequence().all { it in setOf("tag","protocol","settings","streamSettings","mux") })
    val proto=o.getString("protocol"); require(proto in setOf("vless","vmess","trojan","shadowsocks"))
    val s=o.getJSONObject("settings"); require(s.length()>0)
    val stream=o.optJSONObject("streamSettings")
    require(stream?.optJSONObject("tlsSettings")?.optBoolean("allowInsecure") != true)
    require(stream?.has("sockopt") != true && stream?.has("finalmask") != true) { "Unsafe or unsupported socket options" }
    require(!raw.contains("allowInsecure",ignoreCase=true) || stream?.optJSONObject("tlsSettings")?.optBoolean("allowInsecure") == false)
    o.put("tag","proxy")
    return Parsed("Xray · $proto",proto,null,o.toString())
}
fun parseConfigs(input:String): List<Parsed> {
    require(input.toByteArray().size <= MAX_IMPORT) { "Import too large" }
    var text=input.trim().removePrefix("\uFEFF").trim(); require(text.isNotEmpty())
    if(text.startsWith('{')) return listOf(jsonProxy(text))
    if(!text.contains("://")) text=b64(text).trim()
    if(text.startsWith('{')) return listOf(jsonProxy(text))
    val lines=text.lineSequence().map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("#") }.toList()
    require(lines.isNotEmpty() && lines.size<=2000)
    return lines.map { line -> when(line.substringBefore(":").lowercase(Locale.ROOT)) { "vless","trojan" -> fromLink(parseUri(line)); "vmess" -> vmess(line); "ss" -> shadowsocks(line); else -> error("Unsupported configuration format") } }.distinctBy { it.outbound }
}
data class SubscriptionParse(val servers: List<Parsed>, val skipped: Int, val reasons: List<String>) {
    fun summary(): String = if (skipped == 0) "Imported / Импортировано: ${servers.size}" else
        "Imported / Импортировано: ${servers.size}; skipped / пропущено: $skipped. " + reasons.joinToString("; ")
}
private fun safeParseReason(e: Exception): String {
    val m = e.message.orEmpty()
    if (m.startsWith("Unsupported URI parameters: ") && m.length <= 320 && m.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it in "_ ,:[]-" }) return m
    return when {
        m in setOf("Unsupported URI protocol", "Unsupported configuration format", "Unsupported transport", "Unsupported security", "Unsupported flow", "Unsupported header type", "Incomplete REALITY configuration", "Missing address, port or credentials", "Invalid UUID", "Unsafe TLS setting", "SS plugins not supported") -> m
        e is org.json.JSONException -> "Unsupported JSON"
        else -> "Invalid or unsupported configuration"
    }
}
fun parseSubscription(input: String): SubscriptionParse {
    require(input.toByteArray().size <= MAX_IMPORT) { "Import too large" }
    var text = input.trim().removePrefix("\uFEFF").trim()
    require(text.isNotEmpty()) { "Empty subscription" }
    if (!text.startsWith('{') && !text.contains("://")) text = b64(text).trim().removePrefix("\uFEFF").trim()
    if (text.startsWith('{')) return SubscriptionParse(parseConfigs(text), 0, emptyList())
    val lines = text.lineSequence().map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("#") }.toList()
    require(lines.isNotEmpty() && lines.size <= 2000) { "Empty or oversized subscription" }
    val good = mutableListOf<Parsed>()
    val reasons = linkedSetOf<String>()
    var skipped = 0
    for (line in lines) {
        try { good.addAll(parseConfigs(line)) }
        catch (e: Exception) { skipped++; reasons.add(safeParseReason(e)) }
    }
    val report = SubscriptionParse(good.distinctBy { it.outbound }, skipped, reasons.take(5))
    if (report.servers.isEmpty()) throw IllegalArgumentException("No compatible servers: " + report.reasons.joinToString("; "))
    return report
}
fun coreConfig(outbound:String, mtu:Int=1500, tun:Boolean=true): String {
    val p=JSONObject(outbound)
    return obj("log" to obj("loglevel" to "none","access" to "none","error" to "none"), "stats" to obj(), "policy" to obj("system" to obj("statsOutboundUplink" to true,"statsOutboundDownlink" to true)), "inbounds" to if(tun) arr(obj("tag" to "tun","protocol" to "tun","settings" to obj("name" to "nullvpn","mtu" to mtu),"sniffing" to obj("enabled" to true,"destOverride" to arr("http","tls"),"routeOnly" to true))) else arr(), "outbounds" to arr(p)).toString()
}
