package space.nullvpn.app

import android.app.Application
import android.content.*
import android.net.VpnService
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.Locale
import java.text.DateFormat
import java.util.Date
import kotlin.math.*

class MainActivity:ComponentActivity(){
    private val incoming=MutableStateFlow<String?>(null)
    override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);enableEdgeToEdge();incoming.value=intent?.dataString;setContent{val vm:Vm=viewModel(); val link by incoming.collectAsStateWithLifecycle(); NullApp(vm,link){incoming.value=null}}}
    override fun onNewIntent(intent:Intent){super.onNewIntent(intent);setIntent(intent);incoming.value=intent.dataString}
}
class Vm(app:Application):AndroidViewModel(app){
    val repo=Repo.get(app);val settings=repo.settings.stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),Settings());val servers=repo.dao.servers().stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),emptyList());val subs=repo.dao.subscriptions().stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),emptyList());val sessions=repo.dao.sessions().stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),emptyList());val tunnel=Tunnel.state
    val notice=MutableStateFlow<String?>(null);val busy=MutableStateFlow(false)
    fun act(block:suspend ()->Unit){viewModelScope.launch {try {block()}catch(e:CancellationException){throw e}catch(e:Exception){
        val safe = setOf("Unsupported URI parameters", "Unsupported URI protocol", "Unsupported configuration format", "Unsupported transport", "Unsupported security", "Unsupported flow", "Unsupported header type", "Incomplete REALITY configuration", "Missing address, port or credentials", "Invalid UUID", "Unsafe TLS setting", "Only one JSON outbound supported", "SS plugins not supported", "Import too large", "Server returned HTML", "Cross-origin or insecure redirect", "Redirect without location", "Too many redirects")
        val message = e.message.orEmpty()
        notice.value = when {
            e is javax.net.ssl.SSLException -> "TLS: certificate or handshake error / Ошибка TLS"
            e is java.net.UnknownHostException -> "DNS: host not resolved / Ошибка DNS"
            e is java.net.SocketTimeoutException -> "Network timeout / Сервер не ответил вовремя"
            e is java.net.ConnectException -> "Connection failed / Не удалось соединиться"
            e is java.net.URISyntaxException -> "Invalid URI / Некорректный формат ссылки"
            e is org.json.JSONException -> "Invalid or unsupported JSON / Ошибка JSON"
            message in safe || Regex("HTTP [0-9]{3}").matches(message) -> message
            e is IllegalArgumentException && listOf("Unsupported URI parameters: ", "No compatible servers: ", "Partial refresh rejected: ").any { message.startsWith(it) } && message.length <= 1800 -> message
            e is IllegalArgumentException -> "Invalid or unsupported configuration / Некорректная или неподдерживаемая конфигурация"
            else -> "Operation failed: ${e.javaClass.simpleName}"
        }
    }}}
    fun import(raw:String,done:()->Unit){if(busy.value)return;busy.value=true;act{try{notice.value=repo.importText(raw);done()}finally{busy.value=false}}}
    fun select(id:String){act {repo.text("selected",id);if(tunnel.value.phase in listOf("on","connecting"))Tunnel.start(getApplication(),manual=true)}}
    val tcpResults=MutableStateFlow<Map<String,Long?>>(emptyMap())
    fun test(rows:List<Server>){
        if(busy.value || rows.isEmpty())return
        val mode=settings.value.pingMethod;val url=settings.value.probe
        if(mode!="tcp" && tunnel.value.phase in listOf("connecting","stopping")){notice.value="Wait until VPN state is stable / Дождитесь завершения подключения";return}
        busy.value=true
        act{try{
            var ok=0
            for(row in rows){
                val ping=withContext(Dispatchers.IO){try{
                    if(mode=="tcp")tcpPing(Vault.open(row.secret)) else {
                        libv2ray.Libv2ray.initCoreEnv(getApplication<Application>().filesDir.absolutePath,"")
                        libv2ray.Libv2ray.measureOutboundDelay(coreConfig(Vault.open(row.secret),tun=false),url).takeIf{it>=0}
                    }
                }catch(e:CancellationException){throw e}catch(_:Exception){null}}
                if(mode=="tcp")tcpResults.update{it+(row.id to ping)} else repo.dao.latency(row.id,ping)
                if(ping!=null)ok++
            }
            notice.value="${mode.uppercase(Locale.ROOT)}: $ok/${rows.size} · "+if(rows.size==1){val id=rows.first().id;val ms=if(mode=="tcp")tcpResults.value[id] else repo.dao.server(id)?.latency;ms?.let{"$it ms"}?:"No response / Нет ответа"}else "Test complete / Проверка завершена"
        }finally{busy.value=false}}
    }
    fun best(rows:List<Server>){rows.filter { it.latency!=null }.minByOrNull { it.latency!! }?.let { select(it.id) }?:run{notice.value="Test servers first / Сначала проверьте серверы"}}
    fun refresh(rows:List<Subscription>){if(busy.value)return;busy.value=true;act{try{var failed=0;val issues=mutableListOf<String>();for(s in rows){try{repo.refresh(s)}catch(e:CancellationException){throw e}catch(e:Exception){failed++;val m=e.message.orEmpty();if(listOf("Partial refresh rejected: ","No compatible servers: ").any{m.startsWith(it)} && m.length<=1800)issues.add(m)}};notice.value="Updated / Обновлено: ${rows.size-failed}/${rows.size}" + if(issues.isEmpty()) "" else "\n"+issues.take(3).joinToString("\n")}finally{busy.value=false}}}
}
private val Red=Color(0xFFFF3030)
private val dark=darkColorScheme(primary=Red,onPrimary=Color.White,background=Color(0xFF090909),surface=Color(0xFF1C1C1C),surfaceVariant=Color(0xFF262626),onSurface=Color(0xFFF5F5F5),onBackground=Color(0xFFF5F5F5),onSurfaceVariant=Color(0xFFAAAAAA),outline=Color(0xFF555555),secondary=Color(0xFFE1E1E1))
private val light=lightColorScheme(primary=Color(0xFFCC1515),onPrimary=Color.White,background=Color(0xFFF5F5F5),surface=Color.White,surfaceVariant=Color(0xFFE7E7E7),onSurface=Color(0xFF101010),onBackground=Color(0xFF101010),onSurfaceVariant=Color(0xFF505050),outline=Color(0xFF777777),secondary=Color(0xFF333333))
private val LocalRu=compositionLocalOf { true }
@Composable private fun tr(ru:String,en:String)=if(LocalRu.current)ru else en
@Composable private fun heading(text:String,size:Int=30){DotHeading(text,size)}
@Composable private fun PageTitle(text:String,back:()->Unit){Row(verticalAlignment=Alignment.CenterVertically){TextButton(onClick=back){Text("‹  "+tr("Назад","Back"))};Spacer(Modifier.width(8.dp));heading(text,24)}}
@Composable private fun Panel(content:@Composable ColumnScope.()->Unit){Surface(color=MaterialTheme.colorScheme.surface,shape=RoundedCornerShape(24.dp),border=BorderStroke(1.dp,MaterialTheme.colorScheme.outline.copy(alpha=.28f)),modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(9.dp),content=content)}}
@Composable private fun NullApp(vm:Vm, incoming:String?, consume:()->Unit){
    val s by vm.settings.collectAsStateWithLifecycle();val servers by vm.servers.collectAsStateWithLifecycle();val subs by vm.subs.collectAsStateWithLifecycle();val sessions by vm.sessions.collectAsStateWithLifecycle();val tunnel by vm.tunnel.collectAsStateWithLifecycle();val notice by vm.notice.collectAsStateWithLifecycle();val busy by vm.busy.collectAsStateWithLifecycle()
    val context=LocalContext.current;val scope=rememberCoroutineScope();val isDark=isSystemInDarkTheme();val ru=s.language=="ru" || s.language=="system" && Locale.getDefault().language=="ru"
    val colors=when(s.theme){"light"->light;"dark"->dark;"amoled"->dark.copy(background=Color.Black,surface=Color(0xFF111111));else->if(isDark)dark else light}
    var page by rememberSaveable {mutableStateOf("home")};var importText by remember {mutableStateOf("")};var importBack by rememberSaveable {mutableStateOf("home")};var filterSub by rememberSaveable {mutableStateOf<String?>(null)};var onboardingAgain by rememberSaveable {mutableStateOf(false)};var choose by remember {mutableStateOf(false)}
    val active=servers.filter{ row->row.sub==null || subs.any {it.id==row.sub && it.enabled} }; val selected=active.find {it.id==s.selected}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){if(it.resultCode==android.app.Activity.RESULT_OK)Tunnel.start(context)else vm.notice.value="VPN permission denied / Разрешение отклонено"}
    val scan=rememberLauncherForActivityResult(ScanContract()){result->result.contents?.let{importText=it;importBack=page;page="import"}}
    val file=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)scope.launch {try{importText=withContext(Dispatchers.IO){context.contentResolver.openInputStream(uri)!!.use{it.readBounded()}}}catch(_:Exception){vm.notice.value="Invalid file / Ошибка файла"}}}
    fun beginConnection(){val p=VpnService.prepare(context);if(p==null)Tunnel.start(context)else permission.launch(p)}
    var notificationAsked by rememberSaveable{mutableStateOf(false)}
    val notificationPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){beginConnection()}
    fun connect(){if(tunnel.phase in listOf("on","connecting")){Tunnel.stop(context);return};if(tunnel.phase=="stopping")return;if(selected==null && (!s.smartConnect || active.isEmpty())){page="servers";return};if(android.os.Build.VERSION.SDK_INT>=33 && !notificationAsked && androidx.core.content.ContextCompat.checkSelfPermission(context,android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){notificationAsked=true;notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)}else beginConnection()}
    fun scanQr(){scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("NULL VPN · QR").setBeepEnabled(false).setOrientationLocked(false))}
    LaunchedEffect(incoming){if(incoming!=null){importText=incoming;importBack="home";page="import";consume()}}
    BackHandler(page!="home" || onboardingAgain){if(onboardingAgain)onboardingAgain=false else page=if(page=="import")importBack else "home"}
    CompositionLocalProvider(LocalRu provides ru){MaterialTheme(colorScheme=colors){Surface(Modifier.fillMaxSize(),color=colors.background){Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=18.dp)){
        if(!s.onboard || onboardingAgain){Onboarding {vm.act{vm.repo.bool("onboard",true)};onboardingAgain=false}}else{
            Box(Modifier.weight(1f).fillMaxWidth()) { when(page){
                "home"->Home(tunnel,selected,s,::connect,{scanQr()},{page="settings"},{choose=true},{importBack="home";page="import"},{page="diagnostics"},{vm.act{vm.repo.bool("smartConnect",it)}})
                "servers"->Servers(active.filter {filterSub==null || it.sub==filterSub},s.selected,vm,{filterSub=null;page="home"},{importBack="servers";page="import"},busy)
                "subs"->Subscriptions(subs,servers,vm,{page="home"},{importBack="subs";page="import"},{filterSub=it;page="servers"},busy)
                "import"->Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){PageTitle("IMPORT"){page=importBack};Text(tr("Вставьте HTTPS-подписку, VLESS, VMess, Trojan, SS или Xray JSON.","Paste HTTPS subscription, VLESS, VMess, Trojan, SS or Xray JSON."));OutlinedTextField(importText,{importText=it},Modifier.fillMaxWidth().height(170.dp),label={Text(tr("Ссылка или конфигурация","Link or config"))});Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedButton(onClick={val clip=context.getSystemService(android.content.ClipboardManager::class.java).primaryClip;importText=clip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()}){Text(tr("Вставить","Paste"))};OutlinedButton(onClick={scanQr()}){Text("QR")};OutlinedButton(onClick={file.launch(arrayOf("*/*"))}){Text(tr("Файл","File"))}};Button(enabled=importText.isNotBlank()&&!busy,onClick={vm.import(importText){importText="";page=importBack}},modifier=Modifier.fillMaxWidth()){Text(tr("Импортировать","Import"))}}
                "settings"->SettingsPage(s,vm,{page="home"},{page=it},{onboardingAgain=true})
                "split"->Split(s,vm){page="settings"}
                "stats"->Stats(sessions,tunnel,vm){page="home"}
                "diagnostics"->DiagnosticPage(tunnel,s,{page="home"})
                "about"->Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){PageTitle("ABOUT"){page="settings"};heading("NULL VPN",38);Text("0.2.1-alpha · Android 10+");Text(tr("Неофициальный независимый проект. Nothing OS — источник визуального вдохновения. Оригинальный Ndot подключается только при наличии лицензии.","Independent project inspired by Nothing OS. Original Ndot is optional and requires permission."));Text("Xray-core / AndroidLibXrayLite · see source licenses\nAndroidX / Kotlin / ZXing · Apache-2.0\nOriginal bitmap lettering · project source");Text(tr("Экспериментальная сборка. Проверка утечек и совместимости ядра обязательна.","Experimental build. Leak and core compatibility testing required."))}
            }}
            if(page in listOf("home","servers","subs","stats")) NavigationBar(containerColor=colors.background){listOf("home" to tr("Главная","Home"),"servers" to tr("Серверы","Servers"),"subs" to tr("Подписки","Subs"),"stats" to tr("Статистика","Stats")).forEachIndexed{i,p->NavigationBarItem(selected=page==p.first,onClick={filterSub=null;page=p.first},icon={NavGlyph(i,if(page==p.first)Red else colors.onSurfaceVariant)},label={Text(p.second,fontSize=10.sp)},colors=NavigationBarItemDefaults.colors(indicatorColor=colors.surfaceVariant,selectedIconColor=Red))}}
        }
        if(choose){AlertDialog(onDismissRequest={choose=false},title={heading("SERVERS",24)},text={LazyColumn(Modifier.heightIn(max=360.dp)){items(active){row->TextButton(onClick={vm.select(row.id);choose=false}){Text("${flag(row.country)}  ${row.title}")}}}},confirmButton={TextButton(onClick={choose=false;page="servers"}){Text(tr("Все серверы","All servers"))}},dismissButton={TextButton(onClick={choose=false}){Text(tr("Закрыть","Close"))}})}
        if(notice!=null){AlertDialog(onDismissRequest={vm.notice.value=null},title={heading("NULL",24)},text={Text(notice.orEmpty())},confirmButton={TextButton(onClick={vm.notice.value=null}){Text("OK")}})}
    }}}}
}
@Composable private fun Home(t:TunnelState,server:Server?,s:Settings,connect:()->Unit,scan:()->Unit,settings:()->Unit,choose:()->Unit,import:()->Unit,diagnostics:()->Unit,smart:(Boolean)->Unit){
    val haptic=LocalHapticFeedback.current
    var elapsed by remember { mutableLongStateOf(0L) }
    LaunchedEffect(t.phase,t.since){if(t.phase=="on")while(true){elapsed=((SystemClock.elapsedRealtime()-t.since)/1000).coerceAtLeast(0);delay(1000)}else elapsed=0}
    val scheme=MaterialTheme.colorScheme
    val status=when(t.phase){"on"->tr("ПОДКЛЮЧЕНО","CONNECTED");"connecting"->tr("ПОДКЛЮЧЕНИЕ","CONNECTING");"stopping"->tr("ОТКЛЮЧЕНИЕ","STOPPING");"error"->tr("ОШИБКА","ERROR");else->tr("НЕ ПОДКЛЮЧЕНО","OFFLINE")}
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom=12.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){heading("NULL VPN",32);Spacer(Modifier.weight(1f));TextButton(onClick=scan){Text("QR")};TextButton(onClick=settings){Text(tr("Меню","Menu"))}}
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){Row(verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(8.dp).background(if(t.phase=="on")Red else scheme.onSurfaceVariant,CircleShape));Spacer(Modifier.width(8.dp));Text("01 / VPN",fontSize=12.sp)};Text(if(s.smartConnect)"SMART / ON" else "MANUAL",fontSize=11.sp,color=scheme.onSurfaceVariant)}
        Surface(shape=RoundedCornerShape(30.dp),color=scheme.surface,modifier=Modifier.fillMaxWidth(),border=BorderStroke(1.dp,scheme.outline.copy(alpha=.3f))){Column(Modifier.padding(16.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
            heading(status,25)
            PowerControl(t.phase,s.motion){if(s.haptic)haptic.performHapticFeedback(HapticFeedbackType.LongPress);connect()}
            heading("%02d:%02d:%02d".format(elapsed/3600,elapsed/60%60,elapsed%60),38)
            if(t.phase=="connecting")Text(when(t.error){"smart-select"->tr("Тестирование серверов","Testing servers");"smart-switch"->tr("Поиск другого сервера","Finding another server");else->tr("Запуск туннеля","Starting tunnel")},color=scheme.onSurfaceVariant,fontSize=12.sp)
            if(t.phase=="error")Text(tr("Не удалось подключиться: ${t.error.orEmpty()}","Connection failed: ${t.error.orEmpty()}"),color=Red,fontSize=13.sp)
        }}
        Panel {
            Text(tr("СЕРВЕР","SERVER"),fontSize=11.sp,color=scheme.onSurfaceVariant)
            if(server==null){Text(tr("Добавьте подписку или ссылку","Add a subscription or link"));Button(onClick=import,modifier=Modifier.fillMaxWidth()){Text(tr("Импортировать","Import"))}}
            else {Row(verticalAlignment=Alignment.CenterVertically){Text(flag(server.country),fontSize=32.sp);Spacer(Modifier.width(12.dp));Column(Modifier.weight(1f)){Text(server.title,fontWeight=FontWeight.Bold,maxLines=2);Text("${server.protocol.uppercase()}  /  HTTPS ${server.latency?.let{"$it ms"}?:"—"}",color=scheme.onSurfaceVariant,fontSize=13.sp)}};OutlinedButton(onClick=choose,modifier=Modifier.fillMaxWidth()){Text(tr("Сменить сервер","Change server"))}}
            Toggle("Smart Connect",s.smartConnect,smart)
        }
        Panel {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Column(Modifier.weight(1f)){Text(tr("ЗАГРУЗКА","DOWNLOAD"),fontSize=11.sp);heading(if(t.phase=="on")rate(t.downRate)else "—",22)};Column(Modifier.weight(1f),horizontalAlignment=Alignment.End){Text(tr("ОТДАЧА","UPLOAD"),fontSize=11.sp);heading(if(t.phase=="on")rate(t.upRate)else "—",22)}}
            Canvas(Modifier.fillMaxWidth().height(34.dp)){val v=t.samples;val peak=v.maxOrNull()?.coerceAtLeast(1L)?:1L;if(v.size>1)v.zipWithNext().forEachIndexed{i,(a,b)->drawLine(Red,Offset(i*size.width/(v.size-1),size.height-a.toFloat()/peak*size.height),Offset((i+1)*size.width/(v.size-1),size.height-b.toFloat()/peak*size.height),2.dp.toPx(),StrokeCap.Round)}}
            Text(tr("Трафик: ","Traffic: ")+if(t.phase=="on")bytes(t.down+t.up)else "—")
        }
        Panel {Text(tr("ИНСТРУМЕНТЫ","TOOLS"),fontSize=11.sp,color=scheme.onSurfaceVariant);Button(onClick=diagnostics,modifier=Modifier.fillMaxWidth()){Text("IP Check  /  Leak Test  /  Speedtest")}}
    }
}
@Composable private fun PowerControl(phase:String,motion:Boolean,onClick:()->Unit){
    val scheme=MaterialTheme.colorScheme
    val running=phase=="on";val waiting=phase=="connecting"||phase=="stopping"
    val label=when(phase){"on"->tr("Отключить","Disconnect");"connecting"->tr("Отмена","Cancel");"stopping"->tr("Отключение","Stopping");"error"->tr("Повторить","Retry");else->tr("Подключить","Connect")}
    val fill=if(running||phase=="error")Red else if(waiting)scheme.surfaceVariant else Color(0xFFF5F5F5)
    val ink=if(running||phase=="error")Color.White else if(waiting)scheme.onSurface else Color(0xFF090909)
    val dots=scheme.onSurfaceVariant
    val corner by animateDpAsState(if(running)30.dp else 80.dp,animationSpec=if(motion)spring(stiffness=Spring.StiffnessLow)else snap(),label="power")
    val spin=if(motion&&waiting){val a=rememberInfiniteTransition(label="orbit");a.animateFloat(0f,360f,infiniteRepeatable(tween(1900,easing=LinearEasing)),label="spin").value}else 0f
    Box(Modifier.size(212.dp),contentAlignment=Alignment.Center){Canvas(Modifier.fillMaxSize()){
        for(ring in 0..2){val radius=size.minDimension*(.36f+ring*.055f);val n=48+ring*12;for(i in 0 until n){val a=i*360f/n;val angle=(a+if(ring%2==0)spin else -spin)*PI/180;val active=running||waiting&&i%9<3;drawCircle(if(active)Red.copy(alpha=if(running).8f else .9f)else dots.copy(alpha=.3f),1.45.dp.toPx(),Offset(center.x+cos(angle).toFloat()*radius,center.y+sin(angle).toFloat()*radius))}}
    };Surface(onClick=onClick,enabled=phase!="stopping",modifier=Modifier.size(142.dp).semantics{contentDescription=label},shape=RoundedCornerShape(corner),color=fill){Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){Canvas(Modifier.size(42.dp)){val w=size.width;val h=size.height;val stroke=3.dp.toPx();if(running){drawRoundRect(ink,topLeft=Offset(w*.25f,h*.25f),size=androidx.compose.ui.geometry.Size(w*.5f,h*.5f),cornerRadius=androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))}else if(waiting){drawLine(ink,Offset(w*.28f,h*.28f),Offset(w*.72f,h*.72f),stroke,StrokeCap.Round);drawLine(ink,Offset(w*.72f,h*.28f),Offset(w*.28f,h*.72f),stroke,StrokeCap.Round)}else{drawArc(ink,-45f,270f,false,topLeft=Offset(w*.15f,h*.18f),size=androidx.compose.ui.geometry.Size(w*.7f,h*.7f),style=androidx.compose.ui.graphics.drawscope.Stroke(stroke,cap=StrokeCap.Round));drawLine(ink,Offset(w*.5f,h*.05f),Offset(w*.5f,h*.47f),stroke,StrokeCap.Round)}};Spacer(Modifier.height(8.dp));Text(label,color=ink,fontWeight=FontWeight.Bold,fontSize=13.sp,maxLines=1)}}}
}
@Composable private fun NavGlyph(index:Int,color:Color){Canvas(Modifier.size(24.dp)){val w=size.width;val h=size.height;val stroke=1.8.dp.toPx();when(index){0->{drawCircle(color,w*.33f,style=androidx.compose.ui.graphics.drawscope.Stroke(stroke));drawLine(color,Offset(w*.5f,h*.05f),Offset(w*.5f,h*.48f),stroke,StrokeCap.Round)};1->{for(i in 0..2){val y=h*(.2f+.3f*i);drawLine(color,Offset(w*.16f,y),Offset(w*.84f,y),stroke,StrokeCap.Round);drawCircle(color,2.dp.toPx(),Offset(w*.16f,y))}};2->{drawRoundRect(color,topLeft=Offset(w*.17f,h*.13f),size=androidx.compose.ui.geometry.Size(w*.66f,h*.74f),cornerRadius=androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),style=androidx.compose.ui.graphics.drawscope.Stroke(stroke));for(i in 0..2)drawLine(color,Offset(w*.3f,h*(.35f+.16f*i)),Offset(w*.7f,h*(.35f+.16f*i)),stroke)};else->{for(i in 0..3){val x=w*(.16f+.22f*i);drawLine(color,Offset(x,h*.85f),Offset(x,h*(.65f-.14f*i)),stroke,StrokeCap.Round)}}}}}
@Composable private fun DiagnosticPage(t:TunnelState,s:Settings,back:()->Unit){
    val c=LocalContext.current
    var missing by remember{mutableStateOf(false)}
    fun launchProbe(){val intent=Intent().setClassName("space.nullvpn.probe","space.nullvpn.probe.ProbeActivity");try{c.startActivity(intent)}catch(_:ActivityNotFoundException){missing=true}}
    fun browser(url:String){runCatching{c.startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse(url)))}}
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
        PageTitle("DIAGNOSTICS",back)
        Panel{heading("NETWORK",24);Text(tr("Состояние ядра: ","Core state: ")+t.phase);Text("RTT: ${t.latency?.let{"$it ms"}?:"—"}");Text(tr("NULL VPN исключён из туннеля. Для реальных измерений установите NULL Probe и включите его в правила VPN.","NULL VPN bypasses the tunnel. Install NULL Probe and include it in VPN rules for real measurements."));if(s.split=="only"&&"space.nullvpn.probe" !in s.apps)Text(tr("Добавьте NULL Probe в список выбранных приложений.","Add NULL Probe to allowed apps."),color=Red);if(s.split=="except"&&"space.nullvpn.probe" in s.apps)Text(tr("Уберите NULL Probe из исключений.","Remove NULL Probe from exclusions."),color=Red);Button(onClick={launchProbe()},modifier=Modifier.fillMaxWidth()){Text("IP Check / Speedtest")};if(missing)Text(tr("Установите probe-debug.apk из сборки проекта.","Install probe-debug.apk from project build."),color=Red)}
        Panel{heading("LEAK TEST",24);Text(tr("Сравните IP, DNS, IPv6 и WebRTC до и после подключения в браузере, входящем в VPN. Проверка не гарантирует отсутствие утечек.","Compare IP, DNS, IPv6 and WebRTC before and after connecting in an included browser. This cannot guarantee absence of leaks."));Text(tr("Внешние сервисы увидят адрес подключения.","External services will see your connection IP."));OutlinedButton(onClick={browser("https://ipleak.net/")},modifier=Modifier.fillMaxWidth()){Text("IP / DNS / IPv6 / WebRTC")};OutlinedButton(onClick={browser("https://dnsleaktest.com/")},modifier=Modifier.fillMaxWidth()){Text("DNS Leak Test")};OutlinedButton(onClick={browser("https://speed.cloudflare.com/")},modifier=Modifier.fillMaxWidth()){Text(tr("Speedtest в браузере","Browser Speedtest"))}}
    }
}

