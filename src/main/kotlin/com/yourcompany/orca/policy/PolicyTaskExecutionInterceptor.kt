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
import com.netflix.spinnaker.orca.api.pipeline.Task
import com.netflix.spinnaker.orca.api.pipeline.TaskExecutionInterceptor
import com.netflix.spinnaker.orca.api.pipeline.TaskResult
import com.netflix.spinnaker.orca.api.pipeline.models.ExecutionStatus
import com.netflix.spinnaker.orca.api.pipeline.models.StageExecution
import org.pf4j.Extension
import org.slf4j.LoggerFactory
import java.util.concurrent.TimeUnit

/**
 * Interceptor that enforces policies before and after each task execution.
 *
 * This runs for every task in every stage, providing fine-grained
 * runtime policy enforcement.
 */
@Extension
class PolicyTaskExecutionInterceptor(
    private val policyConfig: PolicyConfiguration,
    private val policyClient: OpenAccessPolicyClient
) : TaskExecutionInterceptor {

    private val log = LoggerFactory.getLogger(javaClass)

    constructor() : this(
        PolicyConfiguration(),
        OpenAccessPolicyClient(PolicyConfiguration(), ObjectMapper())
    )

    /**
     * Limit maximum task backoff to ensure policy locks don't expire
     */
    override fun maxTaskBackoff(): Long {
        return TimeUnit.SECONDS.toMillis(policyConfig.maxTaskBackoffSeconds)
    }

    /**
     * Called BEFORE each task executes - enforce runtime policies
     */
    override fun beforeTaskExecution(task: Task, stage: StageExecution): StageExecution {
        if (!policyConfig.enabled) {
            return stage
        }

        val execution = stage.execution
        val taskClass = task.javaClass.simpleName

        log.debug(
            "Policy check before task: $taskClass in stage: ${stage.type} " +
            "(execution: ${execution.id})"
        )

        try {
            // Build runtime policy request
            val policyInput = buildTaskPolicyInput(
                phase = "beforeTask",
                task = task,
                stage = stage
            )

            // Evaluate policy
            val policyResult = policyClient.evaluatePolicy(
                policyPath = "spinnaker/orca/task/allow",
                input = policyInput
            )

            if (!policyResult.allowed) {
                log.warn(
                    "Task execution denied: $taskClass in ${execution.application} - " +
                    "${policyResult.reason}"
                )

                // Inject denial reason into stage context
                stage.context["policyDenied"] = true
                stage.context["policyReason"] = policyResult.reason
                stage.context["policyViolations"] = policyResult.violations
                stage.context["policyDecisionId"] = policyResult.decisionId

                throw PolicyViolationException(
                    message = "Task execution denied by policy: ${policyResult.reason}",
                    violations = policyResult.violations,
                    decision = policyResult.decision
                )
            }

            // Inject policy approval into stage context
            stage.context["policyApproved"] = true
            stage.context["policyDecisionId"] = policyResult.decisionId
            stage.context["policyEvaluatedAt"] = System.currentTimeMillis()

            log.debug("Task execution approved: $taskClass (decision: ${policyResult.decisionId})")
            return stage

        } catch (e: PolicyViolationException) {
            // Audit denial
            policyClient.auditTaskFailure(
                executionId = execution.id,
                stageId = stage.id,
                taskName = taskClass,
                error = "Policy violation: ${e.message}"
            )
            throw e
        } catch (e: Exception) {
            log.error("Error evaluating task policy: $taskClass", e)

            // Fail closed or open based on configuration
            if (policyConfig.failOnPolicyError) {
                throw PolicyEvaluationException(
                    "Failed to evaluate task policy: ${e.message}",
                    e
                )
            } else {
                log.warn("Policy evaluation failed but failOnPolicyError=false, allowing task")
                return stage
            }
        }
    }

    /**
     * Called AFTER each task completes successfully
     */
    override fun afterTaskExecution(
        task: Task,
        stage: StageExecution,
        taskResult: TaskResult
    ): TaskResult {
        if (!policyConfig.enabled) {
            return taskResult
        }

        val taskClass = task.javaClass.simpleName
        val execution = stage.execution

        log.debug(
            "Policy check after task: $taskClass - status: ${taskResult.status} " +
            "(execution: ${execution.id})"
        )

        try {
            // Audit task completion
            if (policyConfig.auditEnabled) {
                policyClient.auditTaskExecution(
                    executionId = execution.id,
                    stageId = stage.id,
                    taskName = taskClass,
                    status = taskResult.status.toString(),
                    outputs = taskResult.outputs,
                    context = taskResult.context
                )
            }

            // Optionally redact sensitive outputs
            return if (policyConfig.redactSensitiveOutputs) {
                redactSensitiveData(taskResult)
            } else {
                taskResult
            }

        } catch (e: Exception) {
            log.warn("Error in post-task policy processing: $taskClass", e)
            // Don't fail the task if post-processing fails
            return taskResult
        }
    }

    /**
     * Called in finally block - ALWAYS executes even on errors
     */
    override fun finallyAfterTaskExecution(
        task: Task,
        stage: StageExecution,
        taskResult: TaskResult?,
        exception: Exception?
    ) {
        if (!policyConfig.enabled) {
            return
        }

        val taskClass = task.javaClass.simpleName
        val execution = stage.execution

        try {
            if (exception != null) {
                log.warn(
                    "Task failed: $taskClass - ${exception.message} " +
                    "(execution: ${execution.id})"
                )

                // Audit failure
                if (policyConfig.auditEnabled) {
                    policyClient.auditTaskFailure(
                        executionId = execution.id,
                        stageId = stage.id,
                        taskName = taskClass,
                        error = exception.message ?: "Unknown error"
                    )
                }
            }

            // Clean up policy context from stage
            stage.context.remove("policyApproved")

        } catch (e: Exception) {
            log.error("Error in policy cleanup for task: $taskClass", e)
            // Never throw here - we're in a finally block
        }
    }

    /**
     * Build the policy input for task evaluation
     */
    private fun buildTaskPolicyInput(
        phase: String,
        task: Task,
        stage: StageExecution
    ): Map<String, Any> {
        val execution = stage.execution

        return mapOf(
            "phase" to phase,
            "task" to mapOf(
                "name" to task.javaClass.simpleName,
                "type" to task.javaClass.name,
                "extensionClass" to task.extensionClass?.name
            ),
            "stage" to mapOf(
                "id" to stage.id,
                "type" to stage.type,
                "name" to stage.name,
                "refId" to stage.refId,
                "context" to sanitizeContext(stage.context),
                "status" to stage.status.toString(),
                "startTime" to stage.startTime,
                "synthetic" to (stage.syntheticStageOwner != null)
            ),
            "execution" to mapOf(
                "id" to execution.id,
                "application" to execution.application,
                "name" to execution.name,
                "type" to execution.type.toString(),
                "user" to execution.authentication?.user,
                "authenticated" to (execution.authentication != null),
                "trigger" to mapOf(
                    "type" to execution.trigger.type,
                    "user" to execution.trigger.user,
                    "parameters" to execution.trigger.parameters
                ),
                "status" to execution.status.toString()
            ),
            "timestamp" to System.currentTimeMillis()
        )
    }

    /**
     * Sanitize stage context to remove sensitive data before sending to OPA
     */
    private fun sanitizeContext(context: Map<String, Any>): Map<String, Any> {
        val sanitized = context.toMutableMap()

        policyConfig.sensitiveFields.forEach { field ->
            if (sanitized.containsKey(field)) {
                sanitized[field] = "***REDACTED***"
            }
        }

        return sanitized
    }

    /**
     * Redact sensitive data from task result
     */
    private fun redactSensitiveData(taskResult: TaskResult): TaskResult {
        val redactedOutputs = taskResult.outputs.toMutableMap()
        val redactedContext = taskResult.context.toMutableMap()

        policyConfig.sensitiveFields.forEach { field ->
            if (redactedOutputs.containsKey(field)) {
                redactedOutputs[field] = "***REDACTED***"
            }
            if (redactedContext.containsKey(field)) {
                redactedContext[field] = "***REDACTED***"
            }
        }

        return TaskResult.builder(taskResult.status)
            .context(redactedContext)
            .outputs(redactedOutputs)
            .build()
    }
}
