# Pipeline Policy for Spinnaker Orca
# This policy validates pipeline configurations before execution

package spinnaker.orca.pipeline

import future.keywords.if
import future.keywords.in

default allow = false

# Allow pipeline if all conditions pass
allow if {
    not blocked_application
    not forbidden_stages
    not dangerous_dependencies
    valid_trigger
}

# Block specific applications for non-admin users
blocked_application if {
    input.application == "production"
    not is_admin_user
}

blocked_application if {
    input.application in ["critical", "infrastructure"]
    not is_service_account
}

# Forbid destructive operations without manual approval
forbidden_stages if {
    some stage in input.stages
    stage.type in [
        "destroyServerGroup",
        "scaleDownCluster",
        "disableCluster",
        "deleteManifest"
    ]
    input.trigger.type != "manual"
}

# Forbid stages that depend on non-existent stages
dangerous_dependencies if {
    some stage in input.stages
    some refId in stage.requisiteStageRefIds
    not stage_exists(refId)
}

# Validate trigger has authenticated user
valid_trigger if {
    input.trigger.user != null
    input.trigger.user != ""
}

# Helper: Check if user is admin
is_admin_user if {
    endswith(input.trigger.user, "@admin.com")
}

is_admin_user if {
    input.trigger.user == "admin@company.com"
}

# Helper: Check if trigger is from service account
is_service_account if {
    startswith(input.trigger.user, "service-account-")
}

# Helper: Check if stage exists in pipeline
stage_exists(refId) if {
    some stage in input.stages
    stage.refId == refId
}

# Provide human-readable reason for denial
reason := "Production application requires admin access" if {
    blocked_application
    input.application == "production"
}

reason := "Critical infrastructure requires service account" if {
    blocked_application
    input.application in ["critical", "infrastructure"]
}

reason := "Destructive stages require manual trigger" if {
    forbidden_stages
}

reason := "Pipeline has invalid stage dependencies" if {
    dangerous_dependencies
}

reason := "Pipeline trigger must have authenticated user" if {
    not valid_trigger
}

# Collect all policy violations
violations[msg] if {
    blocked_application
    msg := sprintf("User '%v' lacks permissions for application '%v'", [
        input.trigger.user,
        input.application
    ])
}

violations[msg] if {
    forbidden_stages
    some stage in input.stages
    stage.type in [
        "destroyServerGroup",
        "scaleDownCluster",
        "disableCluster"
    ]
    msg := sprintf("Destructive stage '%v' requires manual approval", [stage.type])
}

violations[msg] if {
    dangerous_dependencies
    some stage in input.stages
    some refId in stage.requisiteStageRefIds
    not stage_exists(refId)
    msg := sprintf("Stage '%v' depends on non-existent stage '%v'", [
        stage.name,
        refId
    ])
}

violations[msg] if {
    not valid_trigger
    msg := "Pipeline trigger missing authenticated user"
}

# Metadata for audit and reporting
metadata := {
    "policy": "spinnaker.orca.pipeline",
    "version": "1.0.0",
    "evaluatedAt": time.now_ns(),
    "application": input.application
}
