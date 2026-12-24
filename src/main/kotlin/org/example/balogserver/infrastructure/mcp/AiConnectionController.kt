package org.example.balogserver.infrastructure.mcp

import io.swagger.v3.oas.annotations.Hidden
import org.example.balogserver.domain.user.config.SingleUserProperties
import org.example.balogserver.infrastructure.mcp.auth.AiConnectionService
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.io.ClassPathResource
import org.springframework.core.io.Resource
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

data class AiConnectionResponse(val url: String, val connected: Boolean, val ruleWrites: Boolean)

/** AI 연결 화면. 가져오기 화면처럼 내 기기용 포트로만 열린다(StatementImportAccessFilter). */
@Hidden
@RestController
@RequestMapping("/connect")
class AiConnectionController(
    private val service: AiConnectionService,
    private val singleUser: SingleUserProperties,
    @Value("\${app.public-url:}") private val publicUrl: String,
) {
    @GetMapping
    fun page() = asset("connect.html", MediaType.TEXT_HTML)

    @GetMapping("/app.js")
    fun script() = asset("connect.js", MediaType("text", "javascript"))

    @GetMapping("/status")
    fun status() = service.status().let { AiConnectionResponse(publicUrl.trimEnd('/') + "/mcp", it.connected, it.ruleWrites) }

    @PostMapping("/token")
    fun token(@RequestParam ruleWrites: Boolean) = mapOf("token" to service.issueToken(singleUser.id, ruleWrites))

    @PutMapping("/rule-writes")
    fun ruleWrites(@RequestParam allowed: Boolean) = service.allowRuleWrites(allowed)

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun disconnect() = service.disconnect()

    private fun asset(name: String, type: MediaType): ResponseEntity<Resource> =
        ResponseEntity.ok().contentType(MediaType(type, Charsets.UTF_8)).cacheControl(CacheControl.noCache()).body(ClassPathResource("statement-import/$name"))
}
