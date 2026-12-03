package space.nullvpn.app

import android.os.SystemClock
import java.net.InetSocketAddress
import java.net.Socket
import org.json.JSONObject

// Direct TCP handshake time, including address resolution. Not an ICMP or VPN test.
internal fun tcpPing(outbound:String):Long {
    val settings=JSONObject(outbound).getJSONObject("settings")
    val endpoint=(settings.optJSONArray("vnext")?:settings.getJSONArray("servers")).getJSONObject(0)
    val host=endpoint.getString("address").removeSurrounding("[", "]")
    val port=endpoint.getInt("port")
    require(host.isNotBlank() && port in 1..65535)
    val start=SystemClock.elapsedRealtime()
    Socket().use{it.connect(InetSocketAddress(host,port),5000)}
    return (SystemClock.elapsedRealtime()-start).coerceAtLeast(0)
}
