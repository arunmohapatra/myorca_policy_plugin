/*
 * Copyright 2024 YourCompany
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.yourcompany.orca.policy

import com.fasterxml.jackson.databind.ObjectMapper
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.slf4j.LoggerFactory
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Client for communicating with Open Policy Agent (OPA) server.
 */
class OpenAccessPolicyClient(
    private val config: PolicyConfiguration,
    private val objectMapper: ObjectMapper
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(config.policyApiTimeout.toLong(), TimeUnit.MILLISECONDS)
        .readTimeout(config.policyApiTimeout.toLong(), TimeUnit.MILLISECONDS)
        .writeTimeout(config.policyApiTimeout.toLong(), TimeUnit.MILLISECONDS)
        .build()

    /**
     * Generic policy evaluation against OPA
     *
     * @param policyPath The OPA policy path (e.g., "spinnaker/orca/pipeline/allow")
     * @param input The input data to evaluate
     * @return PolicyResult with allow/deny decision
     */
    fun evaluatePolicy(policyPath: String, input: Map<String, Any>): PolicyResult {
        val startTime = System.currentTimeMillis()
        try {
            val requestBody = mapOf("input" to input)
            val json = objectMapper.writeValueAsString(requestBody)

            val request = Request.Builder()
                .url("${config.policyApiUrl}/$policyPath")
                .post(json.toRequestBody("application/json".toMediaType()))
                .header("Content-Type", "application/json")
                .build()

            log.debug("Evaluating policy: $policyPath")

            httpClient.newCall(request).execute().use { response ->
                val latency = System.currentTimeMillis() - startTime
                val body = response.body?.string()

                if (!response.isSuccessful) {
                    log.error("Policy API error: ${response.code} - $body (${latency}ms)")
                    return handlePolicyError(response.code, body, policyPath)
                }

                val opaResponse = objectMapper.readValue(body, OPAResponse::class.java)
                val result = opaResponse.result

                log.debug("Policy evaluation completed: $policyPath - allow=${result?.allow} (${latency}ms)")

                return PolicyResult(
                    allowed = result?.allow ?: false,
                    reason = result?.reason ?: "Policy evaluation returned no decision",
                    violations = result?.violations ?: emptyList(),
                    decision = result,
                    decisionId = UUID.randomUUID().toString()
                )
            }
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - startTime
            log.error("Failed to evaluate policy at $policyPath (${latency}ms)", e)
            return handlePolicyError(500, e.message, policyPath)
        }
    }

    /**
     * Audit task execution to OPA
     */
    fun auditTaskExecution(
        executionId: String,
        stageId: String,
        taskName: String,
        status: String,
        outputs: Map<String, Any>,
        context: Map<String, Any>
    ) {
        if (!config.auditEnabled) return

        try {
            val auditEvent = mapOf(
                "eventType" to "task.execution",
                "executionId" to executionId,
                "stageId" to stageId,
                "taskName" to taskName,
                "status" to status,
                "timestamp" to System.currentTimeMillis(),
                "outputs" to outputs,
                "context" to context
            )

            sendAuditEvent(auditEvent)
            log.debug("Audited task execution: $executionId/$taskName")
        } catch (e: Exception) {
            log.warn("Failed to audit task execution: $executionId/$taskName", e)
        }
    }

    /**
     * Audit task failure to OPA
     */
    fun auditTaskFailure(
        executionId: String,
        stageId: String,
        taskName: String,
        error: String
    ) {
        if (!config.auditEnabled) return

        try {
            val auditEvent = mapOf(
                "eventType" to "task.failure",
                "executionId" to executionId,
                "stageId" to stageId,
                "taskName" to taskName,
                "error" to error,
                "timestamp" to System.currentTimeMillis()
            )

            sendAuditEvent(auditEvent)
            log.debug("Audited task failure: $executionId/$taskName")
        } catch (e: Exception) {
            log.warn("Failed to audit task failure: $executionId/$taskName", e)
        }
    }

    /**
     * Audit execution event to OPA
     */
    fun auditExecution(
        executionId: String,
        application: String,
        pipelineName: String,
        eventType: String,
        status: String,
        user: String?
    ) {
        if (!config.auditEnabled) return

        try {
            val auditEvent = mapOf(
                "eventType" to eventType,
                "executionId" to executionId,
                "application" to application,
                "pipelineName" to pipelineName,
                "status" to status,
                "user" to user,
                "timestamp" to System.currentTimeMillis()
            )

            sendAuditEvent(auditEvent)
            log.debug("Audited execution: $executionId/$application")
        } catch (e: Exception) {
            log.warn("Failed to audit execution: $executionId", e)
        }
    }

    /**
     * Send audit event to OPA
     */
    private fun sendAuditEvent(event: Map<String, Any>) {
        val json = objectMapper.writeValueAsString(event)
        val request = Request.Builder()
            .url("${config.policyApiUrl}/audit")
            .post(json.toRequestBody("application/json".toMediaType()))
            .header("Content-Type", "application/json")
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                log.warn("Audit API error: ${response.code}")
            }
        }
    }

    /**
     * Handle policy evaluation errors
     */
    private fun handlePolicyError(code: Int, message: String?, policyPath: String): PolicyResult {
        return if (config.failOnPolicyError) {
            PolicyResult(
                allowed = false,
                reason = "Policy API error: $code - $message (path: $policyPath)",
                violations = listOf("Policy evaluation failed")
            )
        } else {
            log.warn("Policy error but failOnPolicyError=false, allowing execution (path: $policyPath)")
            PolicyResult(
                allowed = true,
                reason = "Policy check failed but allow-on-error is enabled",
                violations = emptyList()
            )
        }
    }

    /**
     * Check if OPA server is healthy
     */
    fun healthCheck(): Boolean {
        return try {
            val request = Request.Builder()
                .url("${config.policyApiUrl.replace("/v1/data", "")}/health")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                response.isSuccessful
            }
        } catch (e: Exception) {
            log.error("OPA health check failed", e)
            false
        }
    }
}
