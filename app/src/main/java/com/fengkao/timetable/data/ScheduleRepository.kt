package com.fengkao.timetable.data

import com.fengkao.timetable.data.local.CourseChangeStore
import com.fengkao.timetable.data.local.ScheduleCache
import com.fengkao.timetable.data.local.SettingsStore
import com.fengkao.timetable.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

class ScheduleRepository(
    private val settings: SettingsStore,
    private val cache: ScheduleCache,
    private val changes: CourseChangeStore,
) {
    /**
     * 用手机门户账号密码直接同步：登录门户 → 单点进入教务 → 读取学期课表。
     * [term] 为空时取教务课表页的默认学期。[remember] 时用 Keystore 加密保存密码供下次一键同步。
     */
    suspend fun syncWithPassword(account: String, password: String, remember: Boolean, term: TermSpec? = null): CachedSchedule =
        withContext(Dispatchers.IO) {
            val client = XycPortalClient()
            client.login(account, password)
            val landing = client.openTeaching()
            val xqm = term?.let { mapOf(1 to 3, 2 to 12, 3 to 16).getValue(it.term) }
            val raw = client.fetchSchedule(landing, term?.xnm, xqm)
            val schedule = importPortal(raw)
            val id = schedule.student.studentId
            settings.setPortalPassword(id, if (remember) com.fengkao.timetable.data.local.Crypto.encrypt(password) else null)
            schedule
        }

    /** 已保存密码时返回解密后的门户凭据。 */
    suspend fun savedCredential(): Pair<String, String>? {
        val s = settings.first()
        if (s.account.isBlank() || s.passwordEnc.isBlank()) return null
        return runCatching { s.account to com.fengkao.timetable.data.local.Crypto.decrypt(s.passwordEnc) }.getOrNull()
    }

    suspend fun importPortal(raw: JSONObject): CachedSchedule = withContext(Dispatchers.IO) {
        val imported = PortalSchedule.parse(raw)
        val term = TermSpec(imported.schedule.xnm, imported.schedule.term)
        val s = settings.first()
        require(s.account.isBlank() || s.account == imported.schedule.student.studentId) {
            "门户账号与当前账号不同，请先退出当前用户再导入"
        }
        val old = cache.load(term)?.takeIf { it.student.studentId == imported.schedule.student.studentId }
        val schedule = if (imported.schedule.student.department.isBlank() && !old?.student?.department.isNullOrBlank()) {
            imported.schedule.copy(student = imported.schedule.student.copy(department = old.student.department))
        } else imported.schedule
        val latest = cache.save(schedule)
        if (latest) changes.save(old?.let { diffSchedule(it, schedule, schedule.fetchedAt) }.orEmpty())
        settings.recordPortalImport(schedule, imported.monday, latest)
        schedule
    }

    /** 课程异动对比：按课名匹配，检测 新增 / 取消 / 调整（上课时间或教室变化） */
    private fun diffSchedule(old: CachedSchedule, new: CachedSchedule, now: Long): List<CourseChange> {
        fun key(c: CourseBlock) = Triple(c.dayOfWeek, c.startPeriod, c.endPeriod)
        val oldByName = old.courses.groupBy { it.name }
        val newByName = new.courses.groupBy { it.name }
        val out = mutableListOf<CourseChange>()
        fun dowName(d: Int) = "周${"一二三四五六日"[d - 1]}"
        fun CourseBlock.slotDesc() = "${dowName(dayOfWeek)} $startPeriod-${endPeriod}节 · ${place.ifBlank { "待定" }}"

        for ((name, newList) in newByName) {
            val oldList = oldByName[name]
            when {
                oldList == null -> out += CourseChange(
                    type = ChangeType.ADDED, course = name,
                    detail = "新增 ${newList.minByOrNull { it.startPeriod }!!.slotDesc()}",
                    detectedAt = now,
                )
                oldList.map { key(it) to it.place }.toSet() !=
                    newList.map { key(it) to it.place }.toSet() -> {
                    val o = oldList.minByOrNull { it.startPeriod }!!
                    val n = newList.minByOrNull { it.startPeriod }!!
                    out += CourseChange(
                        type = ChangeType.CHANGED, course = name,
                        detail = "${o.slotDesc()} → ${n.slotDesc()}",
                        detectedAt = now,
                    )
                }
            }
        }
        for ((name, oldList) in oldByName) {
            if (name !in newByName) {
                out += CourseChange(
                    type = ChangeType.REMOVED, course = name,
                    detail = "取消 ${oldList.minByOrNull { it.startPeriod }!!.slotDesc()}",
                    detectedAt = now,
                )
            }
        }
        // 排序：调整 > 新增 > 取消，同类按课名
        val order = mapOf(ChangeType.CHANGED to 0, ChangeType.ADDED to 1, ChangeType.REMOVED to 2)
        return out.sortedWith(compareBy({ order[it.type] ?: 3 }, { it.course }))
    }
}
