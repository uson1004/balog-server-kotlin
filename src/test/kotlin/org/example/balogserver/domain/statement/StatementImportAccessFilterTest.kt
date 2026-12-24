package org.example.balogserver.domain.statement

import org.assertj.core.api.Assertions.assertThat
import org.example.balogserver.domain.statement.presentation.StatementImportAccessFilter
import org.example.balogserver.domain.statement.presentation.StatementImportProperties
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

class StatementImportAccessFilterTest {
    private val host = "100.64.0.1:8798"

    /** 통과했으면 표시 여부, 막혔으면 상태 코드 */
    private fun call(port: Int = 8797, configured: Int = 8797, method: String = "GET", path: String = "/import", headers: Map<String, String> = mapOf("Host" to host)): Any {
        val filter = StatementImportAccessFilter(StatementImportProperties().also { it.port = configured; it.hosts = setOf(host) })
        val request = MockHttpServletRequest(method, path).apply { localPort = port; headers.forEach { (name, value) -> addHeader(name, value) } }
        val response = MockHttpServletResponse()
        val chain = MockFilterChain()
        filter.doFilter(request, response, chain)
        return if (chain.request == null) response.status else request.getAttribute(StatementImportAccessFilter.ALLOWED) == true
    }

    @Test
    fun onlyImportPortIsMarked() {
        assertThat(call()).isEqualTo(true)
        assertThat(call(path = "/import/history")).isEqualTo(true)
        assertThat(call(port = 8796)).isEqualTo(false)
        assertThat(call(port = 8796, path = "/%69mport")).isEqualTo(false)
        assertThat(call(port = 0, configured = 0)).isEqualTo(false)
        assertThat(call(path = "/connect/status")).isEqualTo(true)
        assertThat(call(port = 8796, path = "/connect/status")).isEqualTo(false)
        assertThat(call(path = "/mcp")).isEqualTo(404)
        assertThat(call(path = "/transactions/recent")).isEqualTo(404)
        assertThat(call(path = "/important")).isEqualTo(404)
    }

    @Test
    fun otherSitesInTheSameBrowserAreRejected() {
        val client = StatementImportAccessFilter.CLIENT_HEADER to "1"
        assertThat(call(headers = mapOf("Host" to "evil.example"))).isEqualTo(403)
        assertThat(call(headers = emptyMap())).isEqualTo(403)
        assertThat(call(headers = mapOf("Host" to host, "Origin" to "https://evil.example"))).isEqualTo(403)
        assertThat(call(headers = mapOf("Host" to host, "Origin" to "null"))).isEqualTo(403)
        assertThat(call(method = "POST", path = "/import/save", headers = mapOf("Host" to host))).isEqualTo(403)
        assertThat(call(method = "POST", path = "/connect/token", headers = mapOf("Host" to host))).isEqualTo(403)
        assertThat(call(method = "OPTIONS", path = "/import/save", headers = mapOf("Host" to host, "Origin" to "https://evil.example"))).isEqualTo(403)
        assertThat(call(method = "POST", path = "/import/save", headers = mapOf("Host" to host, "Origin" to "http://$host", client))).isEqualTo(true)
    }
}
