package com.tickoff.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 手机端是习惯的唯一配置来源。手环端只接收这份列表并负责提醒。
 * days: 0=周一 ... 6=周日，和手环端 store.js 保持一致。
 * dayReminders: 每个勾选日独立的时间列表，列表长度就是当天需要完成的次数。
 * doneSlots: "yyyy-MM-dd#slotId"，记录具体完成了哪一天的哪个时段。
 * lastDoneDate/history/streak/totalDone 只在当天所有时段都完成后才更新。
 */
data class ReminderSlot(
    val id: String,
    val hour: Int,
    val minute: Int
)

data class Habit(
    val id: String,
    val name: String,
    val hour: Int,
    val minute: Int,
    val days: List<Int>,
    val enabled: Boolean,
    val dayReminders: Map<Int, List<ReminderSlot>> = emptyMap(),
    val doneSlots: List<String> = emptyList(),
    val skippedSlots: List<String> = emptyList(),
    val lastDoneDate: String = "",
    val streak: Int = 0,
    val history: List<String> = emptyList(),
    val totalDone: Int = 0,
    // 0.4.76：统计页需要知道习惯从哪天开始生效，否则创建之前的日子
    // 会被算成「漏做」。旧数据在 load() 里一次性推断并写回。
    val createdAt: Long = 0L
)

object HabitStore {

