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
import com.netflix.spinnaker.orca.api.pipeline.ExecutionPreprocessor
import org.pf4j.Extension
import org.slf4j.LoggerFactory

/**
 * Preprocessor that validates pipeline configuration against OPA policies
 * before execution starts.
 *
 * This runs once per pipeline execution at submission time.
 */
@Extension
class PolicyExecutionPreprocessor(
    private val policyConfig: PolicyConfiguration,
    private val policyClient: OpenAccessPolicyClient,
    private val objectMapper: ObjectMapper
) : ExecutionPreprocessor {

    private val log = LoggerFactory.getLogger(javaClass)

    constructor() : this(
        PolicyConfiguration(),
        OpenAccessPolicyClient(PolicyConfiguration(), ObjectMapper()),
        ObjectMapper()
    )

    override fun supports(
        execution: Map<String, Any>,
        type: ExecutionPreprocessor.Type
    ): Boolean {
        // Apply policy to both pipelines and orchestrations
        if (!policyConfig.enabled) {
            log.debug("Policy plugin disabled, skipping preprocessing")
            return false
        }

        val application = execution["application"] as? String
        if (application == null) {
            log.warn("Execution has no application field, skipping policy check")
            return false
        }

        // Check if application is in allowed list (if configured)
        if (policyConfig.allowedApplications.isNotEmpty() &&
            !policyConfig.allowedApplications.contains(application)) {
            log.debug("Application $application not in allowed list, skipping policy")
            return false
        }

        return true
    }

    override fun process(execution: Map<String, Any>): Map<String, Any> {
        val application = execution["application"] as? String ?: "unknown"
        val executionName = execution["name"] as? String ?: "unknown"
        val stages = execution["stages"] as? List<Map<String, Any>> ?: emptyList()
        val trigger = execution["trigger"] as? Map<String, Any>

        log.info("Validating pipeline configuration: $application/$executionName")

        try {
            // Check for blocked stage types
            checkBlockedStages(stages, application, executionName)

            // Build OPA policy request
            val policyInput = buildPolicyInput(
                application = application,
                executionName = executionName,
                stages = stages,
                trigger = trigger
            )

            // Call OPA
            val policyResult = policyClient.evaluatePolicy(
                policyPath = "spinnaker/orca/pipeline/allow",
                input = policyInput
            )

            if (!policyResult.allowed) {
                log.warn(
                    "Pipeline configuration rejected: $application/$executionName - ${policyResult.reason}"
                )
                throw PolicyViolationException(
                    message = "Pipeline configuration violates policy: ${policyResult.reason}",
                    violations = policyResult.violations,
                    decision = policyResult.decision
                )
            }

            // Inject policy metadata into execution context
            val modifiedExecution = execution.toMutableMap()
            modifiedExecution["policyValidated"] = true
            modifiedExecution["policyDecisionId"] = policyResult.decisionId
            modifiedExecution["policyValidatedAt"] = System.currentTimeMillis()

            // Audit approval
            policyClient.auditExecution(
                executionId = execution["id"] as? String ?: "unknown",
                application = application,
                pipelineName = executionName,
                eventType = "pipeline.approved",
                status = "APPROVED",
                user = (trigger?.get("user") as? String)
            )

            log.info("Pipeline configuration approved: $application/$executionName")
            return modifiedExecution

        } catch (e: PolicyViolationException) {
            // Audit denial
            policyClient.auditExecution(
                executionId = execution["id"] as? String ?: "unknown",
                application = application,
                pipelineName = executionName,
                eventType = "pipeline.denied",
                status = "DENIED",
                user = (trigger?.get("user") as? String)
            )
            throw e
        } catch (e: Exception) {
            log.error("Error validating pipeline configuration: $application/$executionName", e)
            throw PolicyEvaluationException(
                "Failed to evaluate pipeline policy: ${e.message}",
                e
            )
        }
    }

    /**
     * Check if any stages are in the blocked list
     */
    private fun checkBlockedStages(
        stages: List<Map<String, Any>>,
        application: String,
        executionName: String
    ) {
        if (policyConfig.blockedStageTypes.isEmpty()) return

        val blockedStages = stages.filter { stage ->
            val stageType = stage["type"] as? String
            stageType in policyConfig.blockedStageTypes
        }

        if (blockedStages.isNotEmpty()) {
            val blockedTypes = blockedStages.mapNotNull { it["type"] as? String }
            throw PolicyViolationException(
                message = "Pipeline contains blocked stage types: $blockedTypes",
                violations = blockedTypes.map { "Stage type '$it' is blocked" }
            )
        }
    }

    /**
     * Build the policy input for OPA evaluation
     */
    private fun buildPolicyInput(
        application: String,
        executionName: String,
        stages: List<Map<String, Any>>,
        trigger: Map<String, Any>?
    ): Map<String, Any> {
        return mapOf(
            "application" to application,
            "pipelineName" to executionName,
            "stages" to stages.map { stage ->
                mapOf(
                    "type" to stage["type"],
                    "name" to stage["name"],
                    "refId" to stage["refId"],
                    "requisiteStageRefIds" to stage["requisiteStageRefIds"]
                )
            },
            "trigger" to mapOf(
                "type" to trigger?.get("type"),
                "user" to trigger?.get("user"),
                "parameters" to trigger?.get("parameters")
            ),
            "validationPhase" to "preExecution",
            "timestamp" to System.currentTimeMillis()
        )
    }
}
