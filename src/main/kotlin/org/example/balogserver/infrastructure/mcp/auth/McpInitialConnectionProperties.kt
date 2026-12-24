package org.example.balogserver.infrastructure.mcp.auth

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "mcp.initial-connection")
class McpInitialConnectionProperties {
    var connectionId: String? = null
    var consumerId: String? = null
    var linkedUserId: String? = null
    var enabled = true
    var token: String? = null

    /** 켜야만 이 연결이 내 규칙과 월 시작일을 바꿀 수 있다. */
    var allowRuleWrites = false
}
