package com.github.tvbox.osc.mobile.bootstrap

import android.app.job.JobParameters
import android.app.job.JobService
import android.content.Context
import android.util.Log
import com.github.tvbox.osc.mobile.security.ReleaseIntegrity
import java.lang.reflect.InvocationTargetException
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The host remains startable when the optional UI plugin is unavailable. */
class WebDavBackupJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val running = mutableMapOf<JobParameters, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        if (ReleaseIntegrity.failure != null) return false
        running[params] = scope.launch {
            try {
                val retry = withContext(Dispatchers.IO) {
                    runBackup(params.extras.getString("generation").orEmpty())
                }
                jobFinished(params, retry)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Loading may fail while plugins are being updated. Do not expose account details.
                jobFinished(params, true)
            } catch (_: LinkageError) {
                jobFinished(params, true)
            } finally {
                running.remove(params)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params)?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun runBackup(generation: String): Boolean {
        val entry = backupEntry(applicationContext) ?: return false
        return suspendCoroutineUninterceptedOrReturn { continuation ->
            try {
                entry.getMethod("runScheduled", Context::class.java, String::class.java, Continuation::class.java)
                    .invoke(null, applicationContext, generation, continuation)
            } catch (failure: InvocationTargetException) {
                throw failure.targetException
            }
        }
    }

    companion object {
        private const val BACKUP_CLASS = "com.github.tvbox.osc.mobile.data.backup.WebDavAutoBackup"

        // Class.forName(literal) is rewritten to a hard DEX reference by R8 in release builds.
        private fun backupEntry(context: Context): Class<*>? = try {
            context.classLoader.loadClass(BACKUP_CLASS)
        } catch (_: ClassNotFoundException) {
            null // This UI predates scheduled backups; it has no work to reschedule or retry.
        }

        fun reschedule(context: Context) {
            try {
                val entry = backupEntry(context) ?: return
                entry.getMethod("reschedule", Context::class.java).invoke(null, context.applicationContext)
            } catch (_: Exception) {
                Log.w("WebDavBackup", "Unable to restore automatic backup schedule")
            } catch (_: LinkageError) {
                Log.w("WebDavBackup", "Automatic backup is unavailable until the UI plugin is ready")
            }
        }
    }
}
