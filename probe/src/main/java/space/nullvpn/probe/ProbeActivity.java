package space.nullvpn.probe;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.WindowInsets;
import android.widget.*;
import java.io.*;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;

public final class ProbeActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile HttpsURLConnection request;
    private volatile boolean cancelled;
    private Future<?> job;
    private TextView result,network;
    private Button ip,speed,cancel,baseline;
    private EditText token;
    private volatile String measurementToken="";
    private ConnectivityManager cm;
    private String before="";
    private boolean ru;
    private String tr(String a,String b){return ru?a:b;}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable bg(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private TextView text(String value,int sp,int color){TextView v=new TextView(this);v.setText(value);v.setTextColor(color);v.setTextSize(sp);v.setPadding(0,dp(8),0,dp(8));return v;}
    private Button button(LinearLayout layout,String label,Runnable action){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextColor(Color.WHITE);b.setBackground(bg(0xff303030,22));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(54));lp.topMargin=dp(10);layout.addView(b,lp);b.setOnClickListener(v->action.run());return b;}
    @Override public void onCreate(Bundle saved){super.onCreate(saved);ru=Locale.getDefault().getLanguage().equals("ru");cm=getSystemService(ConnectivityManager.class);before=getPreferences(MODE_PRIVATE).getString("baseline","");
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);getWindow().setStatusBarColor(0xff090909);getWindow().setNavigationBarColor(0xff090909);
        ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(0xff090909);LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);layout.setPadding(dp(22),dp(26),dp(22),dp(26));scroll.addView(layout);setContentView(scroll);
        layout.setOnApplyWindowInsetsListener((v,insets)->{if(android.os.Build.VERSION.SDK_INT>=30){android.graphics.Insets a=insets.getInsets(WindowInsets.Type.systemBars());v.setPadding(dp(22),a.top+dp(12),dp(22),a.bottom+dp(12));}return insets;});
        TextView title=text("NULL / PROBE",30,Color.WHITE);title.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);layout.addView(title);
        network=text("",16,0xffff3030);layout.addView(network);
        layout.addView(text(tr("Измерения выполняются отдельным приложением через системную сеть Android. Для VPN-теста оно должно быть включено в туннель. IP передается ipify, тест скорости — Cloudflare. Для встроенного Speedtest нужен токен Cloudflare Network Quality. До 7 МБ за тест.","Measurements use the Android system network from a separate app. Include it in the VPN. IP requests go to ipify and speed requests to Cloudflare. Native Speedtest requires a Cloudflare Network Quality token. Up to 7 MB per run."),14,0xffbbbbbb));
        baseline=button(layout,tr("Сохранить IP без VPN","Record IP without VPN"),()->start(0));ip=button(layout,"IP Check",()->start(1));token=new EditText(this);token.setHint("Cloudflare measurement token");token.setSingleLine(true);token.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);token.setSaveEnabled(false);layout.addView(token);speed=button(layout,"Speedtest",()->start(2));button(layout,tr("Speedtest в браузере","Browser Speedtest"),()->{try{startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("https://speed.cloudflare.com/")));}catch(android.content.ActivityNotFoundException e){result.setText(tr("Нет браузера","No browser installed"));}});cancel=button(layout,tr("Отмена","Cancel"),this::cancelTest);cancel.setEnabled(false);
        result=text(tr("Результаты появятся после проверки.","Run a test to see results."),17,Color.WHITE);result.setPadding(dp(16),dp(14),dp(16),dp(14));result.setBackground(bg(0xff1c1c1c,22));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(18);layout.addView(result,lp);
        button(layout,tr("Удалить сохранённый IP","Clear saved IP"),()->{before="";getPreferences(MODE_PRIVATE).edit().remove("baseline").apply();result.setText(tr("IP удалён","IP cleared"));});button(layout,tr("Назад","Back"),this::finish);updateNetwork();
    }
    @Override protected void onResume(){super.onResume();if(network!=null)updateNetwork();}
    private boolean vpn(Network n){NetworkCapabilities c=n==null?null:cm.getNetworkCapabilities(n);return c!=null&&c.hasTransport(NetworkCapabilities.TRANSPORT_VPN);}
    private void updateNetwork(){Network n=cm.getActiveNetwork();network.setText(n==null?tr("НЕТ СЕТИ","NO NETWORK"):vpn(n)?tr("СЕТЬ: VPN","NETWORK: VPN"):tr("СЕТЬ: НАПРЯМУЮ","NETWORK: DIRECT"));}
    private void busy(boolean b){baseline.setEnabled(!b);ip.setEnabled(!b);speed.setEnabled(!b);cancel.setEnabled(b);token.setEnabled(!b);}
    private void guard(Network n,boolean expected)throws IOException{if(cancelled||Thread.currentThread().isInterrupted())throw new IOException("cancel");if(!n.equals(cm.getActiveNetwork())||vpn(n)!=expected)throw new IOException("network changed");}
    private HttpsURLConnection open(Network n,String endpoint,boolean expected)throws IOException{guard(n,expected);HttpsURLConnection c=(HttpsURLConnection)n.openConnection(new URL(endpoint));request=c;c.setConnectTimeout(12000);c.setReadTimeout(12000);c.setInstanceFollowRedirects(false);c.setUseCaches(false);if(endpoint.startsWith("https://speed.cloudflare.com/"))c.setRequestProperty("Authorization","Bearer "+measurementToken);return c;}
    private String ip(Network n,boolean v)throws IOException{HttpsURLConnection c=open(n,"https://api64.ipify.org/",v);try{if(c.getResponseCode()!=200)throw new IOException("HTTP");ByteArrayOutputStream o=new ByteArrayOutputStream();try(InputStream in=c.getInputStream()){byte[] b=new byte[128];int k;while((k=in.read(b))!=-1){guard(n,v);if(o.size()+k>256)throw new IOException("size");o.write(b,0,k);}}String x=o.toString("UTF-8").trim();if(!x.matches("[0-9a-fA-F:.]{3,64}")||(!x.contains(".")&&!x.contains(":")))throw new IOException("IP");guard(n,v);return x;}finally{c.disconnect();request=null;}}
    private double download(Network n,boolean v)throws IOException{final int limit=5000000;HttpsURLConnection c=open(n,"https://speed.cloudflare.com/__down?bytes="+limit,v);long start=SystemClock.elapsedRealtime();try{if(c.getResponseCode()!=200)throw new IOException("HTTP");long total=0;try(InputStream in=c.getInputStream()){byte[] b=new byte[32768];int k;while((k=in.read(b))!=-1){guard(n,v);total+=k;if(total>limit||SystemClock.elapsedRealtime()-start>45000)throw new IOException("limit");}}if(total!=limit)throw new IOException("incomplete");guard(n,v);return total*8.0/Math.max(1,SystemClock.elapsedRealtime()-start)/1000.0;}finally{c.disconnect();request=null;}}
    private double upload(Network n,boolean v)throws IOException{final int limit=2000000;HttpsURLConnection c=open(n,"https://speed.cloudflare.com/__up?bytes="+limit,v);c.setRequestMethod("POST");c.setDoOutput(true);c.setFixedLengthStreamingMode(limit);c.setRequestProperty("Content-Type","application/octet-stream");byte[] b=new byte[32768];new java.security.SecureRandom().nextBytes(b);long start=SystemClock.elapsedRealtime();try{try(OutputStream out=c.getOutputStream()){for(int i=0;i<limit;){guard(n,v);int k=Math.min(b.length,limit-i);out.write(b,0,k);i+=k;if(SystemClock.elapsedRealtime()-start>45000)throw new IOException("limit");}}int status=c.getResponseCode();if(status<200||status>=300)throw new IOException("HTTP");guard(n,v);return limit*8.0/Math.max(1,SystemClock.elapsedRealtime()-start)/1000.0;}finally{c.disconnect();request=null;}}
    private void start(int kind){if(job!=null&&!job.isDone())return;Network n=cm.getActiveNetwork();boolean v=vpn(n);if(n==null||(kind==0&&v)||(kind!=0&&!v)){result.setText(kind==0?tr("Отключите VPN для базового измерения.","Disconnect VPN for baseline."):tr("VPN не является активной сетью NULL Probe. Проверьте раздельное туннелирование.","VPN is not NULL Probe's active network. Check split tunneling."));return;}
        if(kind==2){measurementToken=token.getText().toString().trim();if(measurementToken.isEmpty()||measurementToken.length()>8192||measurementToken.contains("\n")||measurementToken.contains("\r")){result.setText(tr("Введите токен или откройте Speedtest в браузере.","Enter a token or open browser Speedtest."));measurementToken="";return;}}cancelled=false;busy(true);result.setText(tr("Измерение…","Measuring…"));job=worker.submit(()->{String output;try{if(kind==0){String x=ip(n,false);before=x;getPreferences(MODE_PRIVATE).edit().putString("baseline",x).apply();output=tr("IP без VPN: ","Direct IP: ")+x;}else if(kind==1){String x=ip(n,true);String old=before;output="IP: "+x+"\n"+(old.isEmpty()?tr("Базовый IP не сохранён.","No baseline recorded."):x.equals(old)?tr("IP совпадает с базовым. Проверьте маршрут.","IP matches baseline. Investigate routing."):tr("IP отличается от базового. Это не доказательство отсутствия утечек.","IP differs from baseline. This does not prove absence of leaks."));}else{double d=download(n,true);try{double u=upload(n,true);output=String.format(Locale.US,"DOWNLOAD: %.2f Mbps\nUPLOAD: %.2f Mbps",d,u);}catch(IOException e){guard(n,true);output=String.format(Locale.US,"DOWNLOAD: %.2f Mbps\nUPLOAD: %s",d,tr("не измерено","not measured"));}output+="\n"+tr("Оценка на небольших передачах, включая установление соединения.","Small-transfer estimate including connection setup.");}guard(n,v);}catch(Exception e){output=cancelled?tr("Отменено","Cancelled"):tr("Проверка не завершена. Проверьте сеть, туннель или доступность сервиса.","Test incomplete. Check network, tunnel or endpoint availability.");}measurementToken="";final String shown=output;runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()){result.setText(shown);busy(false);updateNetwork();}});});}
    private void cancelTest(){cancelled=true;HttpsURLConnection c=request;if(c!=null)new Thread(c::disconnect).start();result.setText(tr("Отмена…","Cancelling…"));}
    @Override protected void onDestroy(){cancelTest();worker.shutdownNow();super.onDestroy();}
}
