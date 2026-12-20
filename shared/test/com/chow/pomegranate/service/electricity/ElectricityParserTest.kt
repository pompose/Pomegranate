package com.chow.pomegranate.service.electricity

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ElectricityParserTest {
    @Test
    fun roomDetailsComeFromTheRoomFormOnly() {
        val details = assertNotNull(ElectricityParser.roomDetails(ROOM_PAGE))
        assertEquals("1852", details.roomId)
        assertEquals("14607               ", details.roomName)
        assertNull(ElectricityParser.roomDetails(LOGIN_PAGE))
    }

    @Test
    fun tableRowsBecomeReadingsAndPageCountComesFromLinks() {
        val page = assertNotNull(ElectricityParser.recordsPage(RECORDS_PAGE))
        assertEquals(2, page.pageCount)
        assertEquals(2, page.records.size)
        val first = page.records.first()
        assertEquals("2026-12-18", first.date.toString())
        assertEquals("10:00", first.time)
        assertEquals("54.94", first.remaining)
        assertEquals("448.78", first.totalUsage)
        assertEquals("503.72", first.totalPurchase)
    }

    @Test
    fun loginPageIsDetectedAsSessionExpired() {
        assertTrue(ElectricityParser.hasLoginForm(LOGIN_PAGE))
        assertNull(ElectricityParser.recordsPage(LOGIN_PAGE))
    }

    companion object {
        private const val LOGIN_PAGE = """
            <html><body>
              <form name="loginForm" action="/cgcSims/login.do">
                <input name="roomName" value="">
                <input type="submit" name="select" value="查询">
              </form>
            </body></html>
        """

        private const val ROOM_PAGE = """
            <html><body>
              <form name="selectListForm" method="post" action="/cgcSims/selectList.do">
                <input type="hidden" name="roomId" value="1852">
                <input type="hidden" name="roomName" value="14607               ">
                <input type="hidden" name="building" value="14栋                ">
                <select name="type"><option value="2">用电记录</option></select>
              </form>
            </body></html>
        """

        private const val RECORDS_PAGE = """
            <html><body>
              <form name="selectListForm" method="post" action="/cgcSims/selectList.do">
                <table id="oTable">
                  <tr>
                    <td>序号</td><td>房名</td><td>剩余电量(度)</td>
                    <td>总用电量(度)</td><td>总购电量(度)</td><td>日期</td>
                  </tr>
                  <tr>
                    <td>1</td><td>14607</td><td>54.94</td><td>448.78</td>
                    <td>503.72</td><td>2026-12-18 10:00:01.0</td>
                  </tr>
                  <tr>
                    <td>2</td><td>14607</td><td>52.08</td><td>451.64</td>
                    <td>503.72</td><td>2026-12-19 10:00:00.0</td>
                  </tr>
                  <tr>
                    <td colspan="7">
                      共找到&nbsp;2&nbsp;条数据，当前页: 1 / 2
                      <a onclick="document.selectListForm.action='/cgcSims/selectList.do?pageNo=2'">下一页</a>
                    </td>
                  </tr>
                </table>
              </form>
            </body></html>
        """
    }
}
