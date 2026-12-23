import storage from '@system.storage'

const HABITS_KEY = 'tickoff_habits'
const SETTINGS_KEY = 'tickoff_settings'

let habitsCache = null
let settingsCache = null

function pad2(n) {
  return n < 10 ? '0' + n : '' + n
}

function dateKey(d) {
  const date = d || new Date()
  return date.getFullYear() + '-' + pad2(date.getMonth() + 1) + '-' + pad2(date.getDate())
}

function dayIndexFor(d) {
  const date = d || new Date()
  return (date.getDay() + 6) % 7
}

function todayIndex() {
  return dayIndexFor(new Date())
}

function daysForSchedule(schedule) {
  if (schedule === 'weekdays') return [0, 1, 2, 3, 4]
  if (schedule === 'weekend') return [5, 6]
  return [0, 1, 2, 3, 4, 5, 6]
}

function scheduleForDays(days) {
  const s = (days || []).join(',')
  if (s === '0,1,2,3,4') return 'weekdays'
  if (s === '5,6') return 'weekend'
  return 'daily'
}

function formatTime(hour, minute) {
  return pad2(hour) + ':' + pad2(minute)
}

function legacySlotId(dayIndex, hour, minute) {
  return 'legacy_' + dayIndex + '_' + pad2(hour) + pad2(minute) + '_0'
}

function normalizeSlot(raw, dayIndex, index) {
  if (!raw || typeof raw !== 'object') return null
  const hour = typeof raw.hour === 'number' ? raw.hour : -1
  const minute = typeof raw.minute === 'number' ? raw.minute : -1
  if (hour < 0 || hour > 23 || minute < 0 || minute > 59) return null
  let id = typeof raw.id === 'string' && raw.id ? raw.id : legacySlotId(dayIndex, hour, minute)
  return { id: id, hour: hour, minute: minute }
}

// 某天的时间列表。新手机下发 dayReminders；旧手机只有 dayTimes/hour/minute，
// 回退成一个时段，slot id 和手机端迁移逻辑保持一致。
function slotsForDay(habit, dayIndex) {
  if (!habit) return []
  const raw = habit.dayReminders && habit.dayReminders[dayIndex]
  if (Array.isArray(raw) && raw.length > 0) {
    const out = []
    for (let i = 0; i < raw.length; i++) {
      const slot = normalizeSlot(raw[i], dayIndex, i)
      if (!slot) continue
      if (out.some((s) => s.id === slot.id)) slot.id = slot.id + '_' + i
      out.push(slot)
    }
    if (out.length > 0) {
      out.sort((a, b) => (a.hour * 60 + a.minute) - (b.hour * 60 + b.minute))
      return out
    }
  }
  let hour = typeof habit.hour === 'number' ? habit.hour : 8
  let minute = typeof habit.minute === 'number' ? habit.minute : 0
  const legacy = habit.dayTimes && habit.dayTimes[dayIndex]
  if (legacy && typeof legacy.hour === 'number' && typeof legacy.minute === 'number') {
    hour = legacy.hour
    minute = legacy.minute
  }
  return [{
    id: legacySlotId(dayIndex, hour, minute),
    hour: hour,
    minute: minute
  }]
}

function slotsForToday(habit, date) {
  return slotsForDay(habit, dayIndexFor(date))
}

// 保留旧接口：取当天第一个时段，给列表/日志等只显示一个时间的页面用。
function timeForDay(habit, dayIndex) {
  const slots = slotsForDay(habit, dayIndex)
  return slots.length ? slots[0] : { hour: 8, minute: 0 }
}

function timeForToday(habit, date) {
  return timeForDay(habit, dayIndexFor(date))
}

function timeTextForToday(habit, date) {
  const time = timeForToday(habit, date)
  return formatTime(time.hour, time.minute)
}

function timesTextForDay(habit, dayIndex) {
  const slots = slotsForDay(habit, dayIndex)
  if (!slots.length) return ''
  return slots.map((s) => formatTime(s.hour, s.minute)).join(' / ')
}

function timesTextForToday(habit, date) {
  return timesTextForDay(habit, dayIndexFor(date))
}

function slotKey(habitId, slotId) {
  return habitId + '#' + slotId
}

