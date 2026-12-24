package org.example.balogserver.domain.statement.presentation

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/**
 * 내 기기용 화면(가져오기, AI 연결)을 지킨다.
 * 가져오기 포트로 온 요청만 통과 표시를 달아 준다. 경로 글자만 보고 열어 주지 않으므로 바깥 주소에서는 어떤 경로로 불러도 401이다.
 * 내 브라우저에 열린 다른 사이트가 몰래 부르지 못하게 주소(Host)와 출처(Origin)도 확인한다.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class StatementImportAccessFilter(private val properties: StatementImportProperties) : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        if (properties.port == 0 || request.localPort != properties.port) return filterChain.doFilter(request, response)

        val host = request.getHeader("Host")?.lowercase()
        val origin = request.getHeader("Origin")
        val reads = request.method == "GET" || request.method == "HEAD"
        val allowed = host in properties.hosts &&
            (origin == null || origin == "http://$host") &&
            (reads || request.getHeader(CLIENT_HEADER) != null)
        if (!allowed) return response.sendError(HttpServletResponse.SC_FORBIDDEN)
        if (PAGES.none { request.requestURI == it || request.requestURI.startsWith("$it/") }) return response.sendError(HttpServletResponse.SC_NOT_FOUND)

        request.setAttribute(ALLOWED, true)
        response.setHeader("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; form-action 'none'; frame-ancestors 'none'; base-uri 'none'")
        response.setHeader("Referrer-Policy", "no-referrer")
        filterChain.doFilter(request, response)
    }

    companion object {
        private val PAGES = listOf("/import", "/connect")
        const val CLIENT_HEADER = "X-Naedon-Import"
        const val ALLOWED = "naedon.statement-import.allowed"
    }
}
