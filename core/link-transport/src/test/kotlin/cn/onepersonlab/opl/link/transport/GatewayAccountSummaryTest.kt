package cn.onepersonlab.opl.link.transport

import cn.onepersonlab.opl.link.protocol.RemoteWire
import org.junit.Assert.assertEquals
import org.junit.Test

class GatewayAccountSummaryTest {
    @Test
    fun parsesDisplayNameBalanceUsageAndActiveGroups() {
        val meJson = """
            {
              "id": 42,
              "email": "wangguiying@partner.fenggaolab.org",
              "username": "王贵英（VIP）",
              "balance": 1905.6768,
              "status": "active",
              "role": "user"
            }
        """.trimIndent()
        val profile = GatewayApi.parseProfile(RemoteWire.decode(meJson.toByteArray()))
        assertEquals("42", profile.id)
        assertEquals("王贵英（VIP）", profile.label)
        assertEquals(1905.6768, profile.balance ?: 0.0, 0.0001)

        val statsJson = """
            {
              "total_requests": 5122,
              "total_actual_cost": 1194.605,
              "today_requests": 4,
              "today_actual_cost": 4.1912,
              "by_platform": [
                {"platform": "openai", "today_tokens": 644267, "total_tokens": 641842207}
              ]
            }
        """.trimIndent()
        val groupsJson = """
            [
              {"id": 3, "name": "Codex", "status": "active"},
              {"id": 18, "name": "Gemini", "status": "active"},
              {"id": 99, "name": "Disabled", "status": "disabled"}
            ]
        """.trimIndent()
        val summary = GatewayApi.parseUsageSummary(
            RemoteWire.decode(statsJson.toByteArray()),
            RemoteWire.decode(groupsJson.toByteArray()),
        )
        assertEquals(4.1912, summary.todayCost ?: 0.0, 0.0001)
        assertEquals(1194.605, summary.totalCost ?: 0.0, 0.0001)
        assertEquals(4L, summary.todayRequests)
        assertEquals(5122L, summary.totalRequests)
        assertEquals(644267L, summary.todayTokens)
        assertEquals(641842207L, summary.totalTokens)
        assertEquals(listOf("Codex", "Gemini"), summary.activeGroups)
    }
}
