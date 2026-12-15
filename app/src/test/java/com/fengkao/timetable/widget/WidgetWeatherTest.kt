package com.fengkao.timetable.widget

import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetWeatherTest {

    @Test fun wmoWeatherCodesMapToExpectedKinds() {
        assertEquals(WidgetWeather.Kind.SUN, WidgetWeather.kindForCode(0))
        assertEquals(WidgetWeather.Kind.SUN, WidgetWeather.kindForCode(1))
        assertEquals(WidgetWeather.Kind.CLOUD, WidgetWeather.kindForCode(2))
        assertEquals(WidgetWeather.Kind.CLOUD, WidgetWeather.kindForCode(3))
        assertEquals(WidgetWeather.Kind.CLOUD, WidgetWeather.kindForCode(45))
        assertEquals(WidgetWeather.Kind.RAIN, WidgetWeather.kindForCode(61))
        assertEquals(WidgetWeather.Kind.RAIN, WidgetWeather.kindForCode(80))
        assertEquals(WidgetWeather.Kind.RAIN, WidgetWeather.kindForCode(95))
        assertEquals(WidgetWeather.Kind.SNOW, WidgetWeather.kindForCode(71))
        assertEquals(WidgetWeather.Kind.SNOW, WidgetWeather.kindForCode(85))
    }
}