function doneSlotIds(habit, date) {
  const key = dateKey(date)
  const out = []
  const list = (habit && habit.doneSlots) || []
  for (let i = 0; i < list.length; i++) {
    const value = list[i]
    if (typeof value !== 'string' || value.indexOf(key + '#') !== 0) continue
    const id = value.substring(key.length + 1)
    if (id) out.push(id)
  }
  return out
}

function skippedSlotIds(habit, date) {
  const key = dateKey(date)
  const out = []
  const list = (habit && habit.skippedSlots) || []
  for (let i = 0; i < list.length; i++) {
    const value = list[i]
    if (typeof value !== 'string' || value.indexOf(key + '#') !== 0) continue
    const id = value.substring(key.length + 1)
    if (id) out.push(id)
  }
  return out
}

function isSlotSkipped(habit, date, slotId) {
  if (!habit) return false
  const key = dateKey(date)
  const list = habit.skippedSlots || []
  return list.indexOf(key + '#' + slotId) >= 0
}

function isSlotDone(habit, date, slotId) {
  if (!habit) return false
  const key = dateKey(date)
  const list = habit.doneSlots || []
  if (list.indexOf(key + '#' + slotId) >= 0) return true
  // 旧版本只有整天完成状态：今天没有 doneSlots 时，lastDoneDate 算所有时段完成。
  let hasToday = false
  for (let i = 0; i < list.length; i++) {
    if (typeof list[i] === 'string' && list[i].indexOf(key + '#') === 0) {
      hasToday = true
      break
    }
  }
  return habit.lastDoneDate === key && !hasToday
}

function progressToday(habit, date) {
  const target = date || new Date()
  if (!isDueOn(habit, target)) return { total: 0, done: 0, complete: false }
  const slots = slotsForToday(habit, target)
  let done = 0
  for (let i = 0; i < slots.length; i++) {
    if (isSlotDone(habit, target, slots[i].id)) done += 1
  }
  return {
    total: slots.length,
    done: done,
    complete: slots.length > 0 && done >= slots.length
  }
}

function nextIncompleteSlotToday(habit, date) {
  const target = date || new Date()
  const slots = slotsForToday(habit, target)
  for (let i = 0; i < slots.length; i++) {
    if (!isSlotDone(habit, target, slots[i].id) &&
        !isSlotSkipped(habit, target, slots[i].id)) return slots[i]
  }
  return null
}

function pruneDoneSlots(list) {
  const cutoff = dateKey(new Date(new Date().getFullYear(), new Date().getMonth(), new Date().getDate() - 14))
  const out = []
  const source = list || []
  for (let i = 0; i < source.length; i++) {
    const value = source[i]
    if (typeof value !== 'string' || value.indexOf('#') < 0) continue
    const day = value.substring(0, value.indexOf('#'))
    if (day >= cutoff && out.indexOf(value) < 0) out.push(value)
  }
  while (out.length > 800) out.shift()
  return out
}

function copyHabit(habit) {
  const copy = {}
  for (const key in habit) {
    if (Object.prototype.hasOwnProperty.call(habit, key)) copy[key] = habit[key]
  }
  return copy
}

function streakEndingAt(history, endDate) {
  const set = {}
  for (let i = 0; i < (history || []).length; i++) set[history[i]] = true
  const parts = (endDate || '').split('-')
  if (parts.length !== 3) return 0
  let cursor = new Date(parseInt(parts[0], 10), parseInt(parts[1], 10) - 1, parseInt(parts[2], 10))
  let count = 0
  while (set[dateKey(cursor)]) {
    count += 1
    cursor = new Date(cursor.getFullYear(), cursor.getMonth(), cursor.getDate() - 1)
  }
  return count
}

// 表盘时间可选的字体。default 表示系统原始字体；其余在页面里注册
// 同名字体的 @font-face（focus/index 两页各自注册）。
// 0.4.336：默认字体由 Chillax 改为 Pally，Pally 放到列表最前。
var WATCH_FONTS = ['pally', 'default', 'chillax', 'space', 'outfit']

// 表盘时间字号 / 行距的可选值。行距单位 px，正数拉远、负数拉近。
var WATCH_FONT_SIZES = [110, 120, 130, 140, 150, 155]
var WATCH_FONT_GAPS = [-40, -30, -20, -10, 0, 10, 20]
var DEFAULT_FONT_SIZE = 155
var DEFAULT_FONT_GAP = -10

