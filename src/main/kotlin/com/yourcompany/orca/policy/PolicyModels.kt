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

import java.util.UUID

/**
 * Result of a policy evaluation
 */
data class PolicyResult(
    val allowed: Boolean,
    val reason: String,
    val violations: List<String> = emptyList(),
    val decision: Any? = null,
    val decisionId: String = UUID.randomUUID().toString()
)

/**
 * OPA response structure
 */
data class OPAResponse(
    val result: OPADecision?
)

/**
 * OPA decision structure
 */
data class OPADecision(
    val allow: Boolean,
    val reason: String?,
    val violations: List<String>?,
    val metadata: Map<String, Any>? = null
)

/**
 * Exception thrown when a policy is violated
 */
class PolicyViolationException(
    message: String,
    val violations: List<String> = emptyList(),
    val decision: Any? = null
) : RuntimeException(message)

/**
 * Exception thrown when policy evaluation fails
 */
class PolicyEvaluationException(
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)
