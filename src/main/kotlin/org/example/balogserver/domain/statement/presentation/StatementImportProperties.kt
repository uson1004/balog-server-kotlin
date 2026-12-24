package org.example.balogserver.domain.statement.presentation

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 가져오기와 AI 연결 화면은 로그인이 없다. 그래서 바깥 주소가 아닌 따로 연 포트(port, 127.0.0.1)로만 열고,
 * 그 포트는 내 기기만 들어오는 Tailscale 주소(hosts)로만 이어 준다. port가 0이면 끈다.
 */
@ConfigurationProperties(prefix = "statement-import")
class StatementImportProperties {
    var port: Int = 0
    var hosts: Set<String> = emptySet()
}
