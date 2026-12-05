package com.fengkao.timetable.ui.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PortalNavigationTest {
    @Test fun upgradesTheOfficialEntryWithoutChangingEncodedParameters() {
        val suffix = "/sso/xyoauthlogin?next=%2Fjwglxt%3Fa%3D1%26b%3D2&v=a+b&v=%2B#tab"
        for (authority in listOf("zfjwxt.xyc.edu.cn", "ZFJWXT.XYC.EDU.CN:80")) {
            assertEquals("https://zfjwxt.xyc.edu.cn" + suffix, secureTeachingLink("http://" + authority + suffix))
        }
    }

    @Test fun onlyUpgradesPlainHttpOnTheExactTeachingHost() {
        listOf("https://zfjwxt.xyc.edu.cn/sso/xyoauthlogin", "http://ehallmobile.xyc.edu.cn/",
            "http://zfjwxt.xyc.edu.cn.example.org/", "http://zfjwxt.xyc.edu.cn@other.invalid/",
            "http://name@zfjwxt.xyc.edu.cn/", "http://zfjwxt.xyc.edu.cn:8080/", "//zfjwxt.xyc.edu.cn/"
        ).forEach { assertNull(secureTeachingLink(it)) }
    }
}
