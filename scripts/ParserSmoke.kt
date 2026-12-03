package space.nullvpn.app
fun main(){
 val base="vless://11111111-2222-4333-8444-555555555555@example.invalid:443"
 var n=0
 fun checkCase(name:String,block:()->Boolean){check(block()){name};println("PASS $name");n++}
 checkCase("VLESS UUID and port"){val l=parseUri(base);l.port==443&&l.protocol=="vless"&&l.host=="example.invalid"}
 checkCase("REALITY parameters and region"){val l=parseUri("$base?security=reality&type=tcp&fp=chrome&sni=example.invalid&pbk=placeholder&sid=1234&flow=xtls-rprx-vision#%F0%9F%87%B3%F0%9F%87%B1%20Test");l.country=="NL"&&l.params["flow"]=="xtls-rprx-vision"}
 checkCase("XHTTP path and percent decoding"){parseUri("$base?type=xhttp&path=%2Fa%2Bb").params["path"]=="/a+b"}
 checkCase("Trojan password"){parseUri("trojan://test%2Bpass@example.invalid:443?security=tls").credential=="test+pass"}
 checkCase("Reject malformed UUID"){runCatching{parseUri("vless://invalid@example.invalid:443")}.isFailure}
 checkCase("Reject insecure TLS"){runCatching{parseUri("$base?allowInsecure=1")}.isFailure}
 checkCase("Reject unknown parameter"){runCatching{parseUri("$base?unknown=1")}.isFailure}
 checkCase("Reject incomplete REALITY"){runCatching{parseUri("$base?security=reality")}.isFailure}
 checkCase("Reject duplicate parameters"){runCatching{parseUri("$base?type=ws&type=grpc")}.isFailure}
 checkCase("Base64 and UTF8"){b64(java.util.Base64.getEncoder().encodeToString("Привет".toByteArray()))=="Привет"}
 checkCase("Unknown geography"){countryOf("example.invalid")==null}
 checkCase("Flag code"){flag("NL")=="🇳🇱"}
 checkCase("IPv6 endpoint"){parseUri("vless://11111111-2222-4333-8444-555555555555@[2001:db8::1]:443").host=="2001:db8::1"}
 println("$n passed")
}
