package com.example.autodroid

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

object Foreground {
    @Volatile var pkg: String = ""
}

object Constraints {
    fun ok(m: Macro): Boolean = m.constraints.all { c ->
        when (c.type) {
            ConstraintType.TIME_RANGE -> {
                val cal = Calendar.getInstance()
                val now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
                if (c.fromMin <= c.toMin) now in c.fromMin..c.toMin
                else now >= c.fromMin || now <= c.toMin
            }
            ConstraintType.APP_FOREGROUND -> Foreground.pkg == c.text
        }
    }
}

object Triggers {
    fun appChanged(ctx: Context, pkg: String) {
        if (Runner.runningId != null) return
        Repo.macros
            .filter { m ->
                m.enabled && m.triggers.any { it.type == TriggerType.APP_LAUNCHED && it.text == pkg } &&
                    Constraints.ok(m)
            }
            .firstOrNull()
            ?.let { Runner.run(ctx, it, triggered = true) }
    }
}

object Scheduler {
    private fun pi(ctx: Context, macroId: String, idx: Int): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, "$macroId#$idx".hashCode(),
            Intent(ctx, AlarmReceiver::class.java).putExtra("id", macroId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun nextTime(h: Int, m: Int): Long {
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis <= System.currentTimeMillis() + 1000) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    fun cancelAll(ctx: Context, m: Macro) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (i in 0 until maxOf(10, m.triggers.size)) am.cancel(pi(ctx, m.id, i))
    }

    fun sync(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val show = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        Repo.macros.forEach { m ->
            cancelAll(ctx, m)
            if (!m.enabled) return@forEach
            m.triggers.forEachIndexed { i, t ->
                if (t.type == TriggerType.TIME_OF_DAY) {
                    am.setAlarmClock(
                        AlarmManager.AlarmClockInfo(nextTime(t.hour, t.minute), show),
                        pi(ctx, m.id, i)
                    )
                }
            }
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        val app = ctx.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                if (Repo.macros.isEmpty()) Repo.load(app)
                Scheduler.sync(app)                       // schedule tomorrow's run
                val m = Repo.find(id)
                if (m != null && m.enabled && Constraints.ok(m)) {
                    var tries = 0
                    while (AutomationService.instance == null && tries < 20) { delay(250); tries++ }
                    Runner.run(app, m, triggered = true)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Scheduler.sync(ctx.applicationContext)
    }
}