function normalizeFontSize(value) {
  return WATCH_FONT_SIZES.indexOf(value) >= 0 ? value : DEFAULT_FONT_SIZE
}

function normalizeFontGap(value) {
  return WATCH_FONT_GAPS.indexOf(value) >= 0 ? value : DEFAULT_FONT_GAP
}

// 表盘日期位置的偏移（px），负数上移、正数下移。
var WATCH_DATE_OFFSETS = [-30, -20, -10, 0, 10, 20, 30, 40]
var DEFAULT_DATE_OFFSET = -20

function normalizeDateOffset(value) {
  return WATCH_DATE_OFFSETS.indexOf(value) >= 0 ? value : DEFAULT_DATE_OFFSET
}

function normalizeFont(value) {
  return WATCH_FONTS.indexOf(value) >= 0 ? value : 'pally'
}

// 0.4.283：提醒震动模式。固件 vibrator.start 只有 duration/interval/count
// 三个旋钮，所以模式 = 参数组合，不做多次启停（README 记过反复 start 会闪退）。
// 0.4.284：这个固件实际上**不认 interval/count**（count 会被当成持续震动，
// interval 不产生间隔），四种模式全被震成同一条长震。除 strong 外的模式改成
// JS 定时器逐次触发：每次 count=1 的短震、到点主动 stop，再按 gap 排下一次。
// strong 保持原来的单次长任务，默认手感不变。duration/gap 单位 ms。
var VIBRATE_MODES = ['strong', 'gentle', 'pulse']
var DEFAULT_VIBRATE_MODE = 'strong'
var VIBRATE_PATTERNS = {
  strong: { continuous: true, duration: 700, interval: 1200 },
  // 0.4.289：轻柔改成「双轻点」——震 150 → 停 150 → 再震 150，组后停 1000。
  // 单脉宽 300/700 实测和连续震动的区别不明显（马达惯性把间隔糊掉了）。
  // 多段节奏只有轻柔用，其它模式仍是一个脉宽 + 一个间隔。
  // 0.4.291：两拍 150 → 200、拍间 150 → 200，避免被马达惯性糊成一下。
  // 震 200 → 停 200 → 震 200，组后停 1000。
  gentle: { beats: [200, 200], beatGap: 200, gap: 1000 },
  // 快速震一下（250ms），停约 3 秒再震，用户描述的「过一会震一下」。
  pulse: { duration: 250, gap: 3000 }
}

function normalizeVibrateMode(value) {
  return VIBRATE_MODES.indexOf(value) >= 0 ? value : DEFAULT_VIBRATE_MODE
}

function vibratePattern(value) {
  return VIBRATE_PATTERNS[normalizeVibrateMode(value)]
}

// 0.4.234：上拉/下拉色带颜色，手机端任意取色，下发 #RRGGBB。
// 这里只做校验和默认值；渲染时色带底色、圆角补色、文字色都用它。
var DEFAULT_BAND_COLOR = '#202020'

function normalizeBandColor(value) {
  if (typeof value !== 'string') return DEFAULT_BAND_COLOR
  var v = value.trim().toUpperCase()
  if (v.length === 7 && v.charAt(0) === '#' && /^#[0-9A-F]{6}$/.test(v)) {
    return v
  }
  return DEFAULT_BAND_COLOR
}

// WCAG 相对亮度 > 0.5 用黑字，否则白字。Vela 的 text 没有自动对比度，
// 只能在数据层算好一个颜色交给模板。
function bandTextColorFor(value) {
  var hex = normalizeBandColor(value).slice(1)
  var r = parseInt(hex.slice(0, 2), 16) / 255
  var g = parseInt(hex.slice(2, 4), 16) / 255
  var b = parseInt(hex.slice(4, 6), 16) / 255
  var lin = function (v) {
    return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4)
  }
  var L = 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
  return L > 0.5 ? '#000000' : '#FFFFFF'
}

// 字体对应的 class。default 也必须显式给一个 class：页面里
// .wf-font-default 设置了 font-family 回落值，否则把 class 去掉时
// 部分固件不会把文字从上一套自定义字体还原成系统字体。
function watchFontClass(value) {
  return 'wf-font-' + normalizeFont(value)
}

