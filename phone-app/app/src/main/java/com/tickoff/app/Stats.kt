package com.tickoff.app

import java.util.Calendar
import java.util.Date

/**
 * 0.4.76 统计页的计算层：纯函数，不碰 UI，方便单独核对。
 *
 * 口径说明：
 * - 日历按聚合口径，只算 enabled 的习惯；
 * - 单习惯口径忽略 enabled，因为开关只是当前状态，历史记录仍然有效；
 * - 所有「应做」都按当前重复规则（days）和 createdAt 判断，
 *   用户改过重复日 / 时段后，历史的天数会跟着变，这是已知取舍。
 */
object Stats {

    const val STATE_FULL = 0
    const val STATE_PARTIAL = 1
    const val STATE_MISSED = 2
    const val STATE_REST = 3
    const val STATE_FUTURE = 4

    data class DayCell(val state: Int, val ratio: Float)
    data class DayEntry(val habit: Habit, val done: Int, val total: Int, val state: Int)

    private const val MAX_LOOKBACK = 366

    private fun createdAtKey(habit: Habit): String =
        HabitStore.dateKey(Date(habit.createdAt))

    /** 这天是否需要做（不看 enabled）。 */
    fun isScheduled(habit: Habit, date: Date): Boolean {
        if (habit.createdAt > 0 && createdAtKey(habit) > HabitStore.dateKey(date)) return false
        return habit.days.contains(HabitStore.dayIndex(date))
    }

    /** 聚合口径：这天是否算进「应做」。 */
    fun isDueAggregate(habit: Habit, date: Date): Boolean =
        habit.enabled && isScheduled(habit, date)

    /** 单习惯某天状态。 */
    fun habitState(habit: Habit, date: Date): Int {
        if (!isScheduled(habit, date)) return STATE_REST
        val key = HabitStore.dateKey(date)
        if (habit.history.contains(key)) return STATE_FULL
        val slots = slotsOn(habit, date)
        if (slots.isEmpty()) return STATE_REST
        val doneIds = HabitStore.doneSlotIdsOn(habit, date)
        val done = slots.count { doneIds.contains(it.id) }
        return if (done > 0) STATE_PARTIAL else STATE_MISSED
    }

    private fun slotsOn(habit: Habit, date: Date): List<ReminderSlot> =
        HabitStore.slotsForDay(habit, HabitStore.dayIndex(date))

    private fun ratioOn(habit: Habit, date: Date): Float {
        val slots = slotsOn(habit, date)
        if (slots.isEmpty()) return 0f
        val doneIds = HabitStore.doneSlotIdsOn(habit, date)
        val done = slots.count { doneIds.contains(it.id) }
        return (done.toFloat() / slots.size).coerceIn(0f, 1f)
    }

    /** 单习惯某天的显示比例：整天完成固定为 1，部分完成按已做时段算。 */
    fun displayRatio(habit: Habit, date: Date): Float {
        if (!isScheduled(habit, date)) return 0f
        if (habit.history.contains(HabitStore.dateKey(date))) return 1f
        return ratioOn(habit, date)
    }

    /** 日历某一天的状态（聚合）。 */
    fun dayCell(habits: List<Habit>, date: Date, todayKey: String): DayCell {
        if (HabitStore.dateKey(date) > todayKey) return DayCell(STATE_FUTURE, 0f)
        val due = habits.filter { isDueAggregate(it, date) }
        if (due.isEmpty()) return DayCell(STATE_REST, 0f)

        var full = 0
        var partial = 0
        var ratioSum = 0f
        for (habit in due) {
            when (habitState(habit, date)) {
                STATE_FULL -> {
                    full++
                    ratioSum += 1f
                }
                STATE_PARTIAL -> {
                    partial++
                    ratioSum += ratioOn(habit, date)
                }
            }
        }
        return when {
            full == due.size -> DayCell(STATE_FULL, 1f)
            full > 0 || partial > 0 ->
                DayCell(STATE_PARTIAL, (ratioSum / due.size).coerceIn(0f, 1f))
            else -> DayCell(STATE_MISSED, 0f)
        }
    }

    /** 某天应做的习惯和各自完成情况。 */
    fun dayEntries(habits: List<Habit>, date: Date): List<DayEntry> {
        return habits.filter { isDueAggregate(it, date) }.map { habit ->
            val slots = slotsOn(habit, date)
            val state = habitState(habit, date)
            val doneIds = HabitStore.doneSlotIdsOn(habit, date)
            val done = slots.count { doneIds.contains(it.id) }
            DayEntry(
                habit = habit,
                done = if (state == STATE_FULL) slots.size else done,
                total = slots.size,
                state = state
            )
        }
    }

    /**
     * 0.4.83 习惯统计页：单习惯当前连续，只在「应做日」计数，
     * 不提醒的日子跳过不打断，今天还没做完不算失败。
     */
    fun currentStreak(habit: Habit, today: Date): Int {
        val floorKey = if (habit.createdAt > 0) createdAtKey(habit) else ""
        val todayKey = HabitStore.dateKey(today)
        val cal = startOfDay(today)
        var count = 0
        for (i in 0 until MAX_LOOKBACK) {
            val key = HabitStore.dateKey(cal.time)
            if (floorKey.isNotEmpty() && key < floorKey) break
            if (isScheduled(habit, cal.time)) {
                if (habit.history.contains(key)) {
                    count++
                } else if (key != todayKey) {
                    break
                }
            }
            if (floorKey.isNotEmpty() && key <= floorKey) break
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        return count
    }

    /** 0.4.83：单习惯历史最长连续（按应做日），与旧 streak 取大值兜住 365 天截断前的记录。 */
    fun longestStreak(habit: Habit, today: Date): Int {
        val floorKey = if (habit.createdAt > 0) createdAtKey(habit) else ""
        val cal = startOfDay(today)
        var best = 0
        var run = 0
        for (i in 0 until MAX_LOOKBACK) {
            val key = HabitStore.dateKey(cal.time)
            if (floorKey.isNotEmpty() && key < floorKey) break
            if (isScheduled(habit, cal.time)) {
                if (habit.history.contains(key)) {
                    run++
                    if (run > best) best = run
                } else {
                    run = 0
                }
            }
            if (floorKey.isNotEmpty() && key <= floorKey) break
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        return maxOf(best, habit.streak)
    }

    private fun startOfDay(date: Date): Calendar =
        Calendar.getInstance().apply {
            time = date
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
}
