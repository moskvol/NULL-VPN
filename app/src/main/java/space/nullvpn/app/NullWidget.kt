package space.nullvpn.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.widget.RemoteViews
import java.util.Locale

class NullWidget:AppWidgetProvider(){
    override fun onUpdate(context:Context,manager:AppWidgetManager,ids:IntArray){render(context,manager,ids)}
    override fun onReceive(context:Context,intent:Intent){
        super.onReceive(context,intent)
        if(intent.action==ACTION){
            val phase=Tunnel.state.value.phase
            if(phase=="on"||phase=="connecting")Tunnel.stop(context)
            else if(phase!="stopping" && VpnService.prepare(context)==null) runCatching{Tunnel.start(context)}
        }
    }
    companion object {
        private const val ACTION="space.nullvpn.app.WIDGET_TOGGLE"
        fun updateAll(c:Context){val m=AppWidgetManager.getInstance(c);render(c,m,m.getAppWidgetIds(ComponentName(c,NullWidget::class.java)))}
        private fun render(c:Context,m:AppWidgetManager,ids:IntArray){
            if(ids.isEmpty())return
            val t=Tunnel.state.value;val ru=Locale.getDefault().language=="ru"
            val status=when(t.phase){"on"->if(ru)"ПОДКЛЮЧЕНО" else "CONNECTED";"connecting"->if(ru)"ПОДКЛЮЧЕНИЕ" else "CONNECTING";"stopping"->if(ru)"ОТКЛЮЧЕНИЕ" else "STOPPING";else->if(ru)"НЕ ПОДКЛЮЧЕНО" else "OFFLINE"}
            val views=RemoteViews(c.packageName,R.layout.null_widget)
            views.setTextViewText(R.id.widget_status,status)
            views.setTextColor(R.id.widget_status,if(t.phase=="on")0xffff3030.toInt() else 0xffeeeeee.toInt())
            views.setTextViewText(R.id.widget_ping,t.latency?.let{"$it ms"}?:"—")
            val canStart=runCatching{VpnService.prepare(c)==null}.getOrDefault(false)
            views.setTextViewText(R.id.widget_action,when{t.phase in listOf("on","connecting")->if(ru)"Стоп" else "Stop";t.phase=="stopping"->"…";canStart->if(ru)"Старт" else "Start";else->if(ru)"Открыть" else "Open"})
            val open=PendingIntent.getActivity(c,32,Intent(c,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val action=if(t.phase in listOf("on","connecting") || (canStart && t.phase!="stopping"))PendingIntent.getBroadcast(c,33,Intent(c,NullWidget::class.java).setAction(ACTION),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)else open
            views.setOnClickPendingIntent(R.id.widget_root,open);views.setOnClickPendingIntent(R.id.widget_action,action)
            m.updateAppWidget(ids,views)
        }
    }
}
