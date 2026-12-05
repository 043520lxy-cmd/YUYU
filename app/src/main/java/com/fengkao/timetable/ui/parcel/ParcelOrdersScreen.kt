package com.fengkao.timetable.ui.parcel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fengkao.timetable.data.parcel.ParcelRecord
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.CardWhite
import com.fengkao.timetable.ui.theme.Hairline
import com.fengkao.timetable.ui.theme.InkMid
import com.kyant.shapes.Capsule

/**
 * 订单子页面：
 * - 顶部平台筛选胶囊（仅展示有订单的平台，消除零订单干扰）；
 * - 扁平列表按物流状态优先级排序（待取件 → 运输中 → 已取件），支持下拉刷新；
 * - 卡片内展示商品封面、状态徽章、取件码条或最新轨迹，支持点击「查看物流 ›」唤起物流轨迹抽屉。
 */
@Composable
fun ParcelOrdersScreen(
    state: ParcelUiState,
    onRefresh: () -> Unit,
    onCopyText: (String, String) -> Unit,
    onMarkPickedUp: (ParcelRecord) -> Unit,
    onRestore: (ParcelRecord) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedPlatformName by rememberSaveable { mutableStateOf<String?>(null) }
    var logisticsRecord by remember { mutableStateOf<ParcelRecord?>(null) }

    val platformCounts = remember(state.allParcels) {
        ParcelOrderClassifier.countFlatOrdersByPrimaryPlatform(state.allParcels)
    }
    val nonEmptyPlatforms = remember(platformCounts) {
        OrderPlatformGroup.entries.filter { (platformCounts[it] ?: 0) > 0 }
    }
    val totalAllOrders = remember(platformCounts) {
        platformCounts.values.sum()
    }

    val selectedPlatform = remember(selectedPlatformName, nonEmptyPlatforms) {
        selectedPlatformName
            ?.let { name -> nonEmptyPlatforms.firstOrNull { it.name == name } }
    }

    LaunchedEffect(selectedPlatformName, selectedPlatform) {
        if (selectedPlatformName != null && selectedPlatform == null) {
            selectedPlatformName = null
        }
    }

    val flatOrders = remember(state.allParcels, selectedPlatform) {
        ParcelOrderClassifier.listFlatOrders(state.allParcels, selectedPlatform)
    }

    Column(modifier = modifier.fillMaxSize()) {
        // 顶部平台筛选胶囊栏（仅在存在订单时展示，且自动隐藏无订单平台）
        if (totalAllOrders > 0) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 10.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "filter_all") {
                    OrderPlatformFilterChip(
                        label = "全部",
                        count = totalAllOrders,
                        brand = null,
                        selected = selectedPlatform == null,
                        onClick = { selectedPlatformName = null },
                    )
                }
                items(
                    items = nonEmptyPlatforms,
                    key = { "filter_${it.name}" },
                ) { group ->
                    OrderPlatformFilterChip(
                        label = group.label,
                        count = platformCounts[group] ?: 0,
                        brand = group.parcelBrand,
                        selected = selectedPlatform == group,
                        onClick = { selectedPlatformName = group.name },
                    )
                }
            }
        }

        ParcelPullToRefreshBox(
            isRefreshing = state.isSyncing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (flatOrders.isEmpty()) {
                    item(key = "orders_empty") {
                        OrdersEmptyView(
                            hasConfiguredSync = state.hasAnyConfiguredSyncAccount,
                            onOpenSettings = onOpenSettings,
                        )
                    }
                } else {
                    items(
                        items = flatOrders,
                        key = { "order_${it.id}" },
                    ) { record ->
                        PlatformOrderCard(
                            record = record,
                            onCopyTracking = { no -> onCopyText("运单号", no) },
                            onCopyPickupCode = { code -> onCopyText("取件码", code) },
                            onMarkPickedUp = { onMarkPickedUp(record) },
                            onRestore = { onRestore(record) },
                            onViewLogistics = { logisticsRecord = record },
                        )
                    }
                }
            }
        }
    }

    logisticsRecord?.let { target ->
        ParcelLogisticsSheet(
            record = target,
            onCopyTracking = { no -> onCopyText("运单号", no) },
            onMarkPickedUp = { onMarkPickedUp(target) },
            onDismiss = { logisticsRecord = null },
        )
    }
}

@Composable
private fun OrderPlatformFilterChip(
    label: String,
    count: Int,
    brand: ParcelAppBrand?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = Capsule()
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) BrandGreen else CardWhite)
            .border(
                width = 0.75.dp,
                color = if (selected) BrandGreen else Hairline,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(
                start = if (brand != null) 9.dp else 13.dp,
                end = 13.dp,
                top = 6.dp,
                bottom = 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (brand != null) {
            ParcelBrandIcon(
                brand = brand,
                size = 15.dp,
                corner = 4.dp,
                contentDescription = null,
            )
        }
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) Color.White else InkMid,
        )
        if (count > 0) {
            Text(
                text = count.toString(),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) Color.White.copy(alpha = 0.85f) else InkMid.copy(alpha = 0.75f),
            )
        }
    }
}

@Composable
private fun OrdersEmptyView(
    hasConfiguredSync: Boolean,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ParcelSimpleEmptyState(
            title = if (hasConfiguredSync) "暂无快递订单" else "尚未绑定平台账号",
            subtitle = if (hasConfiguredSync) {
                "下拉即可同步各已绑定平台的最新在途与待取订单"
            } else {
                "前往快递设置绑定淘宝、京东、拼多多或小米智能助理，即可统一追踪订单物流"
            },
        )
        if (!hasConfiguredSync) {
            Button(
                onClick = onOpenSettings,
                shape = Capsule(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = BrandGreen,
                    contentColor = Color.White,
                ),
            ) {
                Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("前往快递设置绑定", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        } else {
            OutlinedButton(
                onClick = onOpenSettings,
                shape = Capsule(),
            ) {
                Icon(
                    Icons.Outlined.Settings,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = ParcelPrimaryInk,
                )
                Spacer(Modifier.width(5.dp))
                Text("检查平台账号", fontSize = 13.sp, color = ParcelPrimaryInk)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