function defaultSettings() {
  // vibrateMinutes: 0 = 一直震动到用户操作（手机端可配置 0/3/10/30）。
  // vibrateMode: 提醒震动模式，见 VIBRATE_MODES / VIBRATE_PATTERNS。
  // font: 表盘时间字体，见 WATCH_FONTS。
  return {
    snoozeMinutes: 5,
    vibrateMode: DEFAULT_VIBRATE_MODE,
    vibrateMinutes: 0,
    font: 'pally',
    fontSize: DEFAULT_FONT_SIZE,
    fontGap: DEFAULT_FONT_GAP,
    dateOffset: DEFAULT_DATE_OFFSET,
    bandColor: DEFAULT_BAND_COLOR
  }
}

// 0.4.347：把手机下发的 settings 合并到当前设置。提醒页和设置页共用
// 同一份规则，避免设置页只认 vibrateMinutes、其余字段被漏掉。
function mergeSyncedSettings(current, incoming) {
  const cur = current || {}
  const merged = {
    snoozeMinutes: cur.snoozeMinutes || 5,
    vibrateMode: cur.vibrateMode || 'strong',
    vibrateMinutes: typeof cur.vibrateMinutes === 'number'
      ? cur.vibrateMinutes
      : 0,
    font: cur.font || 'pally',
    fontSize: typeof cur.fontSize === 'number'
      ? cur.fontSize
      : DEFAULT_FONT_SIZE,
    fontGap: typeof cur.fontGap === 'number'
      ? cur.fontGap
      : DEFAULT_FONT_GAP,
    dateOffset: typeof cur.dateOffset === 'number'
      ? cur.dateOffset
      : DEFAULT_DATE_OFFSET,
    // 手机下发任意色带颜色（#RRGGBB），旧手机没有就保持当前值。
    bandColor: normalizeBandColor(cur.bandColor)
  }
  if (!incoming) return merged
  if (typeof incoming.vibrateMode === 'string') {
    merged.vibrateMode = normalizeVibrateMode(incoming.vibrateMode)
  }
  if (typeof incoming.vibrateMinutes === 'number') {
    const allowed = [0, 3, 10, 30]
    merged.vibrateMinutes = allowed.indexOf(incoming.vibrateMinutes) >= 0
      ? incoming.vibrateMinutes
      : 0
  }
  if (typeof incoming.font === 'string') {
    merged.font = normalizeFont(incoming.font)
  }
  if (typeof incoming.fontSize === 'number') {
    merged.fontSize = normalizeFontSize(incoming.fontSize)
  }
  if (typeof incoming.fontGap === 'number') {
    merged.fontGap = normalizeFontGap(incoming.fontGap)
  }
  if (typeof incoming.dateOffset === 'number') {
    merged.dateOffset = normalizeDateOffset(incoming.dateOffset)
  }
  if (typeof incoming.bandColor === 'string') {
    merged.bandColor = normalizeBandColor(incoming.bandColor)
  }
  return merged
}

function loadHabits(cb) {
  if (habitsCache) {
    cb(habitsCache)
    return
  }
  storage.get({
    key: HABITS_KEY,
    success: (data) => {
      // 读取是异步的。如果期间手机配置已经写入（habitsCache 已被
      // saveHabits 更新），不能再拿旧存储覆盖新配置。
      if (habitsCache) {
        cb(habitsCache)
        return
      }
      let list = []
      try {
        list = JSON.parse(data || '[]')
      } catch (e) {
        list = []
      }
      if (!Array.isArray(list)) list = []
      habitsCache = list
      cb(list)
    },
    fail: () => {
      if (habitsCache) {
        cb(habitsCache)
        return
      }
      habitsCache = []
      cb([])
    }
  })
}

function mergeHistory(a, b) {
  const seen = {}
  const out = []
  const list = (a || []).concat(b || [])
  for (let i = 0; i < list.length; i++) {
    const d = list[i]
    if (!d || seen[d]) continue
    seen[d] = true
    out.push(d)
  }
  out.sort()
  while (out.length > 90) out.shift()
  return out
}

function reloadHabits(cb) {
  // 习惯库和提醒页各自持有 store 模块缓存。习惯库写完完成状态后，
  // 提醒页返回时必须丢掉旧缓存重新读存储，否则会拿旧 lastDoneDate
  // 把刚提前完成的习惯又当成待办。
  habitsCache = null
  loadHabits(cb)
}

