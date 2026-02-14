# Orca Policy Plugin

A Spinnaker Orca plugin that integrates with Open Policy Agent (OPA) to enforce policies on pipeline executions and task operations.

[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](https://opensource.org/licenses/Apache-2.0)
[![Spinnaker](https://img.shields.io/badge/Spinnaker-1.28+-blue.svg)](https://spinnaker.io)
[![OPA](https://img.shields.io/badge/OPA-0.40+-blue.svg)](https://www.openpolicyagent.org)

## Overview

This plugin provides comprehensive policy enforcement for Spinnaker Orca by integrating with Open Policy Agent (OPA). It enforces policies at two critical points:


1. **Pre-Execution Validation** (`ExecutionPreprocessor`) - Validates pipeline configuration before execution starts
2. **Runtime Task Enforcement** (`TaskExecutionInterceptor`) - Enforces policies before and after each task execution

## Features

- ✅ Pre-execution pipeline configuration validation
- ✅ Runtime task-level policy enforcement
- ✅ Integration with Open Policy Agent (OPA)
- ✅ Comprehensive audit logging
- ✅ Sensitive data redaction
- ✅ Configurable failure modes (fail-open/fail-closed)
- ✅ Custom policy decision tracking
- ✅ Support for both pipelines and orchestrations

## Architecture

```
Pipeline Submission
    ↓
ExecutionPreprocessor
    → Validate pipeline config
    → Check stage types, dependencies, triggers
    → ❌ Reject if policy violation
    ↓
Execution Starts
    ↓
For Each Task:
    TaskExecutionInterceptor.beforeTaskExecution()
        → Check runtime permissions
        → Validate resource quotas
        → ❌ Deny if policy violation
    ↓
    Task.execute()
    ↓
    TaskExecutionInterceptor.afterTaskExecution()
        → Audit execution
        → Redact sensitive data
    ↓
    TaskExecutionInterceptor.finallyAfterTaskExecution()
        → Cleanup resources
```

## Prerequisites

- Spinnaker 1.28 or later
- Orca service
- Open Policy Agent (OPA) server
- Java 11 or later (for building)

## Quick Start

### 1. Build the Plugin

```bash
./gradlew build
```

The plugin JAR will be created at `build/libs/orca-policy-plugin-1.0.0.jar`

### 2. Deploy OPA Server

```bash
docker-compose up -d
```

This starts OPA on `http://localhost:8181` with the example policies loaded.

### 3. Install Plugin in Orca

#### Option A: Via Plugin Repository (Recommended)

Add to `orca.yml`:

```yaml
spinnaker:
  extensibility:
    plugins-root-path: /opt/orca/plugins
    plugins:
      MyOrca.PolicyEngine:
        enabled: true
        version: 1.0.0
        extensions:
          MyOrca.policyEngine:
            enabled: true
            config:
              policyApiUrl: http://opa-server:8181/v1/data
              policyApiTimeout: 5000
              failOnPolicyError: true
              auditEnabled: true
              maxTaskBackoffSeconds: 120
              redactSensitiveOutputs: true
```

#### Option B: Local Plugin

1. Copy `orca-policy-plugin-1.0.0.jar` to `/opt/orca/plugins/`
2. Configure in `orca.yml` (same as above)
3. Restart Orca

### 4. Verify Installation

```bash
# Check Orca logs
tail -f /var/log/spinnaker/orca/orca.log | grep -i policy

# You should see:
# "Open Access Policy Plugin started"
```

### 5. Test Policy Enforcement

Submit a test pipeline:

```bash
curl -X POST http://localhost:8083/orchestrate \
  -H "Content-Type: application/json" \
  -d @examples/test-pipeline.json
```

## Configuration

### Plugin Configuration

All configuration is done in `orca.yml`:

```yaml
spinnaker:
  extensibility:
    plugins:
      MyOrca.PolicyEngine:
        enabled: true
        extensions:
          MyOrca.policyEngine:
            config:
              # Enable/disable plugin
              enabled: true

              # OPA server URL
              policyApiUrl: http://opa-server:8181/v1/data

              # Timeout for policy API calls (ms)
              policyApiTimeout: 5000

              # Fail execution if policy check fails
              failOnPolicyError: true

              # Enable audit logging
              auditEnabled: true

              # Maximum task backoff time (seconds)
              maxTaskBackoffSeconds: 120

              # Redact sensitive outputs
              redactSensitiveOutputs: true

              # Optional: Allowed applications (empty = all)
              allowedApplications: []

              # Optional: Blocked stage types
              blockedStageTypes: []
```

### OPA Policies

Policies are written in Rego and stored in the `policies/` directory.

#### Pipeline Policy (`policies/pipeline.rego`)

```rego
package spinnaker.orca.pipeline

default allow = false

# Allow pipeline if all conditions pass
allow {
    not blocked_application
    not forbidden_stages
    valid_trigger
}

# Block production deploys for non-admins
blocked_application {
    input.application == "production"
    input.trigger.user != "admin@company.com"
}

# Forbid destructive operations without manual approval
forbidden_stages {
    some stage in input.stages
    stage.type in ["destroyServerGroup", "scaleDownCluster"]
    input.trigger.type != "manual"
}

# Require authenticated user
valid_trigger {
    input.trigger.user != null
}

# Provide human-readable reason
reason = "Production requires admin access" {
    blocked_application
}

reason = "Destructive stages require manual trigger" {
    forbidden_stages
}

reason = "Authenticated user required" {
    not valid_trigger
}

# Collect all violations
violations[msg] {
    blocked_application
    msg := "User lacks admin privileges for production"
}

violations[msg] {
    forbidden_stages
    msg := "Destructive operations require manual approval"
}

violations[msg] {
    not valid_trigger
    msg := "Missing authenticated user"
}
```

#### Task Policy (`policies/task.rego`)

```rego
package spinnaker.orca.task

default allow = true

# Deny specific tasks in production
allow = false {
    input.execution.application == "production"
    input.task.name in ["DestroyServerGroupTask", "DisableServerGroupTask"]
    not is_admin
}

# Check if user is admin
is_admin {
    input.execution.user == "admin@company.com"
}

is_admin {
    startswith(input.execution.user, "service-account-")
}

reason = "Production operations require admin access" {
    not allow
}

violations[msg] {
    not allow
    msg := sprintf("Task %v denied for user %v", [
        input.task.name,
        input.execution.user
    ])
}
```

## Policy Input Schema

### ExecutionPreprocessor Input

```json
{
  "application": "myapp",
  "pipelineName": "Deploy to Production",
  "stages": [
    {
      "type": "deploy",
      "name": "Deploy Stage",
      "requisiteStageRefIds": []
    }
  ],
  "trigger": {
    "type": "manual",
    "user": "user@company.com"
  },
  "validationPhase": "preExecution"
}
```

### TaskExecutionInterceptor Input

```json
{
  "phase": "beforeTask",
  "task": {
    "name": "CreateServerGroupTask",
    "type": "com.netflix.spinnaker.orca.clouddriver.tasks.servergroup.CreateServerGroupTask"
  },
  "stage": {
    "id": "01H2X3Y4Z5",
    "type": "deploy",
    "name": "Deploy",
    "context": {
      "account": "production",
      "region": "us-east-1"
    },
    "status": "RUNNING"
  },
  "execution": {
    "id": "01H2X3Y4Z5A6B7C8D9",
    "application": "myapp",
    "name": "Deploy Pipeline",
    "type": "PIPELINE",
    "user": "user@company.com",
    "trigger": {
      "type": "manual"
    }
  }
}
```

## Policy Response Schema

```json
{
  "result": {
    "allow": true,
    "reason": "Policy evaluation successful",
    "violations": [],
    "metadata": {
      "decision_id": "abc-123",
      "timestamp": "2024-01-01T00:00:00Z"
    }
  }
}
```

## Development

### Project Structure

```
orca-policy-plugin/
├── src/
│   ├── main/
│   │   ├── kotlin/
│   │   │   └── com/yourcompany/orca/policy/
│   │   │       ├── PolicyPlugin.kt
│   │   │       ├── PolicyConfiguration.kt
│   │   │       ├── PolicyExecutionPreprocessor.kt
│   │   │       ├── PolicyTaskExecutionInterceptor.kt
│   │   │       ├── OpenAccessPolicyClient.kt
│   │   │       └── PolicyModels.kt
│   │   └── resources/
│   │       ├── META-INF/
│   │       │   └── MANIFEST.MF
│   │       └── plugin.properties
│   └── test/
│       └── kotlin/
│           └── com/yourcompany/orca/policy/
│               ├── PolicyExecutionPreprocessorTest.kt
│               └── PolicyTaskExecutionInterceptorTest.kt
├── policies/
│   ├── pipeline.rego
│   ├── task.rego
│   └── audit.rego
├── examples/
│   ├── test-pipeline.json
│   └── orca-config.yml
├── docker-compose.yml
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
└── README.md
```

### Building from Source

```bash
# Clone repository
git clone https://github.com/arunmohapatra/orca-policy-plugin.git
cd orca-policy-plugin

# Build
./gradlew build

# Run tests
./gradlew test

# Build plugin JAR
./gradlew releaseBundle
```

### Testing

```bash
# Unit tests
./gradlew test

# Integration tests with OPA
./gradlew integrationTest

# Run with test coverage
./gradlew test jacocoTestReport
```

### Local Development

1. Start OPA server:
```bash
docker-compose up -d
```

2. Run Orca locally with plugin:
```bash
PLUGIN_PATH=$(pwd)/build/libs ./gradlew :orca-web:run
```

3. Test policy enforcement:
```bash
# Should succeed
curl -X POST http://localhost:8083/orchestrate \
  -H "Content-Type: application/json" \
  -d @examples/allowed-pipeline.json

# Should fail with policy violation
curl -X POST http://localhost:8083/orchestrate \
  -H "Content-Type: application/json" \
  -d @examples/denied-pipeline.json
```

## Monitoring

### Metrics

The plugin exposes the following metrics:

- `orca.policy.preprocessor.evaluations` - Count of preprocessor evaluations
- `orca.policy.preprocessor.denials` - Count of denied pipelines
- `orca.policy.interceptor.evaluations` - Count of task evaluations
- `orca.policy.interceptor.denials` - Count of denied tasks
- `orca.policy.api.latency` - OPA API call latency
- `orca.policy.api.errors` - Count of OPA API errors

### Logs

Policy decisions are logged at INFO level:

```
INFO  c.y.o.p.PolicyExecutionPreprocessor - Validating pipeline: myapp/Deploy
INFO  c.y.o.p.PolicyExecutionPreprocessor - Pipeline approved: myapp/Deploy
WARN  c.y.o.p.PolicyTaskExecutionInterceptor - Task denied: CreateServerGroup
```

### Audit Events

Audit events are sent to OPA's audit endpoint and include:

```json
{
  "eventType": "task.execution",
  "executionId": "01H2X3Y4Z5",
  "stageId": "01H2X3Y4Z6",
  "taskName": "CreateServerGroupTask",
  "status": "SUCCEEDED",
  "timestamp": 1234567890,
  "outputs": {},
  "context": {}
}
```

## Troubleshooting

### Plugin Not Loading

Check Orca logs for:
```
ERROR Failed to load plugin: MyOrca.PolicyEngine
```

Solutions:
- Verify plugin JAR is in correct location
- Check plugin.properties configuration
- Ensure Orca version compatibility

### Policy Violations Not Working

Check:
1. OPA server is running: `curl http://localhost:8181/health`
2. Policies are loaded: `curl http://localhost:8181/v1/policies`
3. Test policy directly:
```bash
curl -X POST http://localhost:8181/v1/data/spinnaker/orca/pipeline/allow \
  -d @test-input.json
```

### OPA Timeout Errors

If you see timeout errors:
- Increase `policyApiTimeout` in configuration
- Check OPA server performance
- Optimize Rego policies (avoid expensive operations)

### Fail-Open vs Fail-Closed

Configure behavior when OPA is unavailable:

```yaml
# Fail-closed (reject on error) - RECOMMENDED for production
failOnPolicyError: true

# Fail-open (allow on error) - useful for testing
failOnPolicyError: false
```

## Security Considerations

1. **Network Security**: Secure communication between Orca and OPA
   - Use HTTPS for OPA API
   - Enable mutual TLS if possible
   - Restrict network access to OPA

2. **Policy Security**: Protect policy definitions
   - Store policies in version control
   - Review policy changes
   - Test policies before deployment

3. **Sensitive Data**: Redact sensitive information
   - Enable `redactSensitiveOutputs: true`
   - Configure sensitive field names
   - Audit data access

## Performance

### Expected Impact

- **ExecutionPreprocessor**: ~10-50ms per pipeline submission
- **TaskExecutionInterceptor**: ~5-20ms per task
- **OPA Query**: ~1-10ms (depending on policy complexity)

### Optimization Tips

1. **Cache Policy Decisions**: Implement caching for repeated evaluations
2. **Optimize Rego Policies**: Avoid expensive operations in hot paths
3. **Tune Timeouts**: Balance between availability and security
4. **Monitor Metrics**: Track latency and adjust as needed

## Contributing

Contributions are welcome! Please see [CONTRIBUTING.md](CONTRIBUTING.md) for details.

### Development Setup

1. Fork the repository
2. Create a feature branch
3. Make your changes
4. Add tests
5. Submit a pull request

### Code Style

- Follow Kotlin coding conventions
- Use meaningful variable names
- Add KDoc comments for public APIs
- Write tests for new features

## License

Apache License 2.0 - see [LICENSE](LICENSE) for details.

## Support

- **Issues**: https://github.com/arunmohapatra/orca-policy-plugin/issues
- **Discussions**: https://github.com/arunmohapatra/orca-policy-plugin/discussions
- **Spinnaker Slack**: #spinnaker-plugins

## Acknowledgments

- Inspired by MyOrca's Policy Engine
- Built on Open Policy Agent (OPA)
- Powered by Spinnaker's plugin framework

## Changelog

### v1.0.0 (2024-01-01)
- Initial release
- ExecutionPreprocessor support
- TaskExecutionInterceptor support
- OPA integration
- Audit logging
- Sensitive data redaction

---

**Made with ❤️ for the Spinnaker community**
