package space.nullvpn.app
import android.content.Context
import androidx.work.*
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
class RefreshWorker(c:Context,p:WorkerParameters):CoroutineWorker(c,p){override suspend fun doWork():ListenableWorker.Result {val r=Repo.get(applicationContext); var failure=false; for(s in r.dao.subscriptions().first().filter { it.enabled }) {try {r.refresh(s)}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){failure=true}}; return if(failure) ListenableWorker.Result.retry() else ListenableWorker.Result.success() }}
fun scheduleRefresh(c:Context,h:Int){val w=WorkManager.getInstance(c); if(h==0)w.cancelUniqueWork("subscription-refresh") else w.enqueueUniquePeriodicWork("subscription-refresh",ExistingPeriodicWorkPolicy.UPDATE,PeriodicWorkRequestBuilder<RefreshWorker>(h.toLong(),TimeUnit.HOURS).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())}