function saveHabits(habits, cb) {
  // 手环是「完成」发生的地方。手机下发的配置如果还没带上今天的完成状态
  //（例如 done 事件还没送到手机），不能把手环本地的完成记录覆盖掉，
  // 否则刚点完成的习惯会立刻又被当成待办重新提醒。
  const localById = {}
  const localList = habitsCache || []
  for (let i = 0; i < localList.length; i++) {
    localById[localList[i].id] = localList[i]
  }

  const merged = []
  for (let i = 0; i < habits.length; i++) {
    const h = habits[i]
    const local = localById[h.id]
    if (!local) {
      merged.push(h)
      continue
    }
    const incomingDone = h.lastDoneDate || ''
    const localDone = local.lastDoneDate || ''
    merged.push({
      id: h.id,
      name: h.name,
      hour: h.hour,
      minute: h.minute,
      schedule: h.schedule,
      days: h.days,
      snoozeMinutes: h.snoozeMinutes,
      enabled: h.enabled,
      // 新手机始终带 dayReminders；旧手机没这个字段时保留手环本地配置。
      dayReminders: h.dayReminders !== undefined ? h.dayReminders : (local.dayReminders || null),
      // 旧字段保留给旧页面/旧手机兼容。
      dayTimes: h.dayTimes !== undefined ? h.dayTimes : (local.dayTimes || null),
      // createdAt 只给手机统计用；旧手机不下发时保留本地第一次写入的值，
      // 不再每次配置都重置成当前时间。
      createdAt: (local && local.createdAt) ? local.createdAt : h.createdAt,
      // 下一次触发时间由手机计算，必须随配置一起保留；否则手环会退回
      // “时间点已过就立刻提醒”的旧逻辑。
      nextTriggerAt: h.nextTriggerAt || local.nextTriggerAt || 0,
      nextSlotId: h.nextSlotId || local.nextSlotId || '',
      doneSlots: pruneDoneSlots((h.doneSlots || []).concat(local.doneSlots || [])),
      skippedSlots: pruneDoneSlots((h.skippedSlots || []).concat(local.skippedSlots || [])),
      lastDoneDate: incomingDone > localDone ? incomingDone : localDone,
      streak: Math.max(h.streak || 0, local.streak || 0),
      history: mergeHistory(h.history, local.history),
      totalDone: Math.max(h.totalDone || 0, local.totalDone || 0)
    })
  }

  habitsCache = merged
  storage.set({
    key: HABITS_KEY,
    value: JSON.stringify(merged),
    success: () => {
      if (cb) cb(true)
    },
    fail: () => {
      if (cb) cb(false)
    }
  })
  return merged
}

function loadSettings(cb) {
  if (settingsCache) {
    cb(settingsCache)
    return
  }
  storage.get({
    key: SETTINGS_KEY,
    success: (data) => {
      // 读取是异步的。如果期间手机配置已经写入（saveSettings 更新了
      // settingsCache），不能再拿旧存储覆盖新设置。
      if (settingsCache) {
        cb(settingsCache)
        return
      }
      const s = defaultSettings()
      try {
        const parsed = JSON.parse(data || '{}')
        if (parsed && typeof parsed === 'object') {
          if (parsed.snoozeMinutes) s.snoozeMinutes = parsed.snoozeMinutes
          if (typeof parsed.vibrateMode === 'string') {
            s.vibrateMode = normalizeVibrateMode(parsed.vibrateMode)
          }
          if (typeof parsed.vibrateMinutes === 'number' &&
              [0, 3, 10, 30].indexOf(parsed.vibrateMinutes) >= 0) {
            s.vibrateMinutes = parsed.vibrateMinutes
          }
          if (typeof parsed.font === 'string' &&
              WATCH_FONTS.indexOf(parsed.font) >= 0) {
            s.font = parsed.font
          }
          if (typeof parsed.fontSize === 'number') {
            s.fontSize = normalizeFontSize(parsed.fontSize)
          }
          if (typeof parsed.fontGap === 'number') {
            s.fontGap = normalizeFontGap(parsed.fontGap)
          }
          if (typeof parsed.dateOffset === 'number') {
            s.dateOffset = normalizeDateOffset(parsed.dateOffset)
          }
          if (typeof parsed.bandColor === 'string') {
            s.bandColor = normalizeBandColor(parsed.bandColor)
          }
        }
      } catch (e) {}
      settingsCache = s
      cb(s)
    },
    fail: () => {
      if (settingsCache) {
        cb(settingsCache)
        return
      }
      settingsCache = defaultSettings()
      cb(settingsCache)
    }
  })
}

