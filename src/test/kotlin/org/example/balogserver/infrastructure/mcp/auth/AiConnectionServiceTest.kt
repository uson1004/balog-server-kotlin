package org.example.balogserver.infrastructure.mcp.auth

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.example.balogserver.domain.user.domain.repository.UserRepository
import org.example.balogserver.global.error.exception.GlobalException
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.util.Optional
import java.util.UUID

class AiConnectionServiceTest {
    private val userId = UUID.randomUUID()
    private val connections = mock(AgentConnectionRepository::class.java)
    private val users = mock(UserRepository::class.java)
    private val service = AiConnectionService(connections)
    private val authentication = McpAgentConnectionAuthenticationService(connections, users)
    private var saved: AgentConnection? = null

    @BeforeEach
    fun keepOneRow() {
        `when`(users.existsById(userId)).thenReturn(true)
        `when`(connections.findById(anyString())).thenAnswer { call -> Optional.ofNullable(saved?.takeIf { it.connectionId == call.arguments[0] }) }
        `when`(connections.findByTokenHash(anyString())).thenAnswer { call -> Optional.ofNullable(saved?.takeIf { it.tokenHash == call.arguments[0] }) }
        `when`(connections.save(any(AgentConnection::class.java))).thenAnswer { call -> (call.arguments[0] as AgentConnection).also { saved = it } }
        doAnswer { saved = null }.`when`(connections).delete(any(AgentConnection::class.java))
    }

    @Test
    fun tokenIsRandomStoredOnlyAsHashAndWorks() {
        assertThat(service.status()).isEqualTo(AiConnectionStatus(connected = false, ruleWrites = true))
        val token = service.issueToken(userId, ruleWrites = true)
        assertThat(token).hasSizeGreaterThanOrEqualTo(43)
        assertThat(saved!!.tokenHash).isEqualTo(McpTokenHasher.hash(token)).doesNotContain(token)
        val principal = authentication.authenticate(token)
        assertThat(principal.linkedUserId).isEqualTo(userId)
        assertThat(principal.scopes).containsExactlyInAnyOrder(*AgentScope.entries.toTypedArray())
    }

    @Test
    fun newTokenReplacesOldOneAndDisconnectStopsBoth() {
        val old = service.issueToken(userId, ruleWrites = true)
        val new = service.issueToken(userId, ruleWrites = false)
        assertThat(new).isNotEqualTo(old)
        assertThatThrownBy { authentication.authenticate(old) }.isInstanceOf(GlobalException::class.java)
        assertThat(authentication.authenticate(new).hasScope(AgentScope.RULES_WRITE)).isFalse()
        service.disconnect()
        assertThatThrownBy { authentication.authenticate(new) }.isInstanceOf(GlobalException::class.java)
        assertThat(service.status().connected).isFalse()
    }

    @Test
    fun ruleWritesCanBeSwitchedWithoutChangingToken() {
        val token = service.issueToken(userId, ruleWrites = true)
        assertThat(service.allowRuleWrites(false).ruleWrites).isFalse()
        assertThat(authentication.authenticate(token).scopes).containsExactlyInAnyOrder(AgentScope.TRANSACTIONS_READ, AgentScope.REPORTS_READ)
        assertThat(service.allowRuleWrites(true).ruleWrites).isTrue()
        assertThat(authentication.authenticate(token).hasScope(AgentScope.RULES_WRITE)).isTrue()
    }
}
