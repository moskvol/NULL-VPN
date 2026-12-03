package space.nullvpn.app
import org.junit.Test
import org.junit.Assert.*
import org.json.JSONObject
import java.util.Base64
class ConfigTest {
    private val base="vless://11111111-2222-4333-8444-555555555555@example.invalid:443"
    @Test fun reality(){val p=parseConfigs("$base?security=reality&type=tcp&fp=chrome&sni=example.invalid&pbk=placeholder&sid=1234&flow=xtls-rprx-vision#%F0%9F%87%B3%F0%9F%87%B1%20Test").single();assertEquals("NL",p.country);val j=JSONObject(p.outbound);assertEquals("reality",j.getJSONObject("streamSettings").getString("security"));assertEquals("proxy",j.getString("tag"));assertEquals("tun",JSONObject(coreConfig(p.outbound)).getJSONArray("inbounds").getJSONObject(0).getString("protocol"))}
    @Test fun encoded(){assertEquals(1,parseConfigs(Base64.getEncoder().encodeToString("$base#Test\n$base#Test".toByteArray())).size)}
    @Test fun rejects(){for(v in listOf("vless://bad@example.invalid:443","$base?allowInsecure=1","$base?type=unknown","$base?unknown=1","$base?security=reality","$base?type=ws&type=grpc")) assertTrue(v,runCatching{parseConfigs(v)}.isFailure)}
    @Test fun trojan(){assertEquals("trojan",parseConfigs("trojan://fake@example.invalid:443?security=tls#Test").single().protocol)}
    @Test fun ss(){assertEquals("shadowsocks",parseConfigs("ss://aes-128-gcm:fake@example.invalid:443#Test").single().protocol)}
    @Test fun partialSubscription(){val r=parseSubscription("$base?unknownFlag=secret\n$base#OK");assertEquals(1,r.servers.size);assertEquals(1,r.skipped);assertTrue(r.reasons.single().contains("unknownFlag"));assertFalse(r.reasons.single().contains("secret"))}
    @Test fun noCompatible(){val e=runCatching{parseSubscription("$base?unknownFlag=secret")}.exceptionOrNull()!!;assertTrue(e.message!!.contains("unknownFlag"));assertFalse(e.message!!.contains("secret"))}
    @Test fun empty(){assertTrue(runCatching{parseConfigs("")}.isFailure)}
}