function reloadSettings(cb) {
  settingsCache = null
  loadSettings(cb)
}

function saveSettings(settings, cb) {
  settingsCache = settings
  storage.set({
    key: SETTINGS_KEY,
    value: JSON.stringify(settings),
    success: () => {
      if (cb) cb()
    },
    fail: () => {
      if (cb) cb()
    }
  })
}

function isDueOn(habit, date) {
  if (!habit || !habit.enabled) return false
  const days = habit.days || daysForSchedule(habit.schedule || 'daily')
  return days.indexOf(dayIndexFor(date)) >= 0
}

function isDueToday(habit, date) {
  return isDueOn(habit, date || new Date())
}

function isDoneToday(habit, date) {
  const target = date || new Date()
  if (!habit || !isDueOn(habit, target)) return false
  const slots = slotsForToday(habit, target)
  if (slots.length === 0) return false
  for (let i = 0; i < slots.length; i++) {
    if (!isSlotDone(habit, target, slots[i].id)) return false
  }
  return true
}

function getDueHabits(habits, date) {
  const target = date || new Date()
  const dayIndex = dayIndexFor(target)
  const list = []
  const source = habits || []
  for (let i = 0; i < source.length; i++) {
    if (isDueOn(source[i], target)) list.push(source[i])
  }
  list.sort((a, b) => {
    const ta = timeForDay(a, dayIndex)
    const tb = timeForDay(b, dayIndex)
    return (ta.hour * 60 + ta.minute) - (tb.hour * 60 + tb.minute)
  })
  return list
}

function applySlotDone(habits, habitId, slotId) {
  const today = dateKey()
  const dayIndex = todayIndex()
  let changed = false
  let updated = null
  const next = []
  for (let i = 0; i < habits.length; i++) {
    const h = habits[i]
    if (h.id !== habitId) {
      next.push(h)
      continue
    }
    const slots = slotsForDay(h, dayIndex)
    if (!slots.length || !isDueOn(h, new Date())) {
      next.push(h)
      updated = h
      continue
    }
    if (isDoneToday(h)) {
      next.push(h)
      updated = h
      continue
    }
    const doneIds = doneSlotIds(h, new Date())
    if (slotId) {
      let known = false
      for (let j = 0; j < slots.length; j++) {
        if (slots[j].id === slotId) {
          known = true
          break
        }
      }
      if (!known) {
        // 已经被编辑掉的旧时段，不能去完成新的时段。
        next.push(h)
        updated = h
        continue
      }
      if (doneIds.indexOf(slotId) < 0) doneIds.push(slotId)
    } else {
      // 旧手环没带 slotId：按完成当天所有时段处理。
      for (let j = 0; j < slots.length; j++) {
        if (doneIds.indexOf(slots[j].id) < 0) doneIds.push(slots[j].id)
      }
    }

    let allDone = true
    for (let j = 0; j < slots.length; j++) {
      if (doneIds.indexOf(slots[j].id) < 0) {
        allDone = false
        break
      }
    }

    const copy = copyHabit(h)
    const otherDays = (h.doneSlots || []).filter((value) => {
      return typeof value !== 'string' || value.indexOf(today + '#') !== 0
    })
    const todayKeys = doneIds.map((id) => today + '#' + id)
    copy.doneSlots = pruneDoneSlots(otherDays.concat(todayKeys))

    if (allDone) {
      const alreadyCounted = (h.history || []).indexOf(today) >= 0
      const history = (h.history || []).slice()
      if (history.indexOf(today) < 0) history.push(today)
      history.sort()
      while (history.length > 90) history.shift()
      copy.history = history
      copy.lastDoneDate = today
      copy.streak = Math.max(h.streak || 0, streakEndingAt(history, today))
      copy.totalDone = alreadyCounted ? (h.totalDone || 0) : (h.totalDone || 0) + 1
    }
    changed = true
    updated = copy
    next.push(copy)
  }
  return { list: next, updated: updated, changed: changed }
}

