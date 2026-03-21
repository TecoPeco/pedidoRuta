package com.tecopeco.pedidoruta.data.repositories

import com.tecopeco.pedidoruta.data.db.OrdersDao
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

class OrdersRepository(
    private val dao: OrdersDao,
    private val tz: TimeZone = TimeZone.getDefault()
) {

    private fun dayRange(nowMs: Long): Pair<Long, Long> {
        val c = GregorianCalendar(tz).apply { timeInMillis = nowMs }
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        val from = c.timeInMillis
        val to = from + 24L * 60L * 60L * 1000L
        return from to to
    }

    private fun weekRange(nowMs: Long): Pair<Long, Long> {
        val c = GregorianCalendar(tz).apply { timeInMillis = nowMs }
        c.firstDayOfWeek = Calendar.MONDAY
        c.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        val from = c.timeInMillis
        val to = from + 7L * 24L * 60L * 60L * 1000L
        return from to to
    }

    private fun monthRange(nowMs: Long): Pair<Long, Long> {
        val c = GregorianCalendar(tz).apply { timeInMillis = nowMs }
        c.set(Calendar.DAY_OF_MONTH, 1)
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        val from = c.timeInMillis

        val c2 = GregorianCalendar(tz).apply { timeInMillis = from }
        c2.add(Calendar.MONTH, 1)
        val to = c2.timeInMillis
        return from to to
    }

    private fun yearRange(nowMs: Long): Pair<Long, Long> {
        val c = GregorianCalendar(tz).apply { timeInMillis = nowMs }
        c.set(Calendar.DAY_OF_YEAR, 1)
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        val from = c.timeInMillis

        val c2 = GregorianCalendar(tz).apply { timeInMillis = from }
        c2.add(Calendar.YEAR, 1)
        val to = c2.timeInMillis
        return from to to
    }

    suspend fun statsDay(ini: String, nowMs: Long = System.currentTimeMillis()): RangeStats {
        val (from, to) = dayRange(nowMs)
        val r = dao.amountStats(ini, from, to)
        return RangeStats(r.cents, r.orders, r.unpricedLines)
    }

    suspend fun statsWeek(ini: String, nowMs: Long = System.currentTimeMillis()): RangeStats {
        val (from, to) = weekRange(nowMs)
        val r = dao.amountStats(ini, from, to)
        return RangeStats(r.cents, r.orders, r.unpricedLines)
    }

    suspend fun statsMonth(ini: String, nowMs: Long = System.currentTimeMillis()): RangeStats {
        val (from, to) = monthRange(nowMs)
        val r = dao.amountStats(ini, from, to)
        return RangeStats(r.cents, r.orders, r.unpricedLines)
    }

    suspend fun statsYear(ini: String, nowMs: Long = System.currentTimeMillis()): RangeStats {
        val (from, to) = yearRange(nowMs)
        val r = dao.amountStats(ini, from, to)
        return RangeStats(r.cents, r.orders, r.unpricedLines)
    }
}