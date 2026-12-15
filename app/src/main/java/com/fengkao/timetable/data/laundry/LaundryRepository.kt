package com.fengkao.timetable.data.laundry

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class LaundryCategorySnapshot(
    val type: LaundryDeviceType,
    val buildings: List<LaundryBuilding>,
    val activeBuilding: LaundryBuilding?,
    val rooms: List<LaundryRoom>,
    val selectedRoomId: Long,
    val devices: List<LaundryDevice>,
    val freeNum: Int,
    val deviceNum: Int,
    val page: Int,
    val hasMore: Boolean,
)

data class LaundryQrOpenResult(
    val resolveInfo: LaundryQrResolveInfo,
    val content: LaundryDeviceContent,
    val parsed: LaundryQrParseResult,
)

/**
 * 校园洗衣业务仓库：
 * 串联智慧笑联账号、楼栋/房间/设备、扫码、下单、支付、验证码校验、设备启动与完工提醒。
 */
class LaundryRepository(
    val store: LaundryStore,
    val api: XiaolianApi = XiaolianApi(store),
    private val onRemindersChanged: (() -> Unit)? = null,
    private val onReminderEvent: ((LaundryOrder, LaundryReminderKind) -> Unit)? = null,
) {
    private val reminderCheckMutex = Mutex()
    val devicesFlow: Flow<List<LaundryDevice>> = store.devicesFlow
    val ordersFlow: Flow<List<LaundryOrder>> = store.ordersFlow
    val reminderPrefsFlow: Flow<LaundryReminderPrefs> = store.reminderPrefsFlow
    val authStateFlow: Flow<LaundryAuthState> = store.authStateFlow

    suspend fun login(mobile: String, password: String): LaundryAuthState {
        val loginRes = api.login(mobile, password)
        val profile = runCatching { api.fetchUserProfile() }.getOrElse {
            LaundryAuthState(
                loggedIn = true,
                nickName = loginRes.nickName,
                mobile = loginRes.mobile,
                schoolName = loginRes.schoolName,
                schoolId = loginRes.schoolId,
                campusId = loginRes.campusId,
            )
        }
        val (balance, frozen) = runCatching { api.fetchBalance() }.getOrDefault(0L to 0L)
        val fullState = profile.copy(
            loggedIn = true,
            mobile = profile.mobile.ifBlank { mobile },
            balanceCents = balance,
            frozenCents = frozen,
        )
        store.saveAuthState(fullState)
        onRemindersChanged?.invoke()
        runCatching { refreshOrders(page = 1) }
        return fullState
    }

    suspend fun refreshAccount(): LaundryAuthState {
        val profile = api.fetchUserProfile()
        val (balance, frozen) = runCatching { api.fetchBalance() }.getOrDefault(0L to 0L)
        val updated = profile.copy(
            loggedIn = true,
            balanceCents = balance,
            frozenCents = frozen,
        )
        store.saveAuthState(updated)
        onRemindersChanged?.invoke()
        return updated
    }

    suspend fun logout() {
        store.clearSession()
        onRemindersChanged?.invoke()
    }

    suspend fun loadCategorySnapshot(
        type: LaundryDeviceType,
        overrideBuildingId: Long? = null,
        roomId: Long = 0L,
    ): LaundryCategorySnapshot {
        var auth = store.authState()
        if (auth.schoolId <= 0L) {
            auth = refreshAccount()
        }
        val defaultBuilding = runCatching { api.fetchDefaultBuilding(type) }.getOrNull()
        val schoolBuildings = if (auth.schoolId > 0L) {
            runCatching { api.fetchBuildings(auth.schoolId, auth.campusId, type) }.getOrDefault(emptyList())
        } else emptyList()

        val buildings = buildList {
            if (defaultBuilding != null && schoolBuildings.none { it.id == defaultBuilding.id }) {
                add(defaultBuilding)
            }
            addAll(schoolBuildings)
        }

        val savedId = overrideBuildingId ?: store.selectedBuildingId(type) ?: defaultBuilding?.id
        val activeBuilding = buildings.firstOrNull { it.id == savedId }
            ?: defaultBuilding
            ?: buildings.firstOrNull()

        if (activeBuilding != null) {
            store.saveSelectedBuildingId(type, activeBuilding.id)
        }

        val rooms = if (activeBuilding != null && auth.schoolId > 0L) {
            runCatching {
                api.fetchRooms(
                    schoolId = auth.schoolId,
                    campusId = auth.campusId,
                    buildingId = activeBuilding.id,
                    type = type,
                )
            }.getOrDefault(emptyList())
        } else emptyList()

        val pageResult = if (activeBuilding != null) {
            api.fetchDevices(
                type = type,
                buildingId = activeBuilding.id,
                roomId = roomId,
                buildingName = activeBuilding.name,
                page = 1,
                size = DEVICE_PAGE_SIZE,
            )
        } else {
            LaundryDevicePage(emptyList(), 0, 0)
        }

        replaceCachedCategoryDevices(type, pageResult.devices)
        return LaundryCategorySnapshot(
            type = type,
            buildings = buildings,
            activeBuilding = activeBuilding,
            rooms = rooms,
            selectedRoomId = roomId,
            devices = pageResult.devices,
            freeNum = pageResult.freeNum,
            deviceNum = pageResult.deviceNum,
            page = 1,
            hasMore = pageResult.devices.size >= DEVICE_PAGE_SIZE && pageResult.devices.size < pageResult.deviceNum,
        )
    }

    suspend fun loadDevicesPage(
        type: LaundryDeviceType,
        buildingId: Long,
        buildingName: String,
        roomId: Long,
        page: Int,
    ): LaundryDevicePage {
        val result = api.fetchDevices(
            type = type,
            buildingId = buildingId,
            roomId = roomId,
            buildingName = buildingName,
            page = page,
            size = DEVICE_PAGE_SIZE,
        )
        if (page == 1) {
            replaceCachedCategoryDevices(type, result.devices)
        }
        return result
    }

    suspend fun resolveQrAndLoadContent(rawQr: String): LaundryQrOpenResult {
        val parsed = LaundryQrParser.parse(rawQr)
            ?: throw IllegalArgumentException("无法识别该设备二维码")
        val info = api.resolveQrDevice(parsed)
        val content = api.fetchDeviceContent(
            deviceId = info.deviceId,
            deviceType = info.deviceType,
            reservation = LaundryReservation.QR_SCAN,
        )
        return LaundryQrOpenResult(
            resolveInfo = info,
            content = content,
            parsed = parsed,
        )
    }

    suspend fun loadDeviceContent(
        deviceId: String,
        deviceType: LaundryDeviceType,
        reservation: Int,
    ): LaundryDeviceContent = api.fetchDeviceContent(deviceId, deviceType, reservation)

    suspend fun requestPreOrderVerifyCode(deviceId: String): String =
        api.requestPreOrderVerifyCode(deviceId)

    suspend fun createOrder(req: XiaolianOrderCreateRequest): LaundryCombinedOrderDetail {
        val orderId = api.generateOrder(req)
        val detail = loadCombinedOrderDetail(orderId)
        runCatching { refreshOrders(page = 1) }
        return detail
    }

    suspend fun loadPaymentChannels(orderId: String): List<LaundryPaymentChannel> =
        api.fetchPaymentChannels(orderId)

    suspend fun payZero(orderId: String): LaundryCombinedOrderDetail {
        api.balancePayZero(orderId)
        runCatching { refreshAccount() }
        return loadCombinedOrderDetail(orderId)
    }

    suspend fun payWithBalance(orderId: String, amountFen: Int): LaundryCombinedOrderDetail {
        api.balancePay(orderId, amountFen)
        runCatching { refreshAccount() }
        return loadCombinedOrderDetail(orderId)
    }

    suspend fun prepareAlipay(
        orderId: String,
        amountFen: Int,
        knownChannels: List<LaundryPaymentChannel> = emptyList(),
    ): LaundryAlipayPrepared {
        require(amountFen > 0) { "应付金额无效，请刷新查单后重试" }
        val channels = knownChannels.ifEmpty {
            runCatching { api.fetchPaymentChannels(orderId) }.getOrDefault(emptyList())
        }
        val alipayChannel = channels.firstOrNull { it.isAlipay }
        if (alipayChannel != null && !alipayChannel.isAlipayAppSupported) {
            throw LaundryApiException("当前订单支付宝渠道暂不可用（状态=${alipayChannel.status}，跳转=${alipayChannel.jumpType}）")
        }
        val fundsId = api.createAlipayFundsOrder(orderId, amountFen)
        val reqArgs = api.fetchAlipayReqArgs(fundsId)
        if (!XiaolianApi.verifyAlipayReqArgsAmount(reqArgs, amountFen)) {
            throw LaundryApiException("支付宝签名金额与应付金额不一致，已取消本次拉起")
        }
        return LaundryAlipayPrepared(
            orderId = orderId,
            fundsId = fundsId,
            amountFen = amountFen,
            reqArgs = reqArgs,
        )
    }

    suspend fun finishAlipayAndQueryOrder(
        orderId: String,
        fundsId: String,
        resultStatus: String,
        memo: String,
        result: String,
    ): LaundryCombinedOrderDetail {
        runCatching { api.parseAlipayRespResult(fundsId, resultStatus, memo, result) }
        runCatching { refreshAccount() }
        val detail = loadCombinedOrderDetail(orderId)
        runCatching { refreshOrders(page = 1) }
        return detail
    }

    suspend fun cancelPendingOrder(orderId: String): LaundryCombinedOrderDetail {
        val current = api.fetchCombinedOrderDetail(orderId)
        if (current.platformStatus != LaundryOrderStatus.PENDING_PAY) {
            throw LaundryApiException("仅待付款订单支持手动取消")
        }
        val ok = api.cancelPendingOrder(orderId)
        if (!ok) throw LaundryApiException("取消订单未成功，请刷新后核对")
        val updated = loadCombinedOrderDetail(orderId)
        runCatching { refreshOrders(page = 1) }
        return updated
    }

    suspend fun requestPostPayVerifyCode(orderId: String): String =
        api.requestPostPayVerifyCode(orderId)

    suspend fun openDevice(orderId: String): LaundryCombinedOrderDetail {
        val before = api.fetchCombinedOrderDetail(orderId)
        if (!before.bothSidesPaid) {
            throw LaundryApiException(
                "两侧订单状态未同步为已支付（平台：${before.platformStatus.label}，设备：${before.deviceStatus?.label ?: "未知"}），请稍后刷新查单",
            )
        }
        if (before.isSelfCleaningInProgress) {
            throw LaundryApiException("设备正在进行桶自洁，请待自洁完成后再确认启动正式洗护")
        }
        api.openDevice(orderId)
        val after = loadCombinedOrderDetail(orderId)
        runCatching { refreshOrders(page = 1) }
        return after
    }

    suspend fun loadCombinedOrderDetail(orderId: String): LaundryCombinedOrderDetail {
        val detail = api.fetchCombinedOrderDetail(orderId)
        val storedOrder = reminderCheckMutex.withLock {
            val existing = store.orders()
            val prefs = store.reminderPrefs()
            val (merged, events) = upsertOrderAndCollectTransitionEvents(existing, detail.order, prefs)
            store.saveOrders(merged)
            events.forEach { (order, kind) -> onReminderEvent?.invoke(order, kind) }
            merged.firstOrNull { it.orderId == orderId } ?: detail.order
        }
        onRemindersChanged?.invoke()
        return detail.copy(order = storedOrder)
    }

    suspend fun refreshOrders(page: Int = 1, append: Boolean = false): List<LaundryOrder> {
        val remote = api.fetchOrderList(page = page, size = ORDER_PAGE_SIZE)
        reminderCheckMutex.withLock {
            val existing = store.orders()
            val prefs = store.reminderPrefs()
            val incoming = if (append) existing + remote else remote
            val (merged, events) = mergeOrdersAndCollectTransitionEvents(existing, incoming, prefs)
            store.saveOrders(merged)
            events.forEach { (order, kind) -> onReminderEvent?.invoke(order, kind) }
        }
        onRemindersChanged?.invoke()
        return remote
    }

    /**
     * 后台闹钟到期或归零后轮询时调用：向服务端核对真实订单状态并按两段式策略触发提醒。
     * 1. 若服务端已变为 COMPLETED：立即发最终「已完成」通知；
     * 2. 若服务端变为异常/退单/取消：发状态变动通知并停止轮询；
     * 3. 若服务端仍为 RUNNING：倒计时归零后发一次「预计约 3 分钟后洗好」，随后继续 45 秒轮询（最长 20 分钟）。
     */
    suspend fun checkDueOrdersForReminders(
        nowMillis: Long = System.currentTimeMillis(),
    ): List<Pair<LaundryOrder, LaundryReminderKind>> = reminderCheckMutex.withLock {
        val prefs = store.reminderPrefs()
        val existing = store.orders()
        val dueOrders = LaundryReminderPlanner.collectOrdersNeedingCheck(existing, prefs, nowMillis)
        if (dueOrders.isEmpty()) return@withLock emptyList()

        val loggedIn = store.authState().loggedIn
        var currentOrders = existing
        val emittedEvents = mutableListOf<Pair<LaundryOrder, LaundryReminderKind>>()

        for (order in dueOrders) {
            if (!loggedIn) {
                if (prefs.notifyBeforeFinish && !order.preReminderSent) {
                    val updated = order.copy(
                        preReminderSent = true,
                        finishPollStartedAtMillis = order.finishPollStartedAtMillis ?: nowMillis,
                    )
                    currentOrders = replaceOrderById(currentOrders, updated)
                    emittedEvents += updated to LaundryReminderKind.ALMOST_FINISHED
                }
                continue
            }

            try {
                val detail = api.fetchCombinedOrderDetail(order.orderId)
                val remote = detail.order
                when {
                    remote.status == LaundryOrderStatus.COMPLETED -> {
                        val shouldNotify = prefs.notifyOnFinish && !order.finishReminderSent
                        val updated = remote.copy(
                            reminderEnabled = order.reminderEnabled,
                            preReminderSent = order.preReminderSent,
                            finishReminderSent = order.finishReminderSent || shouldNotify,
                            finishPollStartedAtMillis = null,
                        )
                        currentOrders = upsertOrderPreservingReminder(currentOrders, updated)
                        if (shouldNotify) {
                            emittedEvents += updated to LaundryReminderKind.FINISHED
                        }
                    }

                    LaundryReminderPlanner.isTerminalNotifiableStatus(remote.status) -> {
                        val shouldNotify = !order.finishReminderSent
                        val updated = remote.copy(
                            reminderEnabled = order.reminderEnabled,
                            preReminderSent = order.preReminderSent,
                            finishReminderSent = true,
                            finishPollStartedAtMillis = null,
                        )
                        currentOrders = upsertOrderPreservingReminder(currentOrders, updated)
                        if (shouldNotify) {
                            emittedEvents += updated to LaundryReminderKind.STATUS_CHANGED
                        }
                    }

                    remote.status == LaundryOrderStatus.RUNNING -> {
                        // 若首次检查时服务端仍明确显示剩余超过 2 分钟（本地缓存偏早），仅校准预计结束时间不提前发预警
                        if (order.finishPollStartedAtMillis == null && detail.remainingSeconds > 120) {
                            val calibrated = remote.copy(
                                reminderEnabled = order.reminderEnabled,
                                preReminderSent = order.preReminderSent,
                                finishReminderSent = order.finishReminderSent,
                                finishPollStartedAtMillis = null,
                            )
                            currentOrders = upsertOrderPreservingReminder(currentOrders, calibrated)
                        } else {
                            val shouldPreNotify = prefs.notifyBeforeFinish && !order.preReminderSent
                            val updated = remote.copy(
                                expectedFinishAtMillis = if (detail.remainingSeconds > 0) {
                                    remote.expectedFinishAtMillis
                                } else {
                                    order.expectedFinishAtMillis ?: remote.expectedFinishAtMillis
                                },
                                reminderEnabled = order.reminderEnabled,
                                preReminderSent = order.preReminderSent || shouldPreNotify,
                                finishReminderSent = order.finishReminderSent,
                                finishPollStartedAtMillis = order.finishPollStartedAtMillis ?: nowMillis,
                            )
                            currentOrders = upsertOrderPreservingReminder(currentOrders, updated)
                            if (shouldPreNotify) {
                                emittedEvents += updated to LaundryReminderKind.ALMOST_FINISHED
                            }
                        }
                    }

                    else -> {
                        val updated = remote.copy(
                            reminderEnabled = order.reminderEnabled,
                            preReminderSent = order.preReminderSent,
                            finishReminderSent = order.finishReminderSent,
                            finishPollStartedAtMillis = null,
                        )
                        currentOrders = upsertOrderPreservingReminder(currentOrders, updated)
                    }
                }
            } catch (_: LaundrySessionExpiredException) {
                break
            } catch (_: Throwable) {
                // 短暂网络异常时：若尚未发送第一段「预计约 3 分钟后洗好」，仍先发出预警，并保留轮询窗口供下次重试
                val shouldPreNotify = prefs.notifyBeforeFinish && !order.preReminderSent
                val updated = order.copy(
                    preReminderSent = order.preReminderSent || shouldPreNotify,
                    finishPollStartedAtMillis = order.finishPollStartedAtMillis ?: nowMillis,
                )
                currentOrders = replaceOrderById(currentOrders, updated)
                if (shouldPreNotify) {
                    emittedEvents += updated to LaundryReminderKind.ALMOST_FINISHED
                }
            }
        }

        if (currentOrders != existing) {
            store.saveOrders(currentOrders)
            onRemindersChanged?.invoke()
        }
        emittedEvents.forEach { (order, kind) -> onReminderEvent?.invoke(order, kind) }
        emittedEvents
    }

    suspend fun toggleOrderReminder(orderId: String, enabled: Boolean) {
        val updated = store.orders().map { order ->
            if (order.orderId == orderId) order.copy(reminderEnabled = enabled) else order
        }
        store.saveOrders(updated)
        onRemindersChanged?.invoke()
    }

    suspend fun updateReminderPrefs(prefs: LaundryReminderPrefs) {
        if (prefs.liveMonitorEnabled) {
            LaundryMonitorService.clearDismissedOrders()
        }
        store.saveReminderPrefs(prefs)
        onRemindersChanged?.invoke()
    }

    private suspend fun replaceCachedCategoryDevices(type: LaundryDeviceType, fresh: List<LaundryDevice>) {
        val others = store.devices().filterNot { it.type == type }
        store.saveDevices(fresh + others)
    }

    private fun replaceOrderById(orders: List<LaundryOrder>, updated: LaundryOrder): List<LaundryOrder> =
        orders.map { if (it.orderId == updated.orderId) updated else it }

    companion object {
        const val DEVICE_PAGE_SIZE = 10
        const val ORDER_PAGE_SIZE = 10

        fun upsertOrderPreservingReminder(
            existing: List<LaundryOrder>,
            incoming: LaundryOrder,
        ): List<LaundryOrder> {
            val prev = existing.firstOrNull { it.orderId == incoming.orderId || it.orderNo == incoming.orderNo }
            val preserved = if (prev != null) {
                incoming.copy(
                    reminderEnabled = prev.reminderEnabled,
                    preReminderSent = prev.preReminderSent || incoming.preReminderSent,
                    finishReminderSent = prev.finishReminderSent || incoming.finishReminderSent,
                    finishPollStartedAtMillis = if (incoming.status == LaundryOrderStatus.RUNNING) {
                        incoming.finishPollStartedAtMillis ?: prev.finishPollStartedAtMillis
                    } else null,
                )
            } else incoming
            val others = existing.filterNot { it.orderId == preserved.orderId || it.orderNo == preserved.orderNo }
            return (listOf(preserved) + others).sortedByDescending { it.createdAtMillis }
        }

        fun mergeOrdersPreservingReminders(
            local: List<LaundryOrder>,
            remote: List<LaundryOrder>,
        ): List<LaundryOrder> {
            val localById = local.associateBy { it.orderId }
            val dedup = linkedMapOf<String, LaundryOrder>()
            remote.forEach { r ->
                val prev = localById[r.orderId]
                dedup[r.orderId] = if (prev != null) {
                    r.copy(
                        reminderEnabled = prev.reminderEnabled,
                        preReminderSent = prev.preReminderSent || r.preReminderSent,
                        finishReminderSent = prev.finishReminderSent || r.finishReminderSent,
                        finishPollStartedAtMillis = if (r.status == LaundryOrderStatus.RUNNING) {
                            r.finishPollStartedAtMillis ?: prev.finishPollStartedAtMillis
                        } else null,
                    )
                } else r
            }
            return dedup.values.sortedByDescending { it.createdAtMillis }
        }

        private fun detectTerminalTransitionEvent(
            prev: LaundryOrder?,
            incoming: LaundryOrder,
            prefs: LaundryReminderPrefs,
        ): LaundryReminderKind? {
            if (prev == null || !prefs.enabled) return null
            if (prev.status != LaundryOrderStatus.RUNNING || !prev.reminderEnabled || prev.finishReminderSent) {
                return null
            }
            return when {
                incoming.status == LaundryOrderStatus.COMPLETED && prefs.notifyOnFinish ->
                    LaundryReminderKind.FINISHED
                incoming.status != LaundryOrderStatus.COMPLETED &&
                    LaundryReminderPlanner.isTerminalNotifiableStatus(incoming.status) ->
                    LaundryReminderKind.STATUS_CHANGED
                else -> null
            }
        }

        private fun upsertOrderAndCollectTransitionEvents(
            existing: List<LaundryOrder>,
            incoming: LaundryOrder,
            prefs: LaundryReminderPrefs,
        ): Pair<List<LaundryOrder>, List<Pair<LaundryOrder, LaundryReminderKind>>> {
            val prev = existing.firstOrNull { it.orderId == incoming.orderId || it.orderNo == incoming.orderNo }
            val eventKind = detectTerminalTransitionEvent(prev, incoming, prefs)
            val taggedIncoming = if (eventKind != null) incoming.copy(finishReminderSent = true) else incoming
            val merged = upsertOrderPreservingReminder(existing, taggedIncoming)
            val stored = merged.firstOrNull { it.orderId == taggedIncoming.orderId || it.orderNo == taggedIncoming.orderNo }
            val events = if (eventKind != null && stored != null) listOf(stored to eventKind) else emptyList()
            return merged to events
        }

        private fun mergeOrdersAndCollectTransitionEvents(
            local: List<LaundryOrder>,
            remote: List<LaundryOrder>,
            prefs: LaundryReminderPrefs,
        ): Pair<List<LaundryOrder>, List<Pair<LaundryOrder, LaundryReminderKind>>> {
            val localById = local.associateBy { it.orderId }
            val events = mutableListOf<Pair<LaundryOrder, LaundryReminderKind>>()
            val taggedRemote = remote.map { r ->
                val prev = localById[r.orderId]
                val eventKind = detectTerminalTransitionEvent(prev, r, prefs)
                if (eventKind != null) {
                    val marked = r.copy(finishReminderSent = true)
                    events += marked to eventKind
                    marked
                } else r
            }
            val merged = mergeOrdersPreservingReminders(local, taggedRemote)
            val mergedById = merged.associateBy { it.orderId }
            val resolvedEvents = events.mapNotNull { (o, kind) ->
                mergedById[o.orderId]?.let { it to kind }
            }
            return merged to resolvedEvents
        }
    }
}
