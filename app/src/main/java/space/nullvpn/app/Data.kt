package space.nullvpn.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.room.*
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.KeyStore
import java.util.Base64
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Entity data class Server(@PrimaryKey val id:String,val sub:String?,val title:String,val protocol:String,val country:String?,val secret:String,val favorite:Boolean=false,val latency:Long?=null)
@Entity data class Subscription(@PrimaryKey val id:String,val name:String,val secret:String,val updated:Long=0,val upload:Long?=null,val download:Long?=null,val total:Long?=null,val expire:Long?=null,val enabled:Boolean=true)
@Entity data class Session(@PrimaryKey(autoGenerate=true) val id:Long=0,val start:Long,val end:Long,val down:Long,val up:Long,val result:String)
@androidx.room.Dao interface Dao {
    @Query("SELECT * FROM Server ORDER BY title") fun servers():Flow<List<Server>>
    @Query("SELECT * FROM Subscription ORDER BY name") fun subscriptions():Flow<List<Subscription>>
    @Query("SELECT * FROM Session ORDER BY start DESC") fun sessions():Flow<List<Session>>
    @Query("SELECT * FROM Server WHERE id=:id") suspend fun server(id:String):Server?
    @Query("SELECT * FROM Server WHERE sub=:id") suspend fun bySub(id:String):List<Server>
    @Query("SELECT * FROM Subscription WHERE id=:id") suspend fun subscription(id:String):Subscription?
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun putServers(rows:List<Server>)
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun putSub(row:Subscription)
    @Insert suspend fun putSession(row:Session)
    @Query("DELETE FROM Server WHERE id=:id") suspend fun deleteServer(id:String)
    @Query("DELETE FROM Server WHERE sub=:id") suspend fun deleteServers(id:String)
    @Query("DELETE FROM Subscription WHERE id=:id") suspend fun deleteSub(id:String)
    @Query("UPDATE Server SET favorite=:value WHERE id=:id") suspend fun favorite(id:String,value:Boolean)
    @Query("UPDATE Server SET latency=:value WHERE id=:id") suspend fun latency(id:String,value:Long?)
    @Query("DELETE FROM Session") suspend fun clearSessions()
}
@Database(entities=[Server::class,Subscription::class,Session::class],version=1,exportSchema=false) abstract class Db:RoomDatabase(){abstract fun dao():Dao}
private val Context.settingsStore by preferencesDataStore("null_settings")
data class Settings(val theme:String="system",val onboard:Boolean=false,val selected:String="",val motion:Boolean=true,val haptic:Boolean=true,val ipv6:Boolean=true,val mtu:Int=1500,val dns:String="1.1.1.1",val split:String="all",val apps:Set<String> = emptySet(),val reconnect:Boolean=false,val refreshHours:Int=0,val probe:String=PROBE_URL,val language:String="system",val smartConnect:Boolean=false,val smartSwitch:Boolean=false,val pingMethod:String="https")
object Vault {
    private const val ALIAS="nullvpn-aes-v1"
    @Synchronized private fun key():SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS,null) as? SecretKey)?.let{return it}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply { init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()) }.generateKey()
    }
    fun seal(text:String):String { val c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE,key()); return Base64.getEncoder().encodeToString(c.iv+c.doFinal(text.toByteArray())) }
    fun open(value:String):String { val b=Base64.getDecoder().decode(value); require(b.size>28); val c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,b.copyOfRange(0,12))); return c.doFinal(b.copyOfRange(12,b.size)).toString(Charsets.UTF_8) }
}
class Repo private constructor(private val context:Context) {
    val db=Room.databaseBuilder(context,Db::class.java,"null.db").build(); val dao=db.dao()
    val settings=context.settingsStore.data.map { p -> Settings(p[stringPreferencesKey("theme")]?:"system",p[booleanPreferencesKey("onboard")]?:false,p[stringPreferencesKey("selected")]?:"",p[booleanPreferencesKey("motion")]?:true,p[booleanPreferencesKey("haptic")]?:true,p[booleanPreferencesKey("ipv6")]?:true,p[intPreferencesKey("mtu")]?:1500,p[stringPreferencesKey("dns")]?:"1.1.1.1",p[stringPreferencesKey("split")]?:"all",p[stringSetPreferencesKey("apps")]?:emptySet(),p[booleanPreferencesKey("reconnect")]?:false,p[intPreferencesKey("refreshHours")]?:0,p[stringPreferencesKey("probe")]?:PROBE_URL,p[stringPreferencesKey("language")]?:"system",p[booleanPreferencesKey("smartConnect")]?:false,p[booleanPreferencesKey("smartSwitch")]?:false,p[stringPreferencesKey("pingMethod")]?:"https") }
    suspend fun text(k:String,v:String){context.settingsStore.edit { it[stringPreferencesKey(k)]=v }}
    suspend fun bool(k:String,v:Boolean){context.settingsStore.edit { it[booleanPreferencesKey(k)]=v }}
    suspend fun int(k:String,v:Int){context.settingsStore.edit { it[intPreferencesKey(k)]=v }}
    suspend fun apps(v:Set<String>){context.settingsStore.edit { it[stringSetPreferencesKey("apps")]=v }}
    private fun rows(parsed:List<Parsed>,sub:String?,old:List<Server>)=parsed.map { x -> val id=fingerprint((sub?:"manual")+"\n"+x.outbound); val prev=old.find { it.id==id }; Server(id,sub,x.name,x.protocol,x.country,Vault.seal(x.outbound),prev?.favorite?:false,prev?.latency) }
    suspend fun importText(raw:String)=withContext(Dispatchers.IO) {
        val summary = if(raw.trim().startsWith("https://",true) && !raw.trim().contains('\n')) {
            val url=raw.trim(); val id=fingerprint(url); val old=dao.subscription(id)
            refresh(old?:Subscription(id,"Subscription ${dao.subscriptions().first().size+1}",Vault.seal(url)))
        } else { val parsed=parseConfigs(raw); val old=dao.servers().first().filter { it.sub==null }; dao.putServers(rows(parsed,null,old)); "Imported / Импортировано: ${parsed.size}" }
        val settings=settings.first(); if(settings.selected.isEmpty()) dao.servers().first().firstOrNull()?.let { text("selected",it.id) }
        summary
    }
    suspend fun refresh(sub:Subscription)=withContext(Dispatchers.IO) {
        val url=URL(Vault.open(sub.secret)); require(url.protocol=="https" && url.userInfo==null)
                var target = url
        fun connection(u: URL): HttpsURLConnection = (u.openConnection() as HttpsURLConnection).apply {
            instanceFollowRedirects=false
            connectTimeout=20000
            readTimeout=20000
            setRequestProperty("User-Agent","NULL-VPN/0.1")
            setRequestProperty("Accept","*/*")
        }
        var c=connection(target)
        // Connection options are configured above.
        val result:Pair<SubscriptionParse,Map<String,Long>>
        try {
                        var code=c.responseCode
            var hops=0
            while(code in listOf(301,302,303,307,308)) {
                val location=c.getHeaderField("Location") ?: error("Redirect without location")
                val next=URL(target,location)
                require(next.protocol=="https" && next.userInfo==null && next.host.equals(url.host,true) && (if(next.port==-1)443 else next.port)==(if(url.port==-1)443 else url.port)) { "Cross-origin or insecure redirect" }
                require(++hops<=5) { "Too many redirects" }
                c.disconnect()
                target=next
                c=connection(target)
                code=c.responseCode
            }
            require(code in 200..299) { "HTTP $code" }
            require(c.contentLengthLong<=MAX_IMPORT)
                        val data=c.inputStream.use { it.readBounded() }
            require(!data.trimStart().startsWith("<")) { "Server returned HTML" }
            val list=parseSubscription(data)
            val info=c.getHeaderField("subscription-userinfo").orEmpty().split(';').mapNotNull { entry -> val pair=entry.trim().split('=',limit=2); if(pair.size==2) pair[1].toLongOrNull()?.takeIf { it>=0 }?.let { pair[0].lowercase() to it } else null }.toMap()
            result=list to info
        } finally { c.disconnect() }
        val old=dao.bySub(sub.id)
        // Never erase existing working servers on a partially invalid refresh.
        if(old.isNotEmpty() && result.first.skipped > 0) throw IllegalArgumentException("Partial refresh rejected: " + result.first.reasons.joinToString("; "))
        val new=rows(result.first.servers,sub.id,old); val info=result.second
        db.withTransaction { dao.putSub(sub.copy(updated=System.currentTimeMillis(),upload=info["upload"],download=info["download"],total=info["total"],expire=info["expire"])); dao.deleteServers(sub.id); dao.putServers(new) }
        val chosen=settings.first().selected; if(old.any { it.id==chosen } && new.none { it.id==chosen }) text("selected",new.first().id)
        result.first.summary()
    }
    suspend fun delete(sub:Subscription){db.withTransaction { dao.deleteServers(sub.id); dao.deleteSub(sub.id) }; if(dao.server(settings.first().selected)==null) text("selected",dao.servers().first().firstOrNull()?.id?:"")}
    companion object { @Volatile private var instance:Repo?=null; fun get(c:Context)=instance?:synchronized(this){instance?:Repo(c.applicationContext).also { instance=it }} }
}
fun java.io.InputStream.readBounded():String { val out=java.io.ByteArrayOutputStream(); val b=ByteArray(8192); while(true){val n=read(b); if(n<0)break; require(out.size()+n<=MAX_IMPORT); out.write(b,0,n)}; return out.toString("UTF-8") }
