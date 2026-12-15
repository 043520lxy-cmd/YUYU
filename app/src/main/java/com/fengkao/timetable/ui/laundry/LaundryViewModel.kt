package com.fengkao.timetable.ui.laundry

import android.app.Activity
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alipay.sdk.app.PayTask
import com.fengkao.timetable.TimetableApp
import com.fengkao.timetable.data.laundry.LaundryAddOn
import com.fengkao.timetable.data.laundry.LaundryAuthState
import com.fengkao.timetable.data.laundry.LaundryBuilding
import com.fengkao.timetable.data.laundry.LaundryCategorySnapshot
import com.fengkao.timetable.data.laundry.LaundryCombinedOrderDetail
import com.fengkao.timetable.data.laundry.LaundryDevice
import com.fengkao.timetable.data.laundry.LaundryDeviceContent
import com.fengkao.timetable.data.laundry.LaundryDeviceStatus
import com.fengkao.timetable.data.laundry.LaundryDeviceType
import com.fengkao.timetable.data.laundry.LaundryMode
import com.fengkao.timetable.data.laundry.LaundryOrder
import com.fengkao.timetable.data.laundry.LaundryOrderStatus
import com.fengkao.timetable.data.laundry.LaundryPaymentChannel
import com.fengkao.timetable.data.laundry.LaundryReminderPrefs
import com.fengkao.timetable.data.laundry.LaundryReminderScheduler
import com.fengkao.timetable.data.laundry.LaundryReservation
import com.fengkao.timetable.data.laundry.LaundryRoom
import com.fengkao.timetable.data.laundry.LaundrySessionExpiredException
import com.fengkao.timetable.data.laundry.XiaolianOrderCreateRequest
import com.fengkao.timetable.widget.ServiceOperationGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LaundryCategoryUiState(
    val type: LaundryDeviceType = LaundryDeviceType.WASHER,
    val buildings: List<LaundryBuilding> = emptyList(),
    val activeBuilding: LaundryBuilding? = null,
    val rooms: List<LaundryRoom> = emptyList(),
    val selectedRoomId: Long = 0L,
    val devices: List<LaundryDevice> = emptyList(),
    val freeNum: Int = 0,
    val deviceNum: Int = 0,
    val page: Int = 1,
    val hasMore: Boolean = false,
    val loading: Boolean = false,
    val refreshing: Boolean = false,
)

data class LaundryVerifyCodePrompt(
    val expectedCode: String,
    val isPostPay: Boolean,
    val targetOrderId: String? = null,
)

data class LaundryUiState(
    val authState: LaundryAuthState = LaundryAuthState(),
    val devices: List<LaundryDevice> = emptyList(),
    val orders: List<LaundryOrder> = emptyList(),
    val orderPage: Int = 1,
    val hasMoreOrders: Boolean = true,
    val reminderPrefs: LaundryReminderPrefs = LaundryReminderPrefs(),
    val categoryState: LaundryCategoryUiState = LaundryCategoryUiState(),
    val activeDeviceContent: LaundryDeviceContent? = null,
    val activeDeviceLoading: Boolean = false,
    val activeOrderDetail: LaundryCombinedOrderDetail? = null,
    val activePaymentChannels: List<LaundryPaymentChannel> = emptyList(),
    val activeOrderLoading: Boolean = false,
    val verifyCodePrompt: LaundryVerifyCodePrompt? = null,
    val preOrderVerifiedDeviceId: String? = null,
    val postPayVerifiedOrderId: String? = null,
    val nowMillis: Long = System.currentTimeMillis(),
    val busy: Boolean = false,
    val ordersRefreshing: Boolean = false,
    val orderDetailRefreshing: Boolean = false,
    val accountRefreshing: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
) {
    val loggedIn: Boolean get() = authState.loggedIn

    val runningOrders: List<LaundryOrder>
        get() = orders.filter { it.isRunningAt(nowMillis) }

    val primaryRunningOrder: LaundryOrder?
        get() = runningOrders.minByOrNull { it.expectedFinishAtMillis ?: Long.MAX_VALUE }
}

class LaundryViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as TimetableApp
    private val repository = app.container.laundry

    private val _state = MutableStateFlow(LaundryUiState())
    val state = _state.asStateFlow()
    private var categoryLoadJob: Job? = null

    init {
        observeStore()
        startTicker()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { LaundryReminderScheduler.reschedule(app, repository.store) }
        }
    }

    private fun observeStore() {
        viewModelScope.launch {
            combine(
                repository.authStateFlow,
                repository.devicesFlow,
                repository.ordersFlow,
                repository.reminderPrefsFlow,
            ) { auth, devices, orders, prefs ->
                StoreSnap(auth, devices, orders, prefs)
            }.flowOn(Dispatchers.IO).collectLatest { snap ->
                _state.update { prev ->
                    prev.copy(
                        authState = snap.auth,
                        devices = snap.devices,
                        orders = snap.orders,
                        reminderPrefs = snap.prefs,
                        nowMillis = System.currentTimeMillis(),
                    )
                }
            }
        }
    }

    private fun startTicker() {
        viewModelScope.launch {
            var lastOvertimePollAt = 0L
            while (isActive) {
                delay(1_000L)
                val now = System.currentTimeMillis()
                val current = _state.value
                val hasRunning = current.orders.any { it.status == LaundryOrderStatus.RUNNING } ||
                    current.devices.any { it.status == LaundryDeviceStatus.RUNNING } ||
                    current.categoryState.devices.any { it.status == LaundryDeviceStatus.RUNNING } ||
                    current.activeOrderDetail?.order?.status == LaundryOrderStatus.RUNNING
                if (!hasRunning) continue
                _state.update { it.copy(nowMillis = now) }

                val overtimeActiveOrderId = current.activeOrderDetail?.order
                    ?.takeIf { it.isCountdownEndedAt(now) }
                    ?.orderId
                val hasOvertimeOrder = current.loggedIn && (
                    overtimeActiveOrderId != null ||
                        current.orders.any { it.isCountdownEndedAt(now) }
                    )
                if (hasOvertimeOrder && now - lastOvertimePollAt >= 30_000L) {
                    lastOvertimePollAt = now
                    viewModelScope.launch(Dispatchers.IO) {
                        if (overtimeActiveOrderId != null) {
                            runCatching {
                                val detail = repository.loadCombinedOrderDetail(overtimeActiveOrderId)
                                _state.update { s ->
                                    if (s.activeOrderDetail?.order?.orderId == overtimeActiveOrderId) {
                                        s.copy(activeOrderDetail = detail)
                                    } else s
                                }
                            }
                        }
                        runCatching { repository.refreshOrders(page = 1) }
                    }
                }
            }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null, isError = false) }
    }

    fun showMessage(text: String, isError: Boolean = false) {
        _state.update { it.copy(message = text, isError = isError) }
    }

    fun dismissVerifyPrompt() {
        _state.update { it.copy(verifyCodePrompt = null) }
    }

    // ---------------- 账号 ----------------

    fun login(mobile: String, password: String, onSuccess: () -> Unit = {}) {
        val cleanMobile = mobile.filter(Char::isDigit).take(11)
        if (cleanMobile.length != 11) {
            showMessage("请输入 11 位手机号", isError = true)
            return
        }
        if (password.isBlank()) {
            showMessage("请输入登录密码", isError = true)
            return
        }
        runAction {
            withContext(Dispatchers.IO) { repository.login(cleanMobile, password) }
            showMessage("登录成功")
            onSuccess()
        }
    }

    fun refreshHomeIfLoggedIn() {
        if (!_state.value.loggedIn) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.refreshAccount() }
            runCatching { repository.refreshOrders(page = 1) }
        }
    }

    fun refreshAccount() {
        if (!_state.value.loggedIn || _state.value.accountRefreshing) return
        _state.update { it.copy(accountRefreshing = true) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    repository.refreshAccount()
                    runCatching { repository.refreshOrders(page = 1) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleError(e)
            } finally {
                _state.update { it.copy(accountRefreshing = false) }
            }
        }
    }

    fun logout() {
        runAction {
            withContext(Dispatchers.IO) { repository.logout() }
            _state.update {
                it.copy(
                    categoryState = LaundryCategoryUiState(),
                    activeDeviceContent = null,
                    activeOrderDetail = null,
                    activePaymentChannels = emptyList(),
                )
            }
            showMessage("已退出登录")
        }
    }

    // ---------------- 楼栋 / 房间 / 设备列表 ----------------

    fun loadCategory(
        type: LaundryDeviceType,
        overrideBuildingId: Long? = null,
        roomId: Long = 0L,
        fromPullRefresh: Boolean = false,
    ) {
        categoryLoadJob?.cancel()
        if (!_state.value.loggedIn) {
            _state.update { it.copy(categoryState = LaundryCategoryUiState(type = type)) }
            return
        }
        _state.update { prev ->
            val current = prev.categoryState
            val switchingType = current.type != type
            val nextCategory = if (switchingType) {
                // 切换设备品类（洗衣/干衣/洗鞋）时立即清空旧品类的楼栋、房间与设备列表，避免闪现旧列表
                LaundryCategoryUiState(type = type, loading = true, refreshing = false)
            } else {
                val switchingBuilding = overrideBuildingId != null && overrideBuildingId != current.activeBuilding?.id
                current.copy(
                    type = type,
                    activeBuilding = if (switchingBuilding) {
                        current.buildings.firstOrNull { it.id == overrideBuildingId } ?: current.activeBuilding
                    } else current.activeBuilding,
                    selectedRoomId = if (switchingBuilding) 0L else roomId,
                    loading = true,
                    refreshing = fromPullRefresh && !switchingBuilding,
                )
            }
            prev.copy(categoryState = nextCategory)
        }
        categoryLoadJob = viewModelScope.launch {
            try {
                val snap: LaundryCategorySnapshot = withContext(Dispatchers.IO) {
                    repository.loadCategorySnapshot(type, overrideBuildingId, roomId)
                }
                _state.update { prev ->
                    if (prev.categoryState.type != type) return@update prev
                    prev.copy(
                        categoryState = LaundryCategoryUiState(
                            type = snap.type,
                            buildings = snap.buildings,
                            activeBuilding = snap.activeBuilding,
                            rooms = snap.rooms,
                            selectedRoomId = snap.selectedRoomId,
                            devices = snap.devices,
                            freeNum = snap.freeNum,
                            deviceNum = snap.deviceNum,
                            page = snap.page,
                            hasMore = snap.hasMore,
                            loading = false,
                            refreshing = false,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleError(e)
                _state.update { prev ->
                    if (prev.categoryState.type != type) prev
                    else prev.copy(categoryState = prev.categoryState.copy(loading = false, refreshing = false))
                }
            }
        }
    }

    fun loadMoreCategoryDevices() {
        val cat = _state.value.categoryState
        val building = cat.activeBuilding ?: return
        if (cat.loading || !cat.hasMore) return
        val nextPage = cat.page + 1
        _state.update { it.copy(categoryState = it.categoryState.copy(loading = true)) }
        viewModelScope.launch {
            try {
                val pageResult = withContext(Dispatchers.IO) {
                    repository.loadDevicesPage(
                        type = cat.type,
                        buildingId = building.id,
                        buildingName = building.name,
                        roomId = cat.selectedRoomId,
                        page = nextPage,
                    )
                }
                _state.update { state ->
                    val merged = (state.categoryState.devices + pageResult.devices).distinctBy { it.deviceId }
                    state.copy(
                        categoryState = state.categoryState.copy(
                            devices = merged,
                            freeNum = pageResult.freeNum,
                            deviceNum = pageResult.deviceNum,
                            page = nextPage,
                            hasMore = pageResult.devices.size >= com.fengkao.timetable.data.laundry.LaundryRepository.DEVICE_PAGE_SIZE &&
                                merged.size < pageResult.deviceNum,
                            loading = false,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleError(e)
                _state.update { it.copy(categoryState = it.categoryState.copy(loading = false)) }
            }
        }
    }

    // ---------------- 扫码与设备模式详情 ----------------

    fun openDeviceFromList(device: LaundryDevice, onReady: () -> Unit) {
        if (!device.canSelectFromList) {
            showMessage("该设备当前不支持列表选用，请现场扫码使用", isError = true)
            return
        }
        loadDeviceContent(device.deviceId, device.type, LaundryReservation.LIST_SELECT, onReady)
    }

    fun handleQrScan(rawQr: String, onReady: () -> Unit) {
        if (!_state.value.loggedIn) {
            showMessage("请先在右上角「我的」中登录账号", isError = true)
            return
        }
        runAction {
            _state.update { it.copy(activeDeviceLoading = true, preOrderVerifiedDeviceId = null) }
            val result = withContext(Dispatchers.IO) { repository.resolveQrAndLoadContent(rawQr) }
            _state.update {
                it.copy(
                    activeDeviceContent = result.content,
                    activeDeviceLoading = false,
                )
            }
            if (result.resolveInfo.changeSchool) {
                showMessage("检测到跨校区设备，请核对位置后下单")
            }
            onReady()
        }
    }

    fun loadDeviceContent(
        deviceId: String,
        deviceType: LaundryDeviceType,
        reservation: Int,
        onReady: () -> Unit = {},
    ) {
        _state.update { it.copy(activeDeviceLoading = true, preOrderVerifiedDeviceId = null) }
        viewModelScope.launch {
            try {
                val content = withContext(Dispatchers.IO) {
                    repository.loadDeviceContent(deviceId, deviceType, reservation)
                }
                _state.update { it.copy(activeDeviceContent = content, activeDeviceLoading = false) }
                onReady()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(activeDeviceLoading = false) }
                handleError(e)
            }
        }
    }

    // ---------------- 验证码 & 下单 ----------------

    fun requestPreOrderVerifyCode(deviceId: String) {
        runAction {
            val code = withContext(Dispatchers.IO) { repository.requestPreOrderVerifyCode(deviceId) }
            _state.update {
                it.copy(
                    verifyCodePrompt = LaundryVerifyCodePrompt(
                        expectedCode = code,
                        isPostPay = false,
                    ),
                )
            }
        }
    }

    fun submitVerifyCodeInput(input: String, onVerified: () -> Unit = {}) {
        val prompt = _state.value.verifyCodePrompt ?: return
        if (input.trim().equals(prompt.expectedCode.trim(), ignoreCase = true)) {
            _state.update {
                it.copy(
                    verifyCodePrompt = null,
                    preOrderVerifiedDeviceId = if (!prompt.isPostPay) it.activeDeviceContent?.deviceId else it.preOrderVerifiedDeviceId,
                    postPayVerifiedOrderId = if (prompt.isPostPay) prompt.targetOrderId else it.postPayVerifiedOrderId,
                )
            }
            showMessage("设备验证码核对通过")
            onVerified()
        } else {
            showMessage("验证码不匹配，请核对机器屏幕显示", isError = true)
        }
    }

    fun createOrder(
        content: LaundryDeviceContent,
        mode: LaundryMode,
        cleanSelfMode: LaundryMode? = null,
        dryMinutes: Int? = null,
        addOns: List<LaundryAddOn> = emptyList(),
        onCreated: (String) -> Unit,
    ) {
        if (content.requiresPreOrderVerifyCode && _state.value.preOrderVerifiedDeviceId != content.deviceId) {
            requestPreOrderVerifyCode(content.deviceId)
            return
        }
        runAction {
            val detail = withContext(Dispatchers.IO) {
                repository.createOrder(
                    XiaolianOrderCreateRequest(
                        deviceId = content.deviceId,
                        deviceType = content.deviceType,
                        mode = mode,
                        reservation = content.reservation,
                        cleanSelfMode = cleanSelfMode,
                        dryMinutes = dryMinutes,
                        addOns = addOns,
                    ),
                )
            }
            val channels = if (detail.platformStatus == LaundryOrderStatus.PENDING_PAY) {
                runCatching { withContext(Dispatchers.IO) { repository.loadPaymentChannels(detail.order.orderId) } }
                    .getOrDefault(emptyList())
            } else emptyList()

            _state.update {
                it.copy(
                    activeOrderDetail = detail,
                    activePaymentChannels = channels,
                    postPayVerifiedOrderId = null,
                )
            }
            onCreated(detail.order.orderId)
        }
    }

    // ---------------- 订单列表、详情、支付与启动 ----------------

    fun refreshOrders(append: Boolean = false, fromPullRefresh: Boolean = false) {
        if (!_state.value.loggedIn) return
        val nextPage = if (append) _state.value.orderPage + 1 else 1
        if (fromPullRefresh) {
            _state.update { it.copy(ordersRefreshing = true) }
        }
        runAction {
            try {
                val list = withContext(Dispatchers.IO) { repository.refreshOrders(page = nextPage, append = append) }
                _state.update {
                    it.copy(
                        orderPage = nextPage,
                        hasMoreOrders = list.size >= com.fengkao.timetable.data.laundry.LaundryRepository.ORDER_PAGE_SIZE,
                    )
                }
            } finally {
                if (fromPullRefresh) _state.update { it.copy(ordersRefreshing = false) }
            }
        }
    }

    fun loadOrderDetail(orderId: String, fromPullRefresh: Boolean = false) {
        _state.update {
            it.copy(
                activeOrderLoading = !fromPullRefresh,
                orderDetailRefreshing = fromPullRefresh,
            )
        }
        viewModelScope.launch {
            try {
                val detail = withContext(Dispatchers.IO) { repository.loadCombinedOrderDetail(orderId) }
                val channels = if (detail.platformStatus == LaundryOrderStatus.PENDING_PAY) {
                    runCatching { withContext(Dispatchers.IO) { repository.loadPaymentChannels(orderId) } }
                        .getOrDefault(emptyList())
                } else emptyList()
                _state.update {
                    it.copy(
                        activeOrderDetail = detail,
                        activePaymentChannels = channels,
                        activeOrderLoading = false,
                        orderDetailRefreshing = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(activeOrderLoading = false, orderDetailRefreshing = false) }
                handleError(e)
            }
        }
    }

    fun payZero(orderId: String) {
        runAction {
            val detail = withContext(Dispatchers.IO) { repository.payZero(orderId) }
            _state.update { it.copy(activeOrderDetail = detail, activePaymentChannels = emptyList()) }
            showMessage("零元订单已确认，请核对后启动设备")
        }
    }

    fun payWithBalance(orderId: String, amountFen: Int) {
        runAction {
            val detail = withContext(Dispatchers.IO) { repository.payWithBalance(orderId, amountFen) }
            _state.update { it.copy(activeOrderDetail = detail, activePaymentChannels = emptyList()) }
            showMessage("余额支付成功，请确认后启动设备")
        }
    }

    fun payWithAlipay(activity: Activity, orderId: String, amountFen: Int) {
        runAction {
            val prepared = withContext(Dispatchers.IO) {
                repository.prepareAlipay(
                    orderId = orderId,
                    amountFen = amountFen,
                    knownChannels = _state.value.activePaymentChannels,
                )
            }
            val sdkResult = withContext(Dispatchers.IO) {
                PayTask(activity).payV2(prepared.reqArgs, true)
            }
            val resultStatus = sdkResult["resultStatus"].orEmpty()
            val memo = sdkResult["memo"].orEmpty()
            val result = sdkResult["result"].orEmpty()

            val detail = withContext(Dispatchers.IO) {
                repository.finishAlipayAndQueryOrder(
                    orderId = orderId,
                    fundsId = prepared.fundsId,
                    resultStatus = resultStatus,
                    memo = memo,
                    result = result,
                )
            }
            val channels = if (detail.platformStatus == LaundryOrderStatus.PENDING_PAY) {
                runCatching { withContext(Dispatchers.IO) { repository.loadPaymentChannels(orderId) } }
                    .getOrDefault(emptyList())
            } else emptyList()
            _state.update { it.copy(activeOrderDetail = detail, activePaymentChannels = channels) }

            when {
                detail.platformStatus == LaundryOrderStatus.PAID || detail.platformStatus == LaundryOrderStatus.RUNNING ->
                    showMessage("支付宝付款已确认，请点击「确认启动设备」")
                resultStatus == "9000" || resultStatus == "8000" ->
                    showMessage("支付宝已返回成功，正在等待平台确认，请下拉刷新查单")
                resultStatus == "6001" ->
                    showMessage("已取消支付宝支付")
                resultStatus == "6002" ->
                    showMessage("支付宝网络连接异常，请先刷新查单确认是否扣款", isError = true)
                else ->
                    showMessage(memo.ifBlank { "支付结果已同步，请刷新查单确认" })
            }
        }
    }

    fun cancelPendingOrder(orderId: String) {
        runAction {
            val detail = withContext(Dispatchers.IO) { repository.cancelPendingOrder(orderId) }
            _state.update { it.copy(activeOrderDetail = detail, activePaymentChannels = emptyList()) }
            showMessage("订单已取消")
        }
    }

    fun requestPostPayVerifyCode(orderId: String) {
        runAction {
            val code = withContext(Dispatchers.IO) { repository.requestPostPayVerifyCode(orderId) }
            _state.update {
                it.copy(
                    verifyCodePrompt = LaundryVerifyCodePrompt(
                        expectedCode = code,
                        isPostPay = true,
                        targetOrderId = orderId,
                    ),
                )
            }
        }
    }

    fun confirmOpenDevice(orderId: String) {
        val current = _state.value.activeOrderDetail
        if (current != null && current.requiresPostPayVerifyCode && _state.value.postPayVerifiedOrderId != orderId) {
            requestPostPayVerifyCode(orderId)
            return
        }
        runAction {
            val updated = withContext(Dispatchers.IO) { repository.openDevice(orderId) }
            _state.update { it.copy(activeOrderDetail = updated) }
            showMessage("启动指令已下发，请结合现场机器确认运行")
        }
    }

    // ---------------- 提醒设置 ----------------

    fun toggleOrderReminder(orderId: String, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.toggleOrderReminder(orderId, enabled)
            withContext(Dispatchers.Main) {
                showMessage(if (enabled) "已开启完成提醒" else "已关闭该订单提醒")
            }
        }
    }

    fun updateReminderPrefs(prefs: LaundryReminderPrefs) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateReminderPrefs(prefs)
        }
    }

    private fun runAction(block: suspend () -> Unit) {
        if (_state.value.busy) return
        if (!ServiceOperationGate.laundry.tryLock()) {
            showMessage("操作进行中，请稍候", isError = true)
            return
        }
        _state.update { it.copy(busy = true, message = null, isError = false) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleError(e)
            } finally {
                _state.update { it.copy(busy = false, activeDeviceLoading = false) }
                ServiceOperationGate.laundry.unlock()
            }
        }
    }

    private fun handleError(e: Exception) {
        if (e is LaundrySessionExpiredException) {
            _state.update {
                it.copy(
                    activeDeviceContent = null,
                    activeOrderDetail = null,
                    activePaymentChannels = emptyList(),
                )
            }
        }
        showMessage(
            when (e) {
                is java.net.UnknownHostException -> "无法连接洗衣服务，请检查网络"
                is java.net.SocketTimeoutException -> "请求超时，请先刷新查单确认状态"
                else -> e.message ?: "操作失败，请重试"
            },
            isError = true,
        )
    }

    private data class StoreSnap(
        val auth: LaundryAuthState,
        val devices: List<LaundryDevice>,
        val orders: List<LaundryOrder>,
        val prefs: LaundryReminderPrefs,
    )
}