private fun bytes(n:Long):String=when{n>=1024L*1024*1024->"%.1f GB".format(n/1073741824.0);n>=1048576->"%.1f MB".format(n/1048576.0);n>=1024->"%.1f KB".format(n/1024.0);else->"$n B"}
private fun rate(n:Long)=bytes(n)+"/s"
@Composable private fun Onboarding(done:()->Unit){
    var step by rememberSaveable {mutableIntStateOf(0)}
    val titles=listOf("WELCOME","IMPORT","SERVERS","CONNECT","PRIVACY","READY")
    val messages=if(LocalRu.current)listOf("NULL VPN — минималистичный клиент для ваших серверов.","Добавьте HTTPS-подписку или отдельную VLESS-ссылку. Конфигурации хранятся на устройстве.","Выберите сервер и измерьте задержку. Флаг показывается только при наличии данных.","Android запросит разрешение VPN. Для проверки выполняется HTTPS-запрос через ядро: по умолчанию www.gstatic.com. Адрес можно изменить в настройках.","Можно выбрать приложения для VPN. NULL VPN исключён из туннеля; системный Kill Switch с этой версией ядра не проверен.","Добавьте конфигурацию и подключитесь. Никаких аккаунтов и рекламы.")else listOf("A minimal client for your own VPN servers.","Add an HTTPS subscription or VLESS link. Configs remain on the device.","Select a server and measure latency. Unknown regions stay unknown.","Android will request VPN permission. A core HTTPS probe uses www.gstatic.com by default; change this in settings.","Choose apps to tunnel. NULL VPN itself bypasses the VPN; Android lockdown is not verified for this backend.","Import a configuration and connect. No accounts or advertising.")
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(20.dp)) {Row(verticalAlignment=Alignment.CenterVertically){heading("NULL VPN",27);Spacer(Modifier.weight(1f));TextButton(onClick=done){Text(tr("Пропустить","Skip"))}};Spacer(Modifier.weight(1f));Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){Canvas(Modifier.size(215.dp)){val c=center;for(i in 0..15)for(j in 0..15){val dx=i-7.5;val dy=j-7.5;val r=sqrt(dx*dx+dy*dy);if(r<7.7 && (step%2==0||r>2.7))drawCircle(if((i+j+step)%5==0)Red else Color.Gray,2.4.dp.toPx(),Offset(c.x+dx.toFloat()*size.width/17,c.y+dy.toFloat()*size.height/17))}}};heading("0${step+1} / ${titles[step]}",34);Text(messages[step],fontSize=19.sp);Spacer(Modifier.weight(1f));Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){repeat(6){i->Box(Modifier.weight(1f).height(5.dp).background(if(i<=step)Red else MaterialTheme.colorScheme.surfaceVariant,CircleShape))}};Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedButton(onClick={step--},enabled=step>0,modifier=Modifier.weight(1f)){Text(tr("Назад","Back"))};Button(onClick={if(step==5)done()else step++},modifier=Modifier.weight(1f)){Text(if(step==5)tr("Начать","Start")else tr("Далее","Next"))}}}
}
@Composable private fun Servers(rows:List<Server>,selected:String,vm:Vm,back:()->Unit,import:()->Unit,busy:Boolean){
    var q by rememberSaveable {mutableStateOf("")};var sort by rememberSaveable{mutableStateOf("name")};var favorites by rememberSaveable{mutableStateOf(false)};var group by rememberSaveable{mutableStateOf("none")}
    val options by vm.settings.collectAsStateWithLifecycle()
    val tcp by vm.tcpResults.collectAsStateWithLifecycle()
    fun latency(r:Server):Long?=if(options.pingMethod=="tcp")tcp[r.id]else r.latency
    val result=rows.filter{(!favorites||it.favorite)&&("${it.title} ${it.country.orEmpty()} ${it.protocol}".contains(q,true))}.let{when(sort){"ping"->it.sortedBy{r->latency(r)?:Long.MAX_VALUE};"country"->it.sortedBy{r->r.country?:"ZZ"};else->it.sortedBy{r->r.title.lowercase()}}}
    val groups=when(group){"country"->result.groupBy{it.country?:"—"};"sub"->result.groupBy{it.sub?.take(8)?:"Manual"};else->mapOf("" to result)}
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(9.dp)){PageTitle("SERVERS",back);OutlinedTextField(q,{q=it},Modifier.fillMaxWidth(),singleLine=true,label={Text(tr("Поиск","Search"))});Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){FilterChip(selected=favorites,onClick={favorites=!favorites},label={Text("★")});FilterChip(selected=sort=="ping",onClick={sort=if(sort=="ping")"name" else  "ping"},label={Text("ms")});FilterChip(selected=sort=="country",onClick={sort=if(sort=="country")"name" else  "country"},label={Text(tr("Страна","Country"))});FilterChip(selected=group!="none",onClick={group=when(group){"none"->"country";"country"->"sub";else->"none"}},label={Text(when(group){"country"->"🌐";"sub"->"▤";else->tr("Группы","Group")})})};Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){OutlinedButton(onClick=import,modifier=Modifier.weight(1f)){Text("+")};OutlinedButton(onClick={vm.test(result)},enabled=!busy&&result.isNotEmpty(),modifier=Modifier.weight(1f)){Text(tr("Пинг","Ping"))};OutlinedButton(onClick={if(options.pingMethod=="tcp"){result.filter{latency(it)!=null}.minByOrNull{latency(it)!!}?.let{vm.select(it.id)}?:run{vm.notice.value="Test servers first / Сначала проверьте серверы"}}else vm.best(result)},enabled=!busy,modifier=Modifier.weight(1f)){Text(tr("Лучший","Best"))}}
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth());if(result.isEmpty())Text(tr("Нет серверов. Добавьте конфигурацию.","No servers. Import a configuration."));LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)){groups.forEach{(key,items)->if(key.isNotEmpty())item{Text(key,color=MaterialTheme.colorScheme.onSurfaceVariant)};items(items,key={it.id}){r->Panel {Row(verticalAlignment=Alignment.CenterVertically){Text(flag(r.country),fontSize=27.sp);Spacer(Modifier.width(10.dp));Column(Modifier.weight(1f).clickable{vm.select(r.id)}){Text(r.title,fontWeight=FontWeight.Bold);Text("${r.protocol.uppercase()} · ${options.pingMethod.uppercase(Locale.ROOT)} · ${latency(r)?.let{"$it ms"}?:if(options.pingMethod=="tcp" && tcp.containsKey(r.id))tr("Нет ответа","No response")else "—"}",fontSize=12.sp)};TextButton(onClick={vm.act{vm.repo.dao.favorite(r.id,!r.favorite)}}){Text(if(r.favorite)"★" else "☆",fontSize=24.sp)};if(r.id==selected)Text("●",color=Red)};Row{TextButton(onClick={vm.select(r.id)}){Text(tr("Выбрать","Select"))};TextButton(onClick={vm.test(listOf(r))},enabled=!busy){Text(tr("Пинг","Ping"))};if(r.sub==null)TextButton(onClick={vm.act{if(vm.tunnel.value.server==r.id)Tunnel.stop(vm.getApplication());vm.repo.dao.deleteServer(r.id);if(vm.settings.value.selected==r.id)vm.repo.text("selected","")}}){Text(tr("Удалить","Delete"))}}}}}}}
}
@Composable private fun Subscriptions(rows:List<Subscription>,servers:List<Server>,vm:Vm,back:()->Unit,import:()->Unit,open:(String)->Unit,busy:Boolean){
    var rename by remember{mutableStateOf<Subscription?>(null)};var name by remember{mutableStateOf("")};var deleting by remember{mutableStateOf<Subscription?>(null)}
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(10.dp)){PageTitle("SUBSCRIPTIONS",back);Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){Button(onClick=import){Text(tr("Добавить","Add"))};OutlinedButton(onClick={vm.refresh(rows.filter{it.enabled})},enabled=!busy&&rows.isNotEmpty()){Text(tr("Обновить все","Refresh all"))}};if(busy)LinearProgressIndicator(Modifier.fillMaxWidth());if(rows.isEmpty())Text(tr("Нет подписок.","No subscriptions."));LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp)){items(rows,key={it.id}){r->Panel {Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(r.name,fontWeight=FontWeight.Bold);Text("${servers.count{it.sub==r.id}} · ${if(r.updated>0)DateFormat.getDateTimeInstance().format(Date(r.updated))else "—"}",fontSize=12.sp)};Switch(checked=r.enabled,onCheckedChange={v->vm.act{vm.repo.dao.putSub(r.copy(enabled=v));if(!v&&servers.any{it.sub==r.id&&it.id==vm.tunnel.value.server})Tunnel.stop(vm.getApplication())}})};val used=if(r.upload!=null&&r.download!=null)r.upload+r.download else null;Text(tr("Использовано: ","Used: ")+(used?.let(::bytes)?:"—"));Text(tr("Осталось: ","Remaining: ")+(if(r.total!=null&&used!=null)bytes((r.total-used).coerceAtLeast(0))else "—"));Text(tr("Срок: ","Expires: ")+(r.expire?.takeIf{it>0}?.let{DateFormat.getDateInstance().format(Date(it*1000))}?:"—"));Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){TextButton(onClick={open(r.id)}){Text(tr("Серверы","Servers"))};TextButton(onClick={vm.refresh(listOf(r))},enabled=!busy){Text("↻")};TextButton(onClick={rename=r;name=r.name}){Text("✎")};TextButton(onClick={deleting=r}){Text("×")}}}}}}
    rename?.let{r->AlertDialog(onDismissRequest={rename=null},title={heading("RENAME",24)},text={OutlinedTextField(name,{name=it},singleLine=true)},confirmButton={TextButton(onClick={vm.act{vm.repo.dao.putSub(r.copy(name=name.take(100)))};rename=null},enabled=name.isNotBlank()){Text("OK")}},dismissButton={TextButton(onClick={rename=null}){Text(tr("Отмена","Cancel"))}})}
    deleting?.let{r->AlertDialog(onDismissRequest={deleting=null},title={heading("DELETE",24)},text={Text(r.name)},confirmButton={TextButton(onClick={vm.act{if(servers.any{it.sub==r.id&&it.id==vm.tunnel.value.server})Tunnel.stop(vm.getApplication());vm.repo.delete(r)};deleting=null}){Text(tr("Удалить","Delete"))}},dismissButton={TextButton(onClick={deleting=null}){Text(tr("Отмена","Cancel"))}})}
}
@Composable private fun SettingsPage(s:Settings,vm:Vm,back:()->Unit,open:(String)->Unit,onboard:()->Unit){val c=LocalContext.current;var dns by remember(s.dns){mutableStateOf(s.dns)};var mtu by remember(s.mtu){mutableStateOf(s.mtu.toString())};var probe by remember(s.probe){mutableStateOf(s.probe)}
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){PageTitle("SETTINGS",back);heading("DISPLAY",24);Panel{Text(tr("Тема","Theme"));listOf("system" to tr("Системная","System"),"light" to tr("Светлая","Light"),"dark" to tr("Тёмная","Dark"),"amoled" to "AMOLED").forEach{(k,v)->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=s.theme==k,onClick={vm.act{vm.repo.text("theme",k)}});Text(v)}};Toggle(tr("Анимации","Motion"),s.motion){vm.act{vm.repo.bool("motion",it)}};Toggle(tr("Виброотклик","Haptics"),s.haptic){vm.act{vm.repo.bool("haptic",it)}}};heading("SYSTEM",24);SystemControls(vm);heading("NETWORK",24);Panel{PingControls(s,vm);Toggle(tr("IPv6 (выключено = блокируется)","IPv6 (off = blocked)"),s.ipv6){vm.act{vm.repo.bool("ipv6",it)}};Toggle(tr("Smart Connect · лучшие из 12","Smart Connect · best of 12"),s.smartConnect){vm.act{vm.repo.bool("smartConnect",it)}};Toggle(tr("Smart Switch · до 3 замен","Smart Switch · up to 3 alternatives"),s.smartSwitch){vm.act{vm.repo.bool("smartSwitch",it)}};Text(tr("При смене туннеля возможен выход трафика напрямую. Kill Switch не поддерживается.","Traffic may bypass VPN during a switch. Kill switch is not supported."),fontSize=12.sp);Toggle(tr("Повторные попытки","Retry failed connection"),s.reconnect){vm.act{vm.repo.bool("reconnect",it)}};OutlinedTextField(dns,{dns=it},label={Text("DNS IPv4")},singleLine=true);OutlinedTextField(mtu,{mtu=it},label={Text("MTU 1280–1500")},singleLine=true);Text(tr("Адрес HTTPS-проверки","HTTPS test address"),fontSize=12.sp);Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){FilterChip(selected=probe=="https://www.gstatic.com/generate_204",onClick={probe="https://www.gstatic.com/generate_204"},label={Text("Google")});FilterChip(selected=probe=="https://cp.cloudflare.com/generate_204",onClick={probe="https://cp.cloudflare.com/generate_204"},label={Text("Cloudflare")})};OutlinedTextField(probe,{probe=it},label={Text("HTTPS probe URL")},singleLine=true);OutlinedButton(onClick={val m=mtu.toIntOrNull();val valid=dns.split('.').let{it.size==4&&it.all{p->(p.toIntOrNull() ?: -1) in 0..255}};val u=runCatching{java.net.URI(probe)}.getOrNull();if(m==null||m !in 1280..1500||!valid||u?.scheme!="https"||u.host==null||u.userInfo!=null){vm.notice.value="Invalid network settings"}else vm.act{vm.repo.text("dns",dns);vm.repo.int("mtu",m);vm.repo.text("probe",probe);vm.notice.value="Saved · reconnect to apply / Переподключитесь"}}){Text(tr("Сохранить","Save"))};TextButton(onClick={open("split")}){Text("Split tunneling")};TextButton(onClick={c.startActivity(Intent(AndroidSettings.ACTION_VPN_SETTINGS))}){Text("Android VPN settings")};Text(tr("Lockdown не поддерживается надёжно: приложение ядра исключено из VPN. Не используйте эту сборку для защиты критичных данных.","Lockdown is not reliably supported: the core app bypasses the VPN. Do not use this build for sensitive traffic."),fontSize=12.sp)};heading("DATA",24);Panel{Text(tr("Автообновление подписок","Subscription auto-refresh"));Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf(0,6,12,24).forEach{h->FilterChip(selected=s.refreshHours==h,onClick={vm.act{vm.repo.int("refreshHours",h);scheduleRefresh(c,h)}},label={Text(if(h==0)"OFF" else "${h}h")})}};TextButton(onClick={open("subs")}){Text(tr("Подписки","Subscriptions"))};TextButton(onClick={open("stats")}){Text(tr("Статистика и журнал","Stats and history"))}};heading("APP",24);Panel{Text(tr("Язык","Language"));Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf("system" to "AUTO","ru" to "RU","en" to "EN").forEach{(k,v)->FilterChip(selected=s.language==k,onClick={vm.act{vm.repo.text("language",k)}},label={Text(v)})}};TextButton(onClick=onboard){Text(tr("Повторить обучение","Repeat onboarding"))};TextButton(onClick={open("diagnostics")}){Text(tr("Диагностика","Diagnostics"))};TextButton(onClick={open("about")}){Text(tr("О приложении и лицензии","About and licenses"))}}}
}
@Composable private fun Toggle(label:String,value:Boolean,change:(Boolean)->Unit){Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(label,Modifier.weight(1f));Switch(value,change)}}
@Composable private fun Split(s:Settings,vm:Vm,back:()->Unit){val c=LocalContext.current;var q by rememberSaveable{mutableStateOf("")};val apps=remember{c.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0).map{it.activityInfo.packageName to it.loadLabel(c.packageManager).toString()}.distinctBy{it.first}.filter{it.first!=c.packageName}.sortedBy{it.second.lowercase()}};val filtered=apps.filter{it.second.contains(q,true)||it.first.contains(q,true)}
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(8.dp)){PageTitle("SPLIT TUNNEL",back);listOf("all" to tr("Все приложения (кроме NULL VPN)","All apps except NULL VPN"),"only" to tr("Только выбранные","Only selected"),"except" to tr("Кроме выбранных","Except selected")).forEach{(k,v)->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(s.split==k,{vm.act{vm.repo.text("split",k)}});Text(v)}};Text(tr("Изменения вступят в силу при переподключении. Показаны доступные для обнаружения приложения.","Reconnect to apply changes. Only discoverable launchable apps are listed."),fontSize=12.sp);OutlinedTextField(q,{q=it},Modifier.fillMaxWidth(),label={Text(tr("Поиск","Search"))});Row{TextButton(onClick={vm.act{vm.repo.apps(s.apps+filtered.map{it.first})}}){Text(tr("Выбрать все","Select all"))};TextButton(onClick={vm.act{vm.repo.apps(s.apps-filtered.map{it.first}.toSet())}}){Text(tr("Снять выбор","Clear"))}};LazyColumn{items(filtered,key={it.first}){(pkg,name)->Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.fillMaxWidth().clickable{vm.act{vm.repo.apps(if(pkg in s.apps)s.apps-pkg else s.apps+pkg)}}){Checkbox(pkg in s.apps,{v->vm.act{vm.repo.apps(if(v)s.apps+pkg else s.apps-pkg)}});Column{Text(name);Text(pkg,fontSize=11.sp)}}}}}
}
@Composable private fun Stats(rows:List<Session>,t:TunnelState,vm:Vm,back:()->Unit){var clear by remember{mutableStateOf(false)};var period by rememberSaveable{mutableIntStateOf(7)};val filtered=rows.filter{it.start>=System.currentTimeMillis()-period*86400000L};Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(10.dp)){PageTitle("STATISTICS",back);TextButton(onClick={clear=true}){Text(tr("Очистить историю","Clear history"))};if(clear)AlertDialog(onDismissRequest={clear=false},title={heading("CLEAR",24)},text={Text(tr("Удалить завершённые сессии?","Delete completed sessions?"))},confirmButton={TextButton(onClick={clear=false;vm.act{vm.repo.dao.clearSessions()}}){Text(tr("Удалить","Delete"))}},dismissButton={TextButton(onClick={clear=false}){Text(tr("Отмена","Cancel"))}});Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf(1,7,30).forEach{d->FilterChip(selected=period==d,onClick={period=d},label={Text("${d}D")})}};Panel{Text(tr("Завершённые сессии","Completed sessions"));heading(bytes(filtered.sumOf{it.down+it.up}),34);Text("↓ ${bytes(filtered.sumOf{it.down})}   ↑ ${bytes(filtered.sumOf{it.up})}");if(t.phase=="on")Text(tr("Текущая сессия: ","Current session: ")+bytes(t.down+t.up))};heading("HISTORY",24);if(filtered.isEmpty())Text(tr("Нет завершённых сессий.","No completed sessions."));LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)){items(filtered,key={it.id}){r->Panel{Text(DateFormat.getDateTimeInstance().format(Date(r.start)));Text("↓ ${bytes(r.down)}   ↑ ${bytes(r.up)} · ${r.result}")}}}}}