    private const val PREFS = "tickoff"
    private const val KEY = "habits"
    private const val DONE_SLOT_DAYS = 14
    // 0.4.76：本地整日完成历史保留 365 天，供统计页回看一年。
    // 下发给手环的 history 仍然只带最近 60 天（BAND_HISTORY_DAYS），
    // 所以这次调整不会增加手环配置体积。
    private const val HISTORY_DAYS = 365
    // 0.4.54：下发给手环的 history 只带最近 60 天。手环自己会把收到的
    // history 和本地缓存合并（上限 90 天），所以不会丢手环已有的记录；
    // 手机本地从 0.4.76 起保留 365 天。配置体积的大头就是它和 doneSlots。
    private const val BAND_HISTORY_DAYS = 60

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): MutableList<Habit> {
        val raw = prefs(context).getString(KEY, "[]") ?: "[]"
        val list = mutableListOf<Habit>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                list.add(fromJson(arr.getJSONObject(i)))
            }
        } catch (e: Exception) {
            // Corrupt storage: start clean rather than crash.
        }
        // 0.4.76：一次性补齐 createdAt。只在首次（旧数据全部为 0）时写回，
        // save() 不会回调 load()，不存在递归。
        // 0.5.05：旧的每习惯「稍后提醒间隔」字段彻底废弃，读到旧 JSON
        // 后顺手写回一次，把存储里的旧值清掉。
        var migrated = raw.contains("\"snoozeMinutes\"")
        for (i in list.indices) {
            if (list[i].createdAt <= 0L) {
                list[i] = list[i].copy(createdAt = inferCreatedAt(list[i]))
                migrated = true
            }
        }
        if (migrated) save(context, list)
        return list
    }

    /**
     * 旧数据没有 createdAt 时按可信度依次推断：
     * 1. id 里的毫秒时间戳（新习惯是 h_<millis>，部分旧习惯是纯 millis）；
     * 2. 最早一条整日完成记录（history 升序）；
     * 3. 兜底用现在，保证不会把创建前很久的日子算成漏做。
     */
    private fun inferCreatedAt(habit: Habit): Long {
        val raw = if (habit.id.startsWith("h_")) habit.id.substring(2) else habit.id
        val millis = raw.toLongOrNull()
        if (millis != null && millis in 1_000_000_000_000L..9_999_999_999_999L) {
            return millis
        }
        val first = habit.history.firstOrNull()
        if (!first.isNullOrBlank()) {
            parseDateKey(first)?.let { return it.time }
        }
        return System.currentTimeMillis()
    }

    fun save(context: Context, habits: List<Habit>) {
        val arr = JSONArray()
        for (h in habits) arr.put(toJson(h))
        prefs(context).edit().putString(KEY, arr.toString()).apply()
    }

    fun upsert(context: Context, habit: Habit) {
        val habits = load(context)
        val index = habits.indexOfFirst { it.id == habit.id }
        if (index >= 0) habits[index] = habit else habits.add(habit)
        save(context, habits)
    }

    fun delete(context: Context, id: String) {
        val habits = load(context).filter { it.id != id }
        save(context, habits)
    }

    fun get(context: Context, id: String): Habit? =
        load(context).firstOrNull { it.id == id }

    /** 今天所有时段都完成才算完成。 */
    fun isDoneToday(context: Context, habit: Habit): Boolean =
        isDoneOn(habit, Date())

    fun isDoneOn(habit: Habit, date: Date): Boolean {
        val slots = slotsForDate(habit, date)
        if (slots.isEmpty()) return false
        return slots.all { isSlotDone(habit, date, it.id) }
    }

    fun isSlotDone(habit: Habit, date: Date, slotId: String): Boolean {
        val key = dateKey(date)
        if (habit.doneSlots.contains("$key#$slotId")) return true
        // 旧版本只有整天完成状态。今天没有任何 doneSlots 时，把
        // lastDoneDate == 今天视为所有时段都已完成，兼容升级前数据。
        val hasTodaySlots = habit.doneSlots.any { it.startsWith("$key#") }
        return habit.lastDoneDate == key && !hasTodaySlots
    }

    fun isSlotSkipped(habit: Habit, date: Date, slotId: String): Boolean {
        return habit.skippedSlots.contains("${dateKey(date)}#$slotId")
    }

    fun doneSlotIdsOn(habit: Habit, date: Date): Set<String> {
        val key = dateKey(date)
        return habit.doneSlots
            .filter { it.startsWith("$key#") }
            .map { it.substringAfter('#') }
            .toSet()
    }

    /** 返回 (已完成时段数, 当天总时段数)。 */
    fun progressOn(habit: Habit, date: Date): Pair<Int, Int> {
        val slots = slotsForDate(habit, date)
        if (slots.isEmpty()) return 0 to 0
        return slots.count { isSlotDone(habit, date, it.id) } to slots.size
    }

    fun progressToday(habit: Habit): Pair<Int, Int> =
        progressOn(habit, Date())

    fun nextIncompleteSlotToday(habit: Habit, date: Date = Date()): ReminderSlot? =
        slotsForDate(habit, date).firstOrNull {
            !isSlotDone(habit, date, it.id) && !isSlotSkipped(habit, date, it.id)
        }

    private data class TimeKey(
        val habit: Habit,
        val minutes: Int,
        val index: Int
    )

    /**
     * 手机列表的展示顺序：按今天最早提醒时间升序，不区分今天是否提醒。
     * 手环习惯库从 0.4.188 起会把「今天不提醒」的习惯整段排到最后，
     * 两端顺序可能不同。只影响展示，不改变提醒/闹钟的触发时间。
     */
    fun sortedByTime(habits: List<Habit>, date: Date = Date()): List<Habit> {
        val day = dayIndex(date)
        return habits.mapIndexed { index, habit ->
            val first = slotsForDay(habit, day).firstOrNull()
            TimeKey(
                habit = habit,
                minutes = first?.let { it.hour * 60 + it.minute } ?: 0,
                index = index
            )
        }.sortedWith(
            compareBy({ it.minutes }, { it.index })
        ).map { it.habit }
    }

    /**
     * 完成某个时段。slotId 为空表示旧手环/旧数据没带时段信息，
     * 按“完成当天所有时段”处理，保持升级期间不重复提醒。
     */
    fun markSlotDone(
        context: Context,
        id: String,
        slotId: String,
        dateText: String = dateKey(Date())
    ): Habit? {
        val habits = load(context)
        val index = habits.indexOfFirst { it.id == id }
        if (index < 0) return null
        val habit = habits[index]
        val targetDate = parseDateKey(dateText) ?: Date()
        val targetKey = dateKey(targetDate)
        val day = dayIndex(targetDate)
        if (!habit.days.contains(day)) return habit

        val slots = slotsForDay(habit, day)
        if (slots.isEmpty()) return habit
        if (isDoneOn(habit, targetDate)) return habit

        val known = slots.firstOrNull { it.id == slotId }
        if (slotId.isNotBlank() && known == null) {
            // 时段已经被编辑掉：延迟补发的旧事件不能去完成新的时段。
            return habit
        }

        val doneIds = doneSlotIdsOn(habit, targetDate).toMutableSet()
        if (slotId.isBlank()) {
            for (slot in slots) doneIds.add(slot.id)
        } else {
            doneIds.add(slotId)
        }
        val allDone = slots.all { doneIds.contains(it.id) }

        val doneSlots = (habit.doneSlots + doneIds.map { "$targetKey#$it" })
            .distinct()
            .let { pruneDoneSlots(it) }

        var history = habit.history
        var streak = habit.streak
        var totalDone = habit.totalDone
        // lastDoneDate 只表示“整天完成”。部分完成只写 doneSlots，
        // 否则旧逻辑的 lastDoneDate==今天 会把其他时段也当成已完成。
        var lastDoneDate = habit.lastDoneDate
        if (allDone) {
            lastDoneDate = maxOf(lastDoneDate, targetKey)
            if (!history.contains(targetKey)) {
                history = (history + targetKey)
                    .distinct()
                    .sorted()
                    .takeLast(HISTORY_DAYS)
                streak = maxOf(streak, streakEndingAt(history, targetKey))
                totalDone += 1
            }
        }

        val updated = habit.copy(
            doneSlots = doneSlots,
            lastDoneDate = lastDoneDate,
            streak = streak,
            history = history,
            totalDone = totalDone
        )
        habits[index] = updated
        save(context, habits)
        return updated
    }

    /**
     * 0.4.97：跳过某个时段（今天不再提醒，不记完成）。
     * slotId 为空时跳过当天所有未完成时段，兼容旧数据。
     */
    fun markSlotSkipped(
        context: Context,
        id: String,
        slotId: String,
        dateText: String = dateKey(Date())
    ): Habit? {
        val habits = load(context)
        val index = habits.indexOfFirst { it.id == id }
        if (index < 0) return null
        val habit = habits[index]
        val targetDate = parseDateKey(dateText) ?: Date()
        val targetKey = dateKey(targetDate)
        val day = dayIndex(targetDate)
        if (!habit.days.contains(day)) return habit
        val slots = slotsForDay(habit, day)
        if (slots.isEmpty()) return habit
        val known = slots.firstOrNull { it.id == slotId }
        if (slotId.isNotBlank() && known == null) return habit
        val skippedIds = habit.skippedSlots
            .filter { it.startsWith("$targetKey#") }
            .map { it.substringAfter('#') }
            .toMutableSet()
        if (slotId.isBlank()) {
            for (slot in slots) skippedIds.add(slot.id)
        } else {
            skippedIds.add(slotId)
        }
        val otherDays = habit.skippedSlots.filter { !it.startsWith("$targetKey#") }
        val skippedSlots = (otherDays + skippedIds.map { "$targetKey#$it" })
            .distinct()
            .let { pruneDoneSlots(it) }
        val updated = habit.copy(skippedSlots = skippedSlots)
        habits[index] = updated
        save(context, habits)
        return updated
    }

    /** 旧接口：完成当天所有时段。 */
    fun markDone(context: Context, id: String) {
        markSlotDone(context, id, "")
    }

    private fun pruneDoneSlots(slots: List<String>): List<String> {
        val cutoff = dateKey(Date(System.currentTimeMillis() - DONE_SLOT_DAYS * 24L * 60 * 60 * 1000))
        return slots
            .filter { it.substringBefore('#') >= cutoff }
            .distinct()
            .takeLast(800)
    }

    private fun streakEndingAt(history: List<String>, endDate: String): Int {
        val set = history.toHashSet()
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance()
        try {
            cal.time = format.parse(endDate) ?: return 0
        } catch (e: Exception) {
            return 0
        }
        var count = 0
        while (set.contains(format.format(cal.time))) {
            count += 1
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        return count
    }

    fun toJson(habit: Habit): JSONObject = JSONObject().apply {
        put("id", habit.id)
        put("name", habit.name)
        val firstDay = habit.days.sorted().firstOrNull()
        val firstSlot = firstDay?.let { slotsForDay(habit, it).firstOrNull() }
        put("hour", firstSlot?.hour ?: habit.hour)
        put("minute", firstSlot?.minute ?: habit.minute)
        put("days", JSONArray(habit.days))
        put("enabled", habit.enabled)
        // 新字段：每个勾选日独立的时间列表。
        put("dayReminders", JSONObject().apply {
            for (day in habit.days.sorted()) {
                val arr = JSONArray()
                for (slot in slotsForDay(habit, day)) {
                    arr.put(JSONObject().apply {
                        put("id", slot.id)
                        put("hour", slot.hour)
                        put("minute", slot.minute)
                    })
                }
                put(day.toString(), arr)
            }
        })
        // 旧字段：每天第一个时段。旧手环仍能读到并提醒。
        put("dayTimes", JSONObject().apply {
            for (day in habit.days.sorted()) {
                val slot = slotsForDay(habit, day).firstOrNull() ?: continue
                put(day.toString(), JSONObject().apply {
                    put("hour", slot.hour)
                    put("minute", slot.minute)
                })
            }
        })
        put("doneSlots", JSONArray(habit.doneSlots))
        put("skippedSlots", JSONArray(habit.skippedSlots))
        put("lastDoneDate", habit.lastDoneDate)
        put("streak", habit.streak)
        put("history", JSONArray(habit.history))
        put("totalDone", habit.totalDone)
        put("createdAt", habit.createdAt)
    }

    /**
     * 0.4.54：专供下发给手环的配置。手环只看到「今天」的分时段完成状态，
     * 历史完成记录只保留最近 60 天；旧版兼容字段 dayTimes 不再下发
     * （手环 0.4.x 始终带 dayReminders，slotForDay 优先用它）。
     *
     * 手环在 saveHabits 里会把收到的 doneSlots / history 与自己的本地
     * 缓存合并，所以这里瘦身不会抹掉手环已经存下的记录；手机本地数据
     * 也完全不动。
     */
    fun toBandJson(habit: Habit, todayKey: String): JSONObject = toJson(habit).apply {
        put(
            "doneSlots",
            JSONArray(habit.doneSlots.filter { it.startsWith("$todayKey#") })
        )
        put(
            "skippedSlots",
            JSONArray(habit.skippedSlots.filter { it.startsWith("$todayKey#") })
        )
        remove("dayTimes")
        // createdAt 只给手机统计用，不占手环配置体积。
        remove("createdAt")
        put("history", JSONArray(habit.history.takeLast(BAND_HISTORY_DAYS)))
    }

    private fun fromJson(obj: JSONObject): Habit {
        val days = mutableListOf<Int>()
        val daysArray = obj.optJSONArray("days")
        if (daysArray != null) {
            for (i in 0 until daysArray.length()) days.add(daysArray.optInt(i))
        }
        if (days.isEmpty()) days.addAll(listOf(0, 1, 2, 3, 4, 5, 6))
        val sortedDays = days.distinct().filter { it in 0..6 }.sorted()
        if (sortedDays.isEmpty()) {
            return Habit(
                id = obj.optString("id", "h_" + System.currentTimeMillis()),
                name = obj.optString("name", "未命名"),
                hour = 8,
                minute = 0,
                days = listOf(0, 1, 2, 3, 4, 5, 6),
                enabled = obj.optBoolean("enabled", true),
                createdAt = obj.optLong("createdAt", 0L)
            )
        }

        val legacyHour = obj.optInt("hour", 8).coerceIn(0, 23)
        val legacyMinute = obj.optInt("minute", 0).coerceIn(0, 59)
        val dayTimesObj = obj.optJSONObject("dayTimes")
        val dayRemindersObj = obj.optJSONObject("dayReminders")
        val dayReminders = mutableMapOf<Int, List<ReminderSlot>>()

        for (day in sortedDays) {
            val parsed = mutableListOf<ReminderSlot>()
            val arr = dayRemindersObj?.optJSONArray(day.toString())
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val hour = item.optInt("hour", -1)
                    val minute = item.optInt("minute", -1)
                    if (hour !in 0..23 || minute !in 0..59) continue
                    var slotId = item.optString("id", "").trim()
                    if (slotId.isEmpty()) slotId = legacySlotId(day, hour, minute, i)
                    if (parsed.any { it.id == slotId }) slotId = "${slotId}_$i"
                    parsed.add(ReminderSlot(slotId, hour, minute))
                }
            }
            if (parsed.isNotEmpty()) {
                dayReminders[day] = parsed.sortedWith(
                    compareBy({ it.hour * 60 + it.minute }, { it.id })
                )
                continue
            }
            // 旧数据迁移：dayTimes 优先，否则用统一时间；每个勾选日一个时段。
            val legacyTime = dayTimesObj?.optJSONObject(day.toString())
            val hour = legacyTime?.optInt("hour", legacyHour)?.coerceIn(0, 23) ?: legacyHour
            val minute = legacyTime?.optInt("minute", legacyMinute)?.coerceIn(0, 59) ?: legacyMinute
            dayReminders[day] = listOf(
                ReminderSlot(legacySlotId(day, hour, minute, 0), hour, minute)
            )
        }

        val firstSlot = dayReminders[sortedDays.first()]?.firstOrNull()
        val doneSlots = mutableListOf<String>()
        val doneArray = obj.optJSONArray("doneSlots")
        if (doneArray != null) {
            for (i in 0 until doneArray.length()) {
                val value = doneArray.optString(i, "")
                if (value.isNotBlank()) doneSlots.add(value)
            }
        }
        val skippedSlots = mutableListOf<String>()
        val skippedArray = obj.optJSONArray("skippedSlots")
        if (skippedArray != null) {
            for (i in 0 until skippedArray.length()) {
                val value = skippedArray.optString(i, "")
                if (value.isNotBlank()) skippedSlots.add(value)
            }
        }
        val history = mutableListOf<String>()
        val historyArray = obj.optJSONArray("history")
        if (historyArray != null) {
            for (i in 0 until historyArray.length()) history.add(historyArray.optString(i))
        }
        return Habit(
            id = obj.optString("id", "h_" + System.currentTimeMillis()),
            name = obj.optString("name", "未命名"),
            hour = firstSlot?.hour ?: legacyHour,
            minute = firstSlot?.minute ?: legacyMinute,
            days = sortedDays,
            enabled = obj.optBoolean("enabled", true),
            dayReminders = dayReminders,
            doneSlots = doneSlots.distinct(),
            skippedSlots = skippedSlots.distinct(),
            lastDoneDate = obj.optString("lastDoneDate", ""),
            streak = obj.optInt("streak", 0),
            history = history,
            totalDone = obj.optInt("totalDone", 0),
            createdAt = obj.optLong("createdAt", 0L)
        )
    }

    fun newSlotId(): String =
        "s_" + System.currentTimeMillis() + "_" + (Math.random() * 10000).toInt()

    private fun legacySlotId(day: Int, hour: Int, minute: Int, index: Int): String {
        val compact = String.format(Locale.US, "%02d%02d", hour, minute)
        return "legacy_${day}_${compact}_$index"
    }

    fun dateKey(date: Date): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(date)

    fun parseDateKey(value: String): Date? {
        return try {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(value)
        } catch (e: Exception) {
            null
        }
    }

    fun dayIndex(date: Date): Int {
        val cal = Calendar.getInstance()
        cal.time = date
        return (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
    }

    fun isDueOn(habit: Habit, date: Date): Boolean =
        habit.enabled && habit.days.contains(dayIndex(date))

    fun slotsForDate(habit: Habit, date: Date): List<ReminderSlot> {
        if (!isDueOn(habit, date)) return emptyList()
        return slotsForDay(habit, dayIndex(date))
    }

    /** 某天的时段列表；没有新字段时回退成旧版单时段。 */
    fun slotsForDay(habit: Habit, dayIndex: Int): List<ReminderSlot> {
        val custom = habit.dayReminders[dayIndex]
        if (!custom.isNullOrEmpty()) {
            return custom
                .filter { it.hour in 0..23 && it.minute in 0..59 }
                .sortedWith(compareBy({ it.hour * 60 + it.minute }, { it.id }))
        }
        val hour = habit.hour.coerceIn(0, 23)
        val minute = habit.minute.coerceIn(0, 59)
        return listOf(ReminderSlot(legacySlotId(dayIndex, hour, minute, 0), hour, minute))
    }

    /** 某天实际生效的第一个时段，保留给旧调用方。 */
    fun timeFor(habit: Habit, dayIndex: Int): ReminderSlot =
        slotsForDay(habit, dayIndex).firstOrNull()
            ?: ReminderSlot(legacySlotId(dayIndex, 8, 0, 0), 8, 0)

    fun timesText(habit: Habit, dayIndex: Int): String =
        slotsForDay(habit, dayIndex).joinToString(" / ") {
            formatTime(it.hour, it.minute)
        }

    fun todayTimesText(habit: Habit, date: Date = Date()): String {
        if (!isDueOn(habit, date)) return ""
        return timesText(habit, dayIndex(date))
    }

    private fun slotsSignature(habit: Habit, dayIndex: Int): String =
        slotsForDay(habit, dayIndex).joinToString(",") { "${it.hour}:${it.minute}" }

    /** 勾选日之间是否有不同的时间列表。 */
    fun usesPerDayTimes(habit: Habit): Boolean {
        if (habit.days.isEmpty()) return false
        val first = slotsSignature(habit, habit.days.first())
        return habit.days.any { slotsSignature(habit, it) != first }
    }

    /**
     * 列表/日志里的一行摘要：
     * 所有天相同 -> 08:00 / 12:00 / 20:00；
     * 按天不同 -> 按天 · 一 08:00/12:00 / 五 09:00/18:00。
     */
    fun timeSummary(habit: Habit): String {
        if (habit.days.isEmpty()) {
            return formatTime(habit.hour, habit.minute)
        }
        if (!usesPerDayTimes(habit)) {
            return timesText(habit, habit.days.first())
        }
        val names = arrayOf("一", "二", "三", "四", "五", "六", "日")
        val groups = LinkedHashMap<String, MutableList<Int>>()
        for (day in habit.days.sorted()) {
            val key = timesText(habit, day)
            groups.getOrPut(key) { mutableListOf() }.add(day)
        }
        val parts = groups.entries
            .sortedBy { it.value.firstOrNull() ?: 7 }
            .map { (times, days) ->
                days.joinToString("") { names.getOrElse(it) { "?" } } + " " + times
            }
        return "按天 · " + parts.joinToString(" / ")
    }

    fun nextConfigVersion(context: Context): Int {
        val p = prefs(context)
        val next = p.getInt("config_version", 0) + 1
        p.edit().putInt("config_version", next).apply()
        return next
    }

    // 0.4.45：展示用版本号，只压到四位，内部 config_version 仍然单调递增、
    // 不封顶——ack 排序 / pending 匹配（version >= lastAckVersion）比较的是
    // 原值，任何取模都会破坏这些比较。所以格式化只发生在拼字符串时。
    // 1..9999 原样显示；从 10000 起在 1000..9999 内循环，永远是四位。
    fun displayVersion(version: Int): Int = when {
        version <= 0 -> 0
        version <= 9999 -> version
        else -> ((version - 10000) % 9000) + 1000
    }

    fun formatTime(hour: Int, minute: Int): String =
        String.format(Locale.US, "%02d:%02d", hour, minute)

    fun daysLabel(days: List<Int>): String {
        val names = arrayOf("一", "二", "三", "四", "五", "六", "日")
        if (days.size == 7) return "每天"
        if (days == listOf(0, 1, 2, 3, 4)) return "工作日"
        if (days == listOf(5, 6)) return "周末"
        return days.sorted().joinToString("") { names.getOrElse(it) { "?" } }
    }
}
