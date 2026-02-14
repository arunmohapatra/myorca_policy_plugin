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

import org.pf4j.Plugin
import org.pf4j.PluginWrapper
import org.slf4j.LoggerFactory

/**
 * Main plugin class for the Orca Policy Engine.
 *
 * This plugin integrates with Open Policy Agent (OPA) to enforce policies
 * on Spinnaker pipeline executions and task operations.
 */
class PolicyPlugin(wrapper: PluginWrapper) : Plugin(wrapper) {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun start() {
        log.info("========================================")
        log.info("Open Access Policy Plugin Started")
        log.info("Version: ${wrapper.descriptor.version}")
        log.info("========================================")
    }

    override fun stop() {
        log.info("Open Access Policy Plugin Stopped")
    }
}
