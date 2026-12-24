package org.example.balogserver.infrastructure.mcp.auth

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

data class AiConnectionStatus(val connected: Boolean, val ruleWrites: Boolean)

/** 화면에서 만들고 끊는 내 AI 연결 하나. 토큰은 만들 때 한 번만 돌려주고 DB에는 해시만 둔다. */
@Service
class AiConnectionService(private val connections: AgentConnectionRepository) {
    private val random = SecureRandom()

    @Transactional(readOnly = true)
    fun status(): AiConnectionStatus = connections.findById(CONNECTION_ID)
        .map { AiConnectionStatus(true, AgentScope.RULES_WRITE in it.scopes) }
        .orElse(AiConnectionStatus(connected = false, ruleWrites = true))

    /** 이미 연결이 있으면 토큰을 바꾼다. 앞 토큰은 그 순간부터 못 쓴다. */
    @Transactional
    fun issueToken(userId: UUID, ruleWrites: Boolean): String {
        val token = "ndr_" + Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))
        val hash = McpTokenHasher.hash(token)
        val connection = connections.findById(CONNECTION_ID).orElse(null)
            ?.apply { sync(CONSUMER_ID, userId, true, hash, scopes(ruleWrites)) }
            ?: AgentConnection.of(CONNECTION_ID, CONSUMER_ID, userId, true, hash, scopes(ruleWrites))
        connections.save(connection)
        return token
    }

    @Transactional
    fun allowRuleWrites(allowed: Boolean): AiConnectionStatus {
        connections.findById(CONNECTION_ID).ifPresent { it.changeScopes(scopes(allowed)) }
        return status()
    }

    @Transactional
    fun disconnect() = connections.findById(CONNECTION_ID).ifPresent(connections::delete)

    private fun scopes(ruleWrites: Boolean) =
        setOfNotNull(AgentScope.TRANSACTIONS_READ, AgentScope.REPORTS_READ, AgentScope.RULES_WRITE.takeIf { ruleWrites })

    companion object {
        const val CONNECTION_ID = "my-ai"
        private const val CONSUMER_ID = "my-ai"
    }
}
