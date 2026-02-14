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

import com.netflix.spinnaker.kork.plugins.api.PluginConfiguration

/**
 * Configuration for the Policy Plugin.
 *
 * These settings can be configured in orca.yml under:
 * spinnaker.extensibility.plugins.MyOrca.PolicyEngine.config
 */
@PluginConfiguration("orca.policy")
data class PolicyConfiguration(
    /**
     * Enable/disable the policy plugin
     */
    var enabled: Boolean = true,

    /**
     * URL of the Open Policy Agent server
     */
    var policyApiUrl: String = "http://localhost:8181/v1/data",

    /**
     * Timeout for policy API calls in milliseconds
     */
    var policyApiTimeout: Int = 5000,

    /**
     * If true, fail execution when policy check fails
     * If false, allow execution on policy error (fail-open mode)
     */
    var failOnPolicyError: Boolean = true,

    /**
     * Enable audit logging to OPA
     */
    var auditEnabled: Boolean = true,

    /**
     * Maximum task backoff time in seconds
     */
    var maxTaskBackoffSeconds: Long = 120,

    /**
     * Redact sensitive outputs from task results
     */
    var redactSensitiveOutputs: Boolean = true,

    /**
     * List of allowed applications (empty = all allowed)
     */
    var allowedApplications: List<String> = emptyList(),

    /**
     * List of blocked stage types
     */
    var blockedStageTypes: List<String> = emptyList(),

    /**
     * List of sensitive field names to redact
     */
    var sensitiveFields: List<String> = listOf(
        "password", "secret", "token", "apiKey", "credentials",
        "privateKey", "accessKey", "secretKey"
    )
)
