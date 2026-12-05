package com.fengkao.timetable.ui.parcel

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.fengkao.timetable.R
import com.fengkao.timetable.data.parcel.EcommerceSessionPlatform
import com.fengkao.timetable.data.parcel.IdentityPlatform
import com.fengkao.timetable.ui.water.ServiceIconBadge
import com.fengkao.timetable.ui.water.ServiceTone
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle

/**
 * 校园快递模块专用的第三方原生 App 官方品牌图标（严格限定在 ui/parcel/ 内使用，
 * 原色渲染不加 tint，统一使用 kyant.shapes 连续圆角裁剪）。
 */
internal enum class ParcelAppBrand(@DrawableRes val drawableRes: Int) {
    TAOBAO(R.drawable.ic_parcel_brand_taobao),
    JD(R.drawable.ic_parcel_brand_jd),
    PDD(R.drawable.ic_parcel_brand_pdd),
    CAINIAO(R.drawable.ic_parcel_brand_cainiao),
}

internal val IdentityPlatform.parcelBrand: ParcelAppBrand
    get() = when (this) {
        IdentityPlatform.CAINIAO -> ParcelAppBrand.CAINIAO
        IdentityPlatform.TAOBAO -> ParcelAppBrand.TAOBAO
        IdentityPlatform.PDD -> ParcelAppBrand.PDD
        IdentityPlatform.JD -> ParcelAppBrand.JD
    }

internal val EcommerceSessionPlatform.parcelBrand: ParcelAppBrand
    get() = when (this) {
        EcommerceSessionPlatform.TAOBAO -> ParcelAppBrand.TAOBAO
        EcommerceSessionPlatform.JD -> ParcelAppBrand.JD
        EcommerceSessionPlatform.PDD -> ParcelAppBrand.PDD
    }

internal val OrderPlatformGroup.parcelBrand: ParcelAppBrand?
    get() = when (this) {
        OrderPlatformGroup.TAOBAO -> ParcelAppBrand.TAOBAO
        OrderPlatformGroup.JD -> ParcelAppBrand.JD
        OrderPlatformGroup.PDD -> ParcelAppBrand.PDD
        OrderPlatformGroup.XIAOMI -> null
    }

@Composable
internal fun ParcelBrandIcon(
    brand: ParcelAppBrand,
    size: Dp,
    corner: Dp,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    alpha: Float = 1f,
) {
    Image(
        painter = painterResource(id = brand.drawableRes),
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        alpha = alpha,
        modifier = modifier
            .size(size)
            .clip(RoundedRectangle(corner, RoundedCornerStyle.Continuous)),
    )
}

@Composable
internal fun ParcelBrandOrBadge(
    brand: ParcelAppBrand?,
    fallbackIcon: ImageVector?,
    fallbackTone: ServiceTone?,
    size: Dp,
    corner: Dp,
    iconSize: Dp,
    contentDescription: String? = null,
) {
    if (brand != null) {
        ParcelBrandIcon(
            brand = brand,
            size = size,
            corner = corner,
            contentDescription = contentDescription,
        )
    } else if (fallbackIcon != null && fallbackTone != null) {
        ServiceIconBadge(
            icon = fallbackIcon,
            tone = fallbackTone,
            size = size,
            corner = corner,
            iconSize = iconSize,
            contentDescription = contentDescription,
        )
    }
}