// 0.4.366（P-12）：连续完成多条时在同一次内存修改里逐条应用，最后只整表
// saveHabits 一次；回调按 entries 顺序返回每条对应的最新习惯，手机上报仍逐条。
function markSlotsDone(entries, cb) {
  const list = entries || []
  if (!list.length) {
    if (cb) cb([], true)
    return
  }
  loadHabits((habits) => {
    let current = habits
    let changed = false
    const results = []
    for (let i = 0; i < list.length; i++) {
      const entry = list[i] || {}
      const step = applySlotDone(current, entry.habitId, entry.slotId)
      current = step.list
      results.push(step.updated)
      if (step.changed) changed = true
    }
    if (!changed) {
      if (cb) cb(results, true)
      return
    }
    saveHabits(current, (ok) => {
      if (cb) cb(results, ok !== false)
    })
  })
}

function markSlotDone(habitId, slotId, cb) {
  markSlotsDone([{ habitId: habitId, slotId: slotId }], (results, ok) => {
    if (cb) cb(results && results.length ? results[0] : null, ok)
  })
}

function markSlotSkipped(habitId, slotId, cb) {
  loadHabits((habits) => {
    const today = dateKey()
    const dayIndex = todayIndex()
    let changed = false
    let updated = null
    const next = []
    for (let i = 0; i < habits.length; i++) {
      const h = habits[i]
      if (h.id !== habitId) {
        next.push(h)
        continue
      }
      const slots = slotsForDay(h, dayIndex)
      const targetSlot = slotId || ''
      let known = false
      for (let j = 0; j < slots.length; j++) {
        if (!targetSlot || slots[j].id === targetSlot) {
          known = true
          break
        }
      }
      if (!slots.length || !isDueOn(h, new Date()) || !known) {
        next.push(h)
        updated = h
        continue
      }
      const skippedIds = skippedSlotIds(h, new Date())
      if (targetSlot) {
        if (skippedIds.indexOf(targetSlot) < 0) skippedIds.push(targetSlot)
      } else {
        for (let j = 0; j < slots.length; j++) {
          if (skippedIds.indexOf(slots[j].id) < 0) skippedIds.push(slots[j].id)
        }
      }
      const copy = copyHabit(h)
      const otherDays = (h.skippedSlots || []).filter((value) => {
        return typeof value !== 'string' || value.indexOf(today + '#') !== 0
      })
      copy.skippedSlots = pruneDoneSlots(
        otherDays.concat(skippedIds.map((id) => today + '#' + id))
      )
      changed = true
      updated = copy
      next.push(copy)
    }
    if (!changed) {
      if (cb) cb(updated, true)
      return
    }
    saveHabits(next, (ok) => {
      if (cb) cb(updated, ok !== false)
    })
  })
}

export default {
  pad2,
  dateKey,
  todayIndex,
  daysForSchedule,
  scheduleForDays,
  formatTime,
  timeForDay,
  timeForToday,
  timeTextForToday,
  timesTextForDay,
  timesTextForToday,
  slotsForDay,
  slotsForToday,
  slotKey,
  doneSlotIds,
  skippedSlotIds,
  isSlotSkipped,
  isSlotDone,
  progressToday,
  nextIncompleteSlotToday,
  loadHabits,
  reloadHabits,
  saveHabits,
  loadSettings,
  reloadSettings,
  saveSettings,
  mergeSyncedSettings,
  VIBRATE_MODES,
  DEFAULT_VIBRATE_MODE,
  normalizeVibrateMode,
  vibratePattern,
  WATCH_FONTS,
  normalizeFont,
  watchFontClass,
  WATCH_FONT_SIZES,
  WATCH_FONT_GAPS,
  DEFAULT_FONT_SIZE,
  DEFAULT_FONT_GAP,
  normalizeFontSize,
  normalizeFontGap,
  WATCH_DATE_OFFSETS,
  DEFAULT_DATE_OFFSET,
  normalizeDateOffset,
  DEFAULT_BAND_COLOR,
  normalizeBandColor,
  bandTextColorFor,
  isDueToday,
  isDoneToday,
  getDueHabits,
  markSlotDone,
  markSlotsDone,
  markSlotSkipped,
}
