package com.fengkao.timetable.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fengkao.timetable.TimetableApp
import com.fengkao.timetable.data.TermCalculator
import com.fengkao.timetable.data.TermSpec
import com.fengkao.timetable.data.local.AppSettings
import com.fengkao.timetable.data.model.CachedSchedule
import com.fengkao.timetable.data.model.PeriodTime
import com.fengkao.timetable.data.model.CourseChange
import com.fengkao.timetable.widget.WidgetUpdater
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

data class MainUiState(
    val bootstrapped: Boolean = false,
    val loggedIn: Boolean = false,
    val selectedTab: Int = 0,
    val settings: AppSettings = AppSettings(),
    /** 当前展示的学期 */
    val term: TermSpec? = null,
    /** 当前展示的周次 */
    val week: Int = 1,
    /** 当前学期的课表缓存 */
    val schedule: CachedSchedule? = null,
    val syncing: Boolean = false,
    val backgroundSyncing: Boolean = false,
    val backgroundSyncError: String? = null,
    val courseChanges: List<CourseChange> = emptyList(),
    val courseChangesLoaded: Boolean = false,
    /** 课程笔记（作业 / 笔记 / 考点），全量常驻：一门课几十条，没必要按需查盘 */
    val courseNotes: List<com.fengkao.timetable.data.model.CourseNote> = emptyList(),
    val courseNotesLoaded: Boolean = false,
    val syncMessage: String? = null,
    val portalOpen: Boolean = false,
    val loginBusy: Boolean = false,
    val loginError: String? = null,
    /** 来自桌面 Widget 深链的课程 stableKey，打开详情后即消费置空 */
    val widgetCourseKey: String? = null,
    /** 点击学习通通知 → 首页自动打开通知中心抽屉 */
    val openNoticesRequested: Boolean = false,
    /** 聚光灯引导请求打开教务登录弹窗 */
    val teachingLoginRequested: Boolean = false,
    /** 聚光灯引导第 2 步请求打开学习通登录弹窗 */
    val xuexitongLoginRequested: Boolean = false,
    /** 点击笔记提醒 → 打开对应课程详情（值为课程名） */
    val noteCourseRequested: String? = null,
    val welcomeSaving: Boolean = false,
    val welcomeError: String? = null,
    /** 是否从「我的 → 应用设置」重看欢迎页：退出后留在当前 Tab，不强制跳转课表首页 */
    val welcomeReopened: Boolean = false,
    /** 正在检查更新 */
    val updateChecking: Boolean = false,
    /** 主通道查到的可更新版本（即使暂不弹窗也会保留，供关于页展示） */
    val backendUpdate: com.fengkao.timetable.data.update.UpdateCheckResult.Available? = null,
    /** 降级到 GitHub 查到的新版本（仅提示与外链） */
    val fallbackUpdate: com.fengkao.timetable.data.update.UpdateInfo? = null,
    /** 更新弹窗是否处于显示状态（强更时始终为 true） */
    val updateDialogVisible: Boolean = false,
    /** 手动检查更新的一次性提示（已是最新 / 原因 / 检查失败），显示在关于页 */
    val updateHint: String? = null,
    /** 一次性提示是否为错误色 */
    val updateHintError: Boolean = false,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val container get() = (getApplication() as TimetableApp).container

    private val _state = MutableStateFlow(MainUiState())
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    val apkDownloadState: StateFlow<com.fengkao.timetable.data.update.ApkDownloadState>
        get() = container.apkDownloadManager.state

    private val today: LocalDate = TermCalculator.today()
    private var manualTermSelection = false
    private var initialLaunchCheckDone = false

    init {
        bootstrap()
        observeStoredSettings()

    }

    /** 观察原有设置与后台同步结果，不创建新的同步任务。 */
    private fun observeStoredSettings() = viewModelScope.launch {
        state.filter { it.bootstrapped }.first()
        container.settings.flow.collect { settings ->
            com.fengkao.timetable.ui.theme.ThemePreference.mode =
                com.fengkao.timetable.ui.theme.ThemeMode.of(settings.themeMode)
            val previous = _state.value.settings
            val fresh = if (settings.lastSyncAt > 0 && settings.lastSyncAt != previous.lastSyncAt && settings.account == previous.account) {
                withContext(Dispatchers.IO) { container.cache.load() }
            } else null
            _state.update {
                val selectedTerm = it.term
                val freshTerm = fresh?.let { schedule -> TermSpec(schedule.xnm, schedule.term) }
                val adopt = freshTerm != null && (selectedTerm == freshTerm ||
                    (!manualTermSelection && (selectedTerm == null || freshTerm.rank > selectedTerm.rank)))
                val shownTerm = if (adopt) freshTerm else selectedTerm
                it.copy(settings = settings, term = shownTerm,
                    week = freshTerm?.takeIf { adopt }?.let { term ->
                        TermCalculator.weekOf(termStartOf(settings, term), today).coerceIn(1, settings.termWeeks)
                    } ?: it.week,
                    schedule = if (adopt) fresh else it.schedule,
                    syncMessage = if (adopt) null else it.syncMessage)
            }
        }
    }

    fun loadCourseChanges() = viewModelScope.launch {
        val changes = withContext(Dispatchers.IO) { container.changes.load() }
        _state.update { it.copy(courseChanges = changes, courseChangesLoaded = true) }
    }

    fun loadCourseNotes() = viewModelScope.launch {
        val notes = withContext(Dispatchers.IO) { container.notes.all() }
        _state.update { it.copy(courseNotes = notes, courseNotesLoaded = true) }
    }

    /** 新增或覆盖一条课程笔记。 */
    fun saveCourseNote(note: com.fengkao.timetable.data.model.CourseNote) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            container.notes.upsert(note)
            // 提醒落库后立刻重排闹钟，否则设了提醒也不会响
            com.fengkao.timetable.notify.NoteReminders.reschedule(getApplication())
        }
        loadCourseNotes()
    }

    fun deleteCourseNote(id: String) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            container.notes.delete(id)
            com.fengkao.timetable.notify.NoteReminders.reschedule(getApplication())
        }
        loadCourseNotes()
    }

    fun setCourseNoteDone(id: String, done: Boolean) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            container.notes.setDone(id, done)
            // 已完成的提醒要撤掉，未完成的要重新排队
            com.fengkao.timetable.notify.NoteReminders.reschedule(getApplication())
        }
        loadCourseNotes()
    }

    /** 把相册选中的图片复制进私有目录，返回落盘后的绝对路径。 */
    suspend fun importNoteImage(bytes: ByteArray): String? =
        withContext(Dispatchers.IO) { container.notes.addImageBytes(bytes) }

    private fun bootstrap() = viewModelScope.launch {
        val calendarTerm = TermCalculator.autoTerm(today)
        val (s, schedule) = withContext(Dispatchers.IO) {
            coroutineScope {
                val settingsDeferred = async { container.settings.first() }
                val scheduleDeferred = async { container.cache.loadBestForBoot(calendarTerm) }
                var loadedSettings = settingsDeferred.await()
                val picked = scheduleDeferred.await()
                if (!loadedSettings.welcomeInitialized) {
                    container.settings.initializeWelcome(loadedSettings.account.isNotBlank() || picked != null)
                    loadedSettings = container.settings.first()
                }
                loadedSettings to picked
            }
        }
        val term = schedule?.let { TermSpec(it.xnm, it.term) } ?: calendarTerm
        _state.update {
            it.copy(
                bootstrapped = true,
                loggedIn = s.account.isNotBlank(),
                settings = s,
                term = term,
                week = TermCalculator.weekOf(termStartOf(s, term), today).coerceIn(1, s.termWeeks),
                schedule = schedule,
            )
        }
        refreshWidgets()
    }

    /** 课表/设置变化后同步桌面 Widget 显示 */
    private fun refreshWidgets() = WidgetUpdater.requestUpdateAll(getApplication())

    fun setWelcomeStep(step: Int) = viewModelScope.launch {
        try {
            container.settings.setWelcomeStep(step)
            _state.update { it.copy(welcomeError = null) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { _state.update { it.copy(welcomeError = "引导进度保存失败，请重试") } }
    }

    fun finishWelcome() {
        if (_state.value.welcomeSaving) return
        val fromReopen = _state.value.welcomeReopened
        _state.update { it.copy(welcomeSaving = true, welcomeError = null) }
        viewModelScope.launch {
            try {
                container.settings.completeWelcome()
                val settings = container.settings.first()
                _state.update {
                    it.copy(
                        settings = settings,
                        selectedTab = if (fromReopen) it.selectedTab else 0,
                        welcomeReopened = false,
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { _state.update { it.copy(welcomeError = "欢迎页状态保存失败，请重试") } }
            finally { _state.update { it.copy(welcomeSaving = false) } }
        }
    }

    fun reopenWelcome() = viewModelScope.launch {
        container.settings.restartWelcome()
        val settings = container.settings.first()
        _state.update { it.copy(settings = settings, welcomeError = null, welcomeReopened = true) }
    }

    /** 更新首页与服务页聚光灯引导阶段（乐观更新 + 持久化）。 */
    fun setHomeCoachStage(stage: Int) {
        val clamped = stage.coerceIn(
            com.fengkao.timetable.data.local.HomeCoachStage.TEACHING_PROMPT,
            com.fengkao.timetable.data.local.HomeCoachStage.DONE,
        )
        if (_state.value.settings.homeCoachStage == clamped) return
        _state.update { it.copy(settings = it.settings.copy(homeCoachStage = clamped)) }
        viewModelScope.launch { container.settings.setHomeCoachStage(clamped) }
    }

    fun requestTeachingLogin() = _state.update { it.copy(selectedTab = 0, teachingLoginRequested = true) }

    fun consumeTeachingLoginRequest() = _state.update { it.copy(teachingLoginRequested = false) }

    fun requestXuexitongLogin() = _state.update { it.copy(selectedTab = 0, xuexitongLoginRequested = true) }

    fun consumeXuexitongLoginRequest() = _state.update { it.copy(xuexitongLoginRequested = false) }

    fun termStartOf(s: AppSettings, term: TermSpec): LocalDate =
        s.termStartFor(term)

    // ------------------------------------------------------------ 登录/登出

    fun openPortal() = _state.update { it.copy(portalOpen = true, loginError = null) }
    fun closePortal() = _state.update { if (it.loginBusy) it else it.copy(portalOpen = false, loginError = null) }

    /** 使用手机门户账号密码直接同步课表（免 WebView）。 */
    fun loginWithPassword(account: String, password: String, remember: Boolean) {
        if (_state.value.loginBusy || _state.value.syncing) return
        _state.update { it.copy(loginBusy = true, loginError = null) }
        viewModelScope.launch {
            try {
                val schedule = container.repository.syncWithPassword(account, password, remember)
                applySyncedSchedule(schedule)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: com.fengkao.timetable.data.PortalSyncException) {
                _state.update { it.copy(loginError = e.message ?: "门户同步失败") }
            } catch (e: Exception) {
                val reason = e.message?.takeIf { it.startsWith("该学期暂无") || it.startsWith("门户账号") }
                _state.update { it.copy(loginError = reason ?: "同步失败，请稍后重试或改用网页导入") }
            } finally { _state.update { it.copy(loginBusy = false) } }
        }
    }

    /** 刷新课表：若本机已加密保存门户密码则直接静默同步，否则打开门户网页导入。 */
    fun refresh(targetTerm: TermSpec? = null) {
        if (_state.value.syncing || _state.value.loginBusy) return
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { container.repository.savedCredential() }
            if (saved == null) {
                openPortal()
                return@launch
            }
            _state.update { it.copy(syncing = true, syncMessage = null) }
            try {
                val termToFetch = targetTerm ?: _state.value.term
                val schedule = container.repository.syncWithPassword(saved.first, saved.second, remember = true, term = termToFetch)
                if (targetTerm != null) manualTermSelection = true
                applySyncedSchedule(schedule)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: com.fengkao.timetable.data.PortalSyncException) {
                if (e.needsWebImport) {
                    _state.update { it.copy(portalOpen = true, loginError = e.message, syncMessage = e.message) }
                } else {
                    _state.update { it.copy(syncMessage = e.message ?: "同步失败，请重试") }
                }
            } catch (e: Exception) {
                val reason = e.message?.takeIf { it.startsWith("该学期暂无") || it.startsWith("门户账号") }
                _state.update { it.copy(syncMessage = reason ?: "同步失败，请检查网络后重试") }
            } finally { _state.update { it.copy(syncing = false) } }
        }
    }

    private suspend fun applySyncedSchedule(schedule: CachedSchedule) {
        val settings = container.settings.first()
        val term = TermSpec(schedule.xnm, schedule.term)
        _state.update { it.copy(portalOpen = false, loggedIn = true,
            settings = settings, schedule = schedule, term = term, courseChangesLoaded = false,
            week = TermCalculator.weekOf(termStartOf(settings, term), today).coerceIn(1, settings.termWeeks),
            syncMessage = null, loginError = null) }
        refreshWidgets()
    }

    fun importPortal(raw: org.json.JSONObject) {
        if (!_state.value.portalOpen || _state.value.loginBusy) return
        _state.update { it.copy(loginBusy = true, loginError = null) }
        viewModelScope.launch {
            try {
                val schedule = container.repository.importPortal(raw)
                applySyncedSchedule(schedule)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                val reason = e.message?.takeIf { it.startsWith("该学期暂无") || it.startsWith("门户账号") }
                _state.update { it.copy(loginError = reason ?: "导入失败，请检查课表格式及设备存储后重试") }
            } finally { _state.update { it.copy(loginBusy = false) } }
        }
    }

    fun logout() {
        viewModelScope.launch {
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
            android.webkit.WebStorage.getInstance().deleteAllData()
            container.settings.logout()
            container.changes.clear()
            container.cache.clear()
            _state.update {
                MainUiState(
                    bootstrapped = true,
                    loggedIn = false,
                    settings = it.settings.copy(account = "", passwordEnc = ""),
                )
            }
            refreshWidgets()
        }
    }

    fun clearSavedPassword() = viewModelScope.launch {
        val acc = _state.value.settings.account
        if (acc.isNotBlank()) container.settings.setPortalPassword(acc, null)
    }

    // ------------------------------------------------------------ 同步

    fun selectTerm(term: TermSpec) {
        if (term == _state.value.term) return
        val schedule = container.cache.load(term)
        if (schedule == null) {
            if (_state.value.settings.passwordEnc.isNotBlank()) {
                refresh(targetTerm = term)
            } else {
                _state.update { it.copy(syncMessage = "该学期尚未导入，请从门户课表页选择学期并导入") }
                openPortal()
            }
            return
        }
        manualTermSelection = true
        _state.update { it.copy(term = term, schedule = schedule, syncMessage = null,
            week = TermCalculator.weekOf(termStartOf(it.settings, term), today).coerceIn(1, it.settings.termWeeks)) }
    }

    // ------------------------------------------------------------ UI 状态操作

    fun setTab(index: Int) = _state.update { it.copy(selectedTab = index.coerceIn(0, 2)) }

    /** 桌面 Widget 点击课程 → 打开详情 */
    fun openCourseFromWidget(key: String) =
        _state.update { it.copy(widgetCourseKey = key) }

    fun consumeWidgetCourseKey() =
        _state.update { it.copy(widgetCourseKey = null) }

    /** 系统通知点击 → 首页打开学习通通知中心 */
    fun requestOpenNotices() = _state.update { it.copy(selectedTab = 0, openNoticesRequested = true) }

    fun consumeOpenNotices() = _state.update { it.copy(openNoticesRequested = false) }

    /** 笔记提醒通知点击 → 首页打开该课程详情 */
    fun openNotesForCourse(course: String) =
        _state.update { it.copy(selectedTab = 0, noteCourseRequested = course) }

    fun consumeNoteCourseRequest() =
        _state.update { it.copy(noteCourseRequested = null) }

    fun selectWeek(week: Int) =
        _state.update { it.copy(week = week.coerceIn(1, it.settings.termWeeks), syncMessage = null) }

    fun changeWeek(delta: Int) = selectWeek(_state.value.week + delta)

    fun jumpToday() {
        val s = _state.value.settings
        val term = _state.value.term ?: return
        _state.update {
            it.copy(week = TermCalculator.weekOf(termStartOf(s, term), today).coerceIn(1, s.termWeeks))
        }
    }

    fun setPredictiveBack(value: Boolean) = viewModelScope.launch {
        container.settings.setPredictiveBack(value)
    }

    fun setThemeMode(mode: com.fengkao.timetable.ui.theme.ThemeMode) {
        // 先落内存偏好，界面立即切换；随后写入设置供冷启动读取。
        com.fengkao.timetable.ui.theme.ThemePreference.mode = mode
        viewModelScope.launch { container.settings.setThemeMode(mode.stored) }
    }

    fun setTermStartEpochDay(value: Long) {
        viewModelScope.launch {
            val term = _state.value.term ?: TermCalculator.autoTerm()
            container.settings.setTermStartEpochDay(value, term)
            reloadSettings()
            jumpToday()
        }
    }

    fun setPeriodTimes(list: List<PeriodTime>) {
        viewModelScope.launch {
            container.settings.setPeriodTimes(list)
            reloadSettings()
        }
    }

    /** 学期周数（4..30），调整后回到“当前周” */
    fun setTermWeeks(weeks: Int) {
        viewModelScope.launch {
            container.settings.setTermWeeks(weeks)
            reloadSettings()
            jumpToday()
        }
    }

    /** 是否在课表中显示周六周日 */
    fun setShowWeekend(value: Boolean) {
        viewModelScope.launch {
            container.settings.setShowWeekend(value)
            reloadSettings()
        }
    }

    /** 隐藏/恢复一门课（仅本地显示，不影响同步） */
    fun toggleCourseHidden(key: String) {
        viewModelScope.launch {
            val s = container.settings.first()
            val next = if (key in s.hiddenCourses) s.hiddenCourses - key else s.hiddenCourses + key
            container.settings.setHiddenCourses(next)
            reloadSettings()
        }
    }

    /** 统计页：设置课程标签（类型/学分/硬核） */
    fun setCourseMeta(fullName: String, meta: com.fengkao.timetable.data.model.CourseMeta) = viewModelScope.launch {
        container.settings.setCourseMeta(fullName, meta)
        reloadSettings()
    }

    /** 统计页：设置总学费（元） */
    fun setTuitionFee(fee: Int) = viewModelScope.launch {
        container.settings.setTuitionFee(fee)
        reloadSettings()
    }

    /** 添加用户手动课程（本地存储，与教务课表合并显示） */
    fun addCustomCourse(c: com.fengkao.timetable.data.model.CustomCourse) = viewModelScope.launch {
        container.settings.addCustomCourse(c)
        reloadSettings()
    }

    /** 删除用户手动课程 */
    fun removeCustomCourse(c: com.fengkao.timetable.data.model.CustomCourse) = viewModelScope.launch {
        container.settings.removeCustomCourse(c)
        reloadSettings()
    }

    /** 批量删除同一手动课程的全部时段 */
    fun removeCustomCourses(list: Collection<com.fengkao.timetable.data.model.CustomCourse>) = viewModelScope.launch {
        container.settings.removeCustomCourses(list)
        reloadSettings()
    }

    /** 恢复全部被隐藏的课程 */
    fun restoreAllCourses() {
        viewModelScope.launch {
            container.settings.setHiddenCourses(emptySet())
            reloadSettings()
        }
    }

    /** 统计页「空闲时间块分析」：添加每周重复的事务占用 */
    fun addBusyBlock(title: String, dayOfWeek: Int, startMin: Int, endMin: Int) {
        if (title.isBlank() || endMin <= startMin) return
        viewModelScope.launch {
            val s = container.settings.first()
            val nextId = (s.busyBlocks.maxOfOrNull { it.id } ?: 0L) + 1
            val block = com.fengkao.timetable.data.model.BusyBlock(
                id = nextId,
                title = title.trim(),
                dayOfWeek = dayOfWeek.coerceIn(1, 7),
                startMin = startMin.coerceIn(0, 24 * 60),
                endMin = endMin.coerceIn(0, 24 * 60),
            )
            container.settings.setBusyBlocks(s.busyBlocks + block)
            reloadSettings()
        }
    }

    /** 统计页「空闲时间块分析」：删除事务占用 */
    fun removeBusyBlock(id: Long) {
        viewModelScope.launch {
            val s = container.settings.first()
            container.settings.setBusyBlocks(s.busyBlocks.filterNot { it.id == id })
            reloadSettings()
        }
    }

    private suspend fun reloadSettings() {
        val s = container.settings.first()
        _state.update { it.copy(settings = s) }
        refreshWidgets()
    }

    // ---------------- 检查更新与下载 ----------------

    /**
     * 主备双通道检查更新：
     * - 优先请求自建后端 `GET /api/app/v1/versions/check`；
     * - 仅当主通道网络失败或 5xx/503 时降级到 GitHub Releases（仅提示与外链）；
     * - 关闭可选更新后，同 `versionCode` 24 小时内不自动重弹，手动检查可再次显示；
     * - 强更（`forceUpdate=true`）始终弹窗，检查网络失败允许进入 App 后续重试。
     */
    fun checkUpdate(manual: Boolean = false, forceShowDialog: Boolean = false) {
        if (_state.value.updateChecking) return
        _state.update { it.copy(updateChecking = true, updateHint = if (manual) null else it.updateHint) }
        viewModelScope.launch {
            val settings = container.settings.first()
            val apiBase = com.fengkao.timetable.data.update.AppBackendConfig.resolveApiBase(settings.debugApiBaseOverride)
            val channel = com.fengkao.timetable.data.update.AppBackendConfig.channel()
            val versionCode = com.fengkao.timetable.BuildConfig.VERSION_CODE
            val versionName = com.fengkao.timetable.BuildConfig.VERSION_NAME
            val packageName = com.fengkao.timetable.BuildConfig.APPLICATION_ID
            val androidSdk = android.os.Build.VERSION.SDK_INT

            val result = container.updateClient.checkWithFallback(
                apiBase = apiBase,
                packageName = packageName,
                channel = channel,
                versionCode = versionCode,
                versionName = versionName,
                androidSdk = androidSdk,
            )
            val now = System.currentTimeMillis()
            runCatching { container.settings.setLastUpdateCheckAt(now) }

            _state.update { st ->
                when (result) {
                    is com.fengkao.timetable.data.update.UpdateCheckResult.Available -> {
                        val dismissedRecently = !result.forceUpdate &&
                            !manual &&
                            !forceShowDialog &&
                            settings.dismissedUpdateVersionCode == result.release.versionCode &&
                            (now - settings.dismissedUpdateAt) < OPTIONAL_DISMISS_COOLDOWN_MS
                        st.copy(
                            updateChecking = false,
                            backendUpdate = result,
                            fallbackUpdate = null,
                            updateDialogVisible = if (result.forceUpdate) true else !dismissedRecently,
                            updateHint = null,
                            updateHintError = false,
                        )
                    }
                    is com.fengkao.timetable.data.update.UpdateCheckResult.NoUpdate -> {
                        val hint = com.fengkao.timetable.data.update.UpdateNoUpdateReason.userHint(
                            result.reason,
                            versionName,
                        )
                        st.copy(
                            updateChecking = false,
                            backendUpdate = null,
                            fallbackUpdate = null,
                            updateDialogVisible = false,
                            updateHint = if (manual || forceShowDialog) hint else null,
                            updateHintError = false,
                        )
                    }
                    is com.fengkao.timetable.data.update.UpdateCheckResult.FallbackAvailable -> {
                        val skipped = !manual && !forceShowDialog && result.github.version == settings.skippedUpdateVersion
                        st.copy(
                            updateChecking = false,
                            backendUpdate = null,
                            fallbackUpdate = result.github,
                            updateDialogVisible = !skipped,
                            updateHint = if (manual && skipped) "发现新版本 ${result.github.version}" else null,
                            updateHintError = false,
                        )
                    }
                    is com.fengkao.timetable.data.update.UpdateCheckResult.FallbackUpToDate -> {
                        st.copy(
                            updateChecking = false,
                            backendUpdate = null,
                            fallbackUpdate = null,
                            updateDialogVisible = false,
                            updateHint = if (manual) "已是最新版本 $versionName" else null,
                            updateHintError = false,
                        )
                    }
                    is com.fengkao.timetable.data.update.UpdateCheckResult.Error -> {
                        st.copy(
                            updateChecking = false,
                            updateHint = if (manual) result.message else null,
                            updateHintError = manual,
                        )
                    }
                }
            }
        }
    }

    /** 冷启动异步检查（每次进程冷启动检查一次）。 */
    fun launchCheckUpdate() {
        if (initialLaunchCheckDone) return
        initialLaunchCheckDone = true
        checkUpdate(manual = false)
    }

    /** 回到前台时调用：刷新安装权限状态、补报未完成统计、且距上次检查 ≥ 6 小时则自动检查更新。 */
    fun onAppForegrounded() {
        container.apkDownloadManager.refreshInstallPermissionState()
        viewModelScope.launch {
            runCatching { container.downloadStatsReporter.flushPending() }
            if (!initialLaunchCheckDone) return@launch
            val s = container.settings.first()
            val now = System.currentTimeMillis()
            if (now - s.lastUpdateCheckAt >= FOREGROUND_CHECK_INTERVAL_MS) {
                checkUpdate(manual = false)
            }
        }
    }

    /** 打开更新弹窗（来自关于页点击或下载进度/就绪通知点击）。 */
    fun openUpdateDialog() {
        container.apkDownloadManager.bringToForeground()
        val activeDownload = container.apkDownloadManager.state.value
        val recoveredFromDownload = when (activeDownload) {
            is com.fengkao.timetable.data.update.ApkDownloadState.Downloading ->
                com.fengkao.timetable.data.update.UpdateCheckResult.Available(
                    activeDownload.release, activeDownload.forceUpdate, 0, activeDownload.apiBase, null,
                )
            is com.fengkao.timetable.data.update.ApkDownloadState.Verifying ->
                com.fengkao.timetable.data.update.UpdateCheckResult.Available(
                    activeDownload.release, activeDownload.forceUpdate, 0, activeDownload.apiBase, null,
                )
            is com.fengkao.timetable.data.update.ApkDownloadState.ReadyToInstall ->
                com.fengkao.timetable.data.update.UpdateCheckResult.Available(
                    activeDownload.release, activeDownload.forceUpdate, 0, activeDownload.apiBase, null,
                )
            is com.fengkao.timetable.data.update.ApkDownloadState.Paused ->
                com.fengkao.timetable.data.update.UpdateCheckResult.Available(
                    activeDownload.release, activeDownload.forceUpdate, 0, activeDownload.apiBase, null,
                )
            is com.fengkao.timetable.data.update.ApkDownloadState.Error ->
                com.fengkao.timetable.data.update.UpdateCheckResult.Available(
                    activeDownload.release, activeDownload.forceUpdate, 0, activeDownload.apiBase, null,
                )
            com.fengkao.timetable.data.update.ApkDownloadState.Idle -> null
        }
        _state.update { st ->
            val targetBackend = st.backendUpdate ?: recoveredFromDownload
            if (targetBackend != null || st.fallbackUpdate != null) {
                st.copy(backendUpdate = targetBackend, updateDialogVisible = true)
            } else {
                st
            }
        }
        if (_state.value.backendUpdate == null && _state.value.fallbackUpdate == null) {
            checkUpdate(manual = true)
        }
    }

    /** 关闭可选更新弹窗：同版本 24 小时内不再自动弹窗，手动检查可再次显示。 */
    fun dismissUpdatePrompt() {
        val current = _state.value.backendUpdate
        if (current?.forceUpdate == true) return
        _state.update { it.copy(updateDialogVisible = false) }
        if (current != null) {
            viewModelScope.launch {
                runCatching { container.settings.recordDismissedUpdate(current.release.versionCode) }
            }
        }
    }

    /** GitHub 降级通道「这个版本不再提示」 */
    fun skipUpdateVersion(version: String) {
        _state.update { it.copy(updateDialogVisible = false) }
        viewModelScope.launch { runCatching { container.settings.skipUpdateVersion(version) } }
    }

    fun startUpdateDownload() {
        val update = _state.value.backendUpdate ?: return
        container.apkDownloadManager.startOrResume(
            release = update.release,
            apiBase = update.apiBase,
            forceUpdate = update.forceUpdate,
            onReleaseRevoked404 = {
                viewModelScope.launch {
                    checkUpdate(manual = false, forceShowDialog = true)
                }
            },
        )
    }

    fun pauseUpdateDownload() = container.apkDownloadManager.pause()

    fun moveUpdateDownloadToBackground() {
        if (_state.value.backendUpdate?.forceUpdate == true) return
        container.apkDownloadManager.moveToBackground()
        _state.update { it.copy(updateDialogVisible = false) }
    }

    fun installDownloadedApk(context: android.content.Context) {
        val ready = container.apkDownloadManager.state.value as? com.fengkao.timetable.data.update.ApkDownloadState.ReadyToInstall
            ?: return
        val res = com.fengkao.timetable.data.update.ApkInstaller.launchInstall(context, ready.apkFile)
        container.apkDownloadManager.markInstallResult(res)
    }

    fun openInstallPermissionSettings(context: android.content.Context) {
        com.fengkao.timetable.data.update.ApkInstaller.openInstallPermissionSettings(context)
    }

    fun setDebugApiBaseOverride(url: String) = viewModelScope.launch {
        container.settings.setDebugApiBaseOverride(url)
        reloadSettings()
    }

    companion object {
        private const val FOREGROUND_CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000L
        private const val OPTIONAL_DISMISS_COOLDOWN_MS = 24L * 60 * 60 * 1000L
    }

    /** 保存校园服务自定义排序（乐观更新 UI + 持久化到 DataStore）。 */
    fun setServiceOrder(order: List<String>) {
        val cleaned = order.distinct()
        _state.update { it.copy(settings = it.settings.copy(serviceOrder = cleaned)) }
        viewModelScope.launch { container.settings.setServiceOrder(cleaned) }
    }
}
