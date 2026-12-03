package space.nullvpn.app

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.net.*
import android.os.*
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import libv2ray.Libv2ray
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController

// No raw config or exception messages are exposed to UI or app logs.
data class TunnelState(val phase:String="off",val error:String?=null,val since:Long=0,val down:Long=0,val up:Long=0,val downRate:Long=0,val upRate:Long=0,val latency:Long?=null,val server:String="",val samples:List<Long> = emptyList())
object Tunnel { val state=MutableStateFlow(TunnelState()); fun start(c:Context,manual:Boolean=false){ContextCompat.startForegroundService(c,Intent(c,TunnelService::class.java).setAction(if(manual) "manual" else "start"))}; fun stop(c:Context){c.startService(Intent(c,TunnelService::class.java).setAction("stop"))} }
class TunnelService:VpnService(){
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO.limitedParallelism(1)); private lateinit var repo:Repo
    private var running:Job?=null; private var tun:ParcelFileDescriptor?=null; private var core:CoreController?=null; @Volatile private var generation=0L
    private var startWall=0L; private var current=TunnelState()
    override fun onCreate(){super.onCreate(); repo=Repo.get(this); getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("vpn","NULL VPN",NotificationManager.IMPORTANCE_LOW))}
    private fun notification():Notification {
        val t=Tunnel.state.value;val ru=java.util.Locale.getDefault().language=="ru"
        val text=when(t.phase){"on"->if(ru)"VPN подключён" else "VPN connected";"connecting"->if(ru)"Подключение…" else "Connecting…";"stopping"->if(ru)"Отключение…" else "Disconnecting…";else->"NULL VPN"}
        val builder=NotificationCompat.Builder(this,"vpn").setSmallIcon(R.drawable.ic_power).setContentTitle("NULL VPN").setContentText(text + (t.latency?.let{" · $it ms"}?:""))
            .setOngoing(true).setOnlyAlertOnce(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .addAction(R.drawable.ic_power,if(ru)"Отключить" else "Disconnect",PendingIntent.getService(this,1,Intent(this,TunnelService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        if(t.phase=="on" && t.since>0){builder.setWhen(System.currentTimeMillis()-(SystemClock.elapsedRealtime()-t.since)).setShowWhen(true).setUsesChronometer(true)}else builder.setShowWhen(false)
        return builder.build()
    }
    private fun publish(s:TunnelState){val changed=current.phase!=s.phase || current.server!=s.server || current.latency!=s.latency;current=s; Tunnel.state.value=s; getSystemService(NotificationManager::class.java).notify(1,notification()); if(changed){runCatching{NullWidget.updateAll(this@TunnelService)};QuickTile.refresh(this)}}
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action=="stop"){ requestStop();return START_NOT_STICKY }
        if(Build.VERSION.SDK_INT>=34)startForeground(1,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED) else startForeground(1,notification())
        val old=running; old?.cancel(); val token=++generation
        running=scope.launch { old?.join(); if(token!=generation)return@launch; cleanup("switch"); connect(token,intent?.action!="manual") }
        return START_NOT_STICKY
    }
    private suspend fun chooseMeasured(exclude:Set<String>,limit:Int=12):Server? {
        val settings=repo.settings.first()
        val enabled=repo.dao.subscriptions().first().filter{it.enabled}.map{it.id}.toSet()
        val rows=repo.dao.servers().first().filter{it.id !in exclude && (it.sub==null || it.sub in enabled)}
            .sortedWith(compareBy<Server>{it.latency ?: Long.MAX_VALUE}.thenByDescending{it.favorite}).take(limit)
        Libv2ray.initCoreEnv(filesDir.absolutePath,"")
        var best:Server?=null; var bestMs=Long.MAX_VALUE
        for(row in rows){
            currentCoroutineContext().ensureActive()
            val ping=try{Libv2ray.measureOutboundDelay(coreConfig(Vault.open(row.secret),tun=false),settings.probe).takeIf{it>=0}}catch(e:CancellationException){throw e}catch(_:Exception){null}
            currentCoroutineContext().ensureActive()
            repo.dao.latency(row.id,ping)
            if(ping!=null && ping<bestMs){bestMs=ping;best=row}
        }
        return best
    }
    private suspend fun connect(token:Long,auto:Boolean){
        var stage="config"; var attempts=0; var switches=0; val failed=mutableSetOf<String>()
        if(auto && repo.settings.first().smartConnect){
            publish(TunnelState("connecting",error="smart-select"))
            try{chooseMeasured(emptySet())?.let{repo.text("selected",it.id)}}catch(e:CancellationException){throw e}catch(_:Exception){ /* selected server remains available */ }
        }
        while(currentCoroutineContext().isActive && token==generation){
            try {
                stage="config"; val s=repo.settings.first(); val server=repo.dao.server(s.selected)?:error("missing"); require(server.sub==null || repo.dao.subscription(server.sub)?.enabled==true)
                publish(TunnelState(phase="connecting",server=server.id)); stage="permission"; require(prepare(this)==null)
                stage="tun"; val b=Builder().setSession("NULL VPN").setMtu(s.mtu).addAddress("10.77.0.2",30).addRoute("0.0.0.0",0).addDnsServer(s.dns)
                if(s.ipv6)b.addAddress("fd77:77::2",64).addRoute("::",0)
                // The native library has no socket-protect callback; exclude our UID to avoid loops.
                // Lockdown blocks excluded traffic, so this backend cannot promise lockdown support.
                if(s.split=="only") { val allowed=s.apps-packageName; require(allowed.isNotEmpty()); allowed.forEach { b.addAllowedApplication(it) } }
                else { b.addDisallowedApplication(packageName); if(s.split=="except") (s.apps-packageName).forEach { b.addDisallowedApplication(it) } }
                tun=b.establish()?:error("establish"); stage="core"
                Libv2ray.initCoreEnv(filesDir.absolutePath,"")
                val engine=Libv2ray.newCoreController(object:CoreCallbackHandler {override fun startup():Long=0; override fun shutdown():Long=0; override fun onEmitStatus(p0:Long,p1:String?):Long=0})
                core=engine; engine.startLoop(coreConfig(Vault.open(server.secret),s.mtu),tun!!.fd)
                stage="probe"; val ping=engine.measureDelay(s.probe); require(ping>=0); currentCoroutineContext().ensureActive(); if(token!=generation)throw CancellationException()
                repo.dao.latency(server.id,ping); startWall=System.currentTimeMillis(); publish(TunnelState("on",since=SystemClock.elapsedRealtime(),latency=ping,server=server.id)); attempts=0
                var previous=SystemClock.elapsedRealtime(); var lastCheck=previous
                while(currentCoroutineContext().isActive && token==generation){delay(1000); val now=SystemClock.elapsedRealtime(); val dt=(now-previous).coerceAtLeast(1); previous=now
                    val stats=engine.queryAllOutboundTrafficStats().split(';').map { it.split(',') }.filter { it.size==3 && it[0]=="proxy" }; val d=stats.filter { it[1]=="downlink" }.sumOf { it[2].toLongOrNull()?:0 }; val u=stats.filter { it[1]=="uplink" }.sumOf { it[2].toLongOrNull()?:0 }
                    publish(current.copy(down=current.down+d,up=current.up+u,downRate=d*1000/dt,upRate=u*1000/dt,samples=(current.samples+d*1000/dt).takeLast(32)))
                    if(now-lastCheck>30000 && (s.reconnect || s.smartSwitch)){stage="probe";require(engine.measureDelay(s.probe)>=0);lastCheck=now}
                }; return
            }catch(e:CancellationException){throw e}catch(_:Throwable){val failedId=current.server; cleanup("error"); if(failedId.isNotBlank())failed.add(failedId)
                if(repo.settings.first().smartSwitch && stage in setOf("core","probe") && switches<3){
                    switches++; publish(TunnelState("connecting",error="smart-switch"))
                    val alternate=try{chooseMeasured(failed)}catch(e:CancellationException){throw e}catch(_:Exception){null}
                    if(alternate!=null){repo.text("selected",alternate.id);delay(700);continue}
                }
                val retry=repo.settings.first().reconnect && stage=="probe" && attempts++<3; if(retry){publish(TunnelState("connecting",error="retry"));delay(3000L*attempts);continue};publish(TunnelState("error",error=stage));stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();return}
        }
    }
    private suspend fun cleanup(result:String){val s=current; runCatching { core?.stopLoop() }; core=null; runCatching { tun?.close() };tun=null; if(startWall>0){val start=startWall;startWall=0;runCatching { repo.dao.putSession(Session(start=start,end=System.currentTimeMillis(),down=s.down,up=s.up,result=result)) }};current=TunnelState()}
    private fun requestStop(){val old=running; old?.cancel(); val token=++generation; Tunnel.state.value=TunnelState("stopping");QuickTile.refresh(this);runCatching{NullWidget.updateAll(this@TunnelService)};running=scope.launch {old?.join();if(token!=generation)return@launch;cleanup("stopped");Tunnel.state.value=TunnelState();QuickTile.refresh(this@TunnelService);runCatching{NullWidget.updateAll(this@TunnelService)};stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()}}
    override fun onRevoke(){requestStop();super.onRevoke()}
    override fun onDestroy(){val old=running;old?.cancel();scope.launch {old?.join();cleanup("destroyed"); if(Tunnel.state.value.phase!="error")Tunnel.state.value=TunnelState();QuickTile.refresh(this@TunnelService);runCatching{NullWidget.updateAll(this@TunnelService)};scope.cancel()};super.onDestroy()}
}
class QuickTile:TileService(){
    override fun onStartListening(){super.onStartListening();render()}
    override fun onTileAdded(){super.onTileAdded();render()}
    private fun render(){val phase=Tunnel.state.value.phase;val ru=java.util.Locale.getDefault().language=="ru";qsTile?.apply{
        state=when(phase){"on"->Tile.STATE_ACTIVE;"stopping"->Tile.STATE_UNAVAILABLE;else->Tile.STATE_INACTIVE}
        label="NULL VPN";subtitle=when(phase){"on"->if(ru)"Подключено" else "Connected";"connecting"->if(ru)"Подключение" else "Connecting";"stopping"->if(ru)"Отключение" else "Stopping";else->if(ru)"Выключено" else "Off"};updateTile()
    }}
    override fun onClick(){super.onClick();val phase=Tunnel.state.value.phase
        if(phase=="stopping")return
        if(phase in listOf("on","connecting")){Tunnel.stop(this);return}
        if(VpnService.prepare(this)==null){runCatching{Tunnel.start(this)}.onFailure{openApp()}}else openApp()
    }
    private fun openApp(){val i=Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);if(Build.VERSION.SDK_INT>=34)startActivityAndCollapse(PendingIntent.getActivity(this,2,i,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))else @Suppress("DEPRECATION") startActivityAndCollapse(i)}
    companion object {fun refresh(c:Context){runCatching{TileService.requestListeningState(c,ComponentName(c,QuickTile::class.java))}}}
}
