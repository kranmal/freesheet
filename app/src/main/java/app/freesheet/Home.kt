package app.freesheet

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** What the screens and the morning job share. One for the whole app, so work in progress outlives the screen that asked for it. */
class Home private constructor(private val app: Context) {
    private val scope = CoroutineScope(SupervisorJob())
    val choices = ChoiceStore(app.filesDir.resolve("choices.json"), scope)
    val shelf = ShelfStore(app.filesDir.resolve("shelf.json"), scope)
    val news = NewsDesk(app.filesDir.resolve("desk.json"), choices.choices, scope)

    init {
        Pictures.keepOnDisk(app)
        scope.launch(Dispatchers.IO) {
            shelf.state.map { s -> s.saved.map { it.picture } to s.edition }.distinctUntilChanged().collect { keepPictures() }
        }
        scope.launch(Dispatchers.IO) {
            combine(news.desk, choices.state) { d, c -> d to c }.collectLatest { (d, _) ->
                delay(300)
                if (!d.loading && d.checked != null && StoriesWidget.isUsed(app)) drawWidget()
            }
        }
    }

    /** Keeps the pictures of saved stories, and on Wi-Fi those of the edition, for reading without a connection. */
    private suspend fun keepPictures() {
        val s = shelf.state.value
        val saved = s.saved.mapNotNull { it.picture }.toSet()
        val edition = s.edition?.stories.orEmpty().mapNotNull { it.picture }.toSet()
        val metered = app.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
        Pictures.keepOnly(saved + edition, if (metered) saved else saved + edition)
    }

    fun drawWidget(done: () -> Unit = {}) {
        scope.launch(Dispatchers.IO) {
            try {
                news.load()
                val d = news.desk.value
                StoriesWidget.draw(app, d.without(choices.state.value).page.take(3), d.checked)
            } finally {
                done()
            }
        }
    }

    /** Makes today's edition from the stories already here, if it is due and they are recent. */
    fun editionIfDue(): Boolean {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        if (!shelf.state.value.editionDue(now, zone)) return true
        val wanted = choices.choices.value
        val made = makeEdition(news.desk.value.without(wanted), wanted, shelf.state.value.edition, now, zone) ?: return false
        shelf.change { if (it.editionDue(now, zone)) it.copy(edition = made) else it }
        return true
    }

    /** Checks the feeds, then makes the edition. False if it should be tried again. */
    suspend fun collectEdition(): Boolean {
        if (!shelf.state.value.editionDue(System.currentTimeMillis(), ZoneId.systemDefault())) return true
        news.refresh(force = true).join()
        news.desk.first { !it.loading }
        if (!editionIfDue()) return false
        keepPictures()
        return true
    }

    companion object {
        private var one: Home? = null
        fun of(context: Context): Home = synchronized(this) { one ?: Home(context.applicationContext).also { one = it } }
    }
}

/** Collects the morning edition over Wi-Fi. Android picks the moment, at or after 07:00. */
class MorningJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = scope.launch {
            val done = runCatching { Home.of(this@MorningJob).collectEdition() }.getOrDefault(false)
            ensureActive()
            jobFinished(params, !done)
            // Only after finishing, as planning a job again stops the one that is running.
            if (done && Home.of(this@MorningJob).shelf.state.value.mornings) plan(this@MorningJob)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        private const val ID = 7
        private fun jobs(context: Context) = context.getSystemService(JobScheduler::class.java)

        fun planIfNeeded(context: Context) { if (jobs(context).getPendingJob(ID) == null) plan(context) }
        fun cancel(context: Context) = jobs(context).cancel(ID)

        private fun plan(context: Context) {
            jobs(context).schedule(
                JobInfo.Builder(ID, ComponentName(context, MorningJob::class.java))
                    .setMinimumLatency(untilMorning(System.currentTimeMillis(), ZoneId.systemDefault()))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                    .setPersisted(true)
                    .build(),
            )
        }
    }
}