@Composable private fun PingControls(s:Settings,vm:Vm){
    Text(tr("Метод проверки задержки","Latency test method"),fontWeight=FontWeight.Bold)
    listOf("https" to tr("HTTPS через Xray","HTTPS through Xray"),"tcp" to tr("TCP до адреса сервера","TCP to server endpoint")).forEach{(key,label)->
        Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=s.pingMethod==key,onClick={vm.act{vm.repo.text("pingMethod",key)}});Text(label)}
    }
    Text(tr("TCP проверяет доступность порта напрямую, а не работу VPN. Smart Connect и Smart Switch всегда используют HTTPS через ядро. TCP-результаты хранятся до закрытия приложения.","TCP checks the endpoint directly, not the VPN. Smart Connect and Smart Switch always use HTTPS through the core. TCP results are held in memory."),fontSize=12.sp)
}
@Composable private fun SystemControls(vm:Vm){
    val c=LocalContext.current
    val ru=LocalRu.current
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->vm.notice.value=if(granted)if(ru)"Уведомления разрешены" else "Notifications enabled" else if(ru)"Разрешите уведомления в системных настройках" else "Enable notifications in system settings"}
    Panel {
        Text(tr("Шторка и уведомления","Quick settings and notifications"),fontWeight=FontWeight.Bold)
        Text(tr("Уведомление с таймером и кнопкой отключения отображается во время работы VPN, если Android разрешает уведомления.","The VPN notification shows a timer and stop action while running, if Android permits notifications."),fontSize=12.sp)
        OutlinedButton(onClick={if(android.os.Build.VERSION.SDK_INT>=33 && androidx.core.content.ContextCompat.checkSelfPermission(c,android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)else c.startActivity(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE,c.packageName))},modifier=Modifier.fillMaxWidth()){Text(tr("Разрешить уведомления","Enable notifications"))}
        TextButton(onClick={c.startActivity(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE,c.packageName))}){Text(tr("Системные настройки уведомлений","System notification settings"))}
        OutlinedButton(onClick={
            if(android.os.Build.VERSION.SDK_INT>=33){
                runCatching{c.getSystemService(android.app.StatusBarManager::class.java).requestAddTileService(ComponentName(c,QuickTile::class.java),"NULL VPN",android.graphics.drawable.Icon.createWithResource(c,R.drawable.ic_power),androidx.core.content.ContextCompat.getMainExecutor(c)){result->
                    vm.notice.value=when(result){0->if(ru)"Плитка не добавлена" else "Tile not added";1,2->if(ru)"Плитка доступна в шторке" else "Tile available";else->if(ru)"Добавьте плитку через редактор шторки" else "Add the tile through Quick Settings editor"}
                }}.onFailure{vm.notice.value=if(ru)"Добавьте плитку через редактор шторки" else "Add tile through Quick Settings editor"}
            }else vm.notice.value=if(ru)"Откройте шторку дважды, нажмите редактирование и перетащите NULL VPN в активные плитки." else "Expand Quick Settings, tap edit, and drag NULL VPN into active tiles."
        },modifier=Modifier.fillMaxWidth()){Text(tr("Добавить плитку NULL VPN","Add NULL VPN tile"))}
    }
}
