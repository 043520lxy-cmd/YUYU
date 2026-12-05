package com.fengkao.timetable.data.parcel

/**
 * 单数据源同步结果：
 * 遵循弱依赖与降级原则，单平台失败或登录过期不影响其他平台结果落盘。
 */
sealed interface ProviderSyncResult {
    data class Success(
        val parcels: List<ParcelRecord>,
        val summary: String = "同步成功",
        val listTruncated: Boolean = false,
    ) : ProviderSyncResult

    /** 部分成功（例如单笔触发风控跳过，但保留本轮已成功抓取的其余包裹） */
    data class PartialSuccess(
        val parcels: List<ParcelRecord>,
        val summary: String,
    ) : ProviderSyncResult

    /** 会话失效需重新登录 */
    data class NeedLogin(
        val summary: String,
    ) : ProviderSyncResult

    data class Failure(
        val summary: String,
    ) : ProviderSyncResult
}

/**
 * 插件化快递同步提供者接口（供后续小米智能助理、淘宝/京东/拼多多会话同步实现）。
 */
interface ParcelSyncProvider {
    val source: ParcelSource
    val displayName: String

    suspend fun isConfigured(): Boolean

    suspend fun sync(): ProviderSyncResult
}
