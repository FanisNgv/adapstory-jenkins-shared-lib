// adapstoryOrchestrator.groovy
// One-button orchestrator: builds ALL services in dependency order.
// Replaces: orchestrator-deploy-all.jenkinsfile
//
// Usage:
//   @Library('adapstory-jenkins-shared-lib@main') _
//   adapstoryOrchestrator()

import ru.adapstory.jenkins.Constants

def call(Map config = [:]) {
    pipeline {
        agent {
            kubernetes {
                yaml """
apiVersion: v1
kind: Pod
spec:
  containers:
  - name: git
    image: ${Constants.IMG_GIT}
    command: ["sleep"]
    args: ["infinity"]
    resources:
      requests: { cpu: "50m", memory: "64Mi" }
      limits:   { cpu: "200m", memory: "256Mi" }
"""
            }
        }

        options {
            timeout(time: Constants.TIMEOUT_ORCHESTRATOR, unit: 'MINUTES')
            timestamps()
            buildDiscarder(logRotator(numToKeepStr: '10'))
            ansiColor('xterm')
        }

        parameters {
            string(name: 'GIT_BRANCH', defaultValue: 'main', description: 'Branch for all services')
            booleanParam(name: 'SKIP_TESTS', defaultValue: false, description: 'Skip tests in all Java builds')

            // Phase 1: Foundation
            booleanParam(name: 'BUILD_MASTER_POM',   defaultValue: true, description: 'Phase 1: Deploy master-pom')
            booleanParam(name: 'BUILD_SHARED_LIBS',  defaultValue: true, description: 'Phase 1: Deploy shared-libs')

            // Phase 2: Backend
            booleanParam(name: 'BUILD_IDENTITY',             defaultValue: true, description: 'Phase 2: identity')
            booleanParam(name: 'BUILD_DATA_MODEL_ENGINE',    defaultValue: true, description: 'Phase 2: data-model-engine')
            booleanParam(name: 'BUILD_MULTI_TENANT_RUNTIME', defaultValue: true, description: 'Phase 2: multi-tenant-runtime')
            booleanParam(name: 'BUILD_PLUGIN_LIFECYCLE',     defaultValue: true, description: 'Phase 2: plugin-lifecycle')
            booleanParam(name: 'BUILD_PLUGIN_GATEWAY',       defaultValue: true, description: 'Phase 2: plugin-gateway')
            booleanParam(name: 'BUILD_BFF_ADMIN',            defaultValue: true, description: 'Phase 2: bff-admin')
            booleanParam(name: 'BUILD_BFF_STUDENT',          defaultValue: true, description: 'Phase 2: bff-student')

            // Phase 3: Frontend
            booleanParam(name: 'BUILD_FRONTEND_STUDENT', defaultValue: true, description: 'Phase 3: Frontend student')
            booleanParam(name: 'BUILD_FRONTEND_ADMIN',   defaultValue: true, description: 'Phase 3: Frontend admin')
            booleanParam(name: 'BUILD_LANDING',          defaultValue: true, description: 'Phase 3: Landing')

            // Phase 4: Keycloak
            booleanParam(name: 'BUILD_KEYCLOAK', defaultValue: true, description: 'Phase 4: Keycloak')
        }

        stages {
            stage('Init') {
                steps {
                    script {
                        env.RESULTS = ''
                        currentBuild.description = "Branch: ${params.GIT_BRANCH}"
                    }
                }
            }

            // Phase 1: Foundation
            stage('Phase 1: Foundation') {
                stages {
                    stage('master-pom') {
                        when { expression { params.BUILD_MASTER_POM } }
                        steps { script { callJob('adapstory-master-pom', [
                            string(name: 'GIT_BRANCH', value: params.GIT_BRANCH)
                        ]) } }
                    }
                    stage('shared-libs') {
                        when { expression { params.BUILD_SHARED_LIBS } }
                        steps { script { callJob('adapstory-shared-libs', [
                            string(name: 'GIT_BRANCH', value: params.GIT_BRANCH),
                            booleanParam(name: 'SKIP_TESTS', value: params.SKIP_TESTS)
                        ]) } }
                    }
                }
            }

            // Phase 2: Backend (sequential — K3s single-node)
            // Each service wrapped in catchError: failure of one does NOT block the rest
            stage('Phase 2: Backend') {
                stages {
                    stage('identity') {
                        when { expression { params.BUILD_IDENTITY } }
                        steps { catchError(buildResult: 'UNSTABLE', stageResult: 'FAILURE') {
                            script { callDeployDev('adapstory-identity') }
                        } }
                    }
                    stage('data-model-engine') {
                        when { expression { params.BUILD_DATA_MODEL_ENGINE } }
                        steps { catchError(buildResult: 'UNSTABLE', stageResult: 'FAILURE') {
                            script { callDeployDev('adapstory-data-model-engine') }
                        } }
                    }
                    stage('multi-tenant-runtime') {
                        when { expression { params.BUILD_MULTI_TENANT_RUNTIME } }
                        steps { catchError(buildResult: 'UNSTABLE', stageResult: 'FAILURE') {
                            script { callDeployDev('adapstory-multi-tenant-runtime') }
                        } }
                    }
                    stage('plugin-lifecycle') {
                        when { expression { params.BUILD_PLUGIN_LIFECYCLE } }
                        steps { catchError(buildResult: 'UNSTABLE', stageResult: 'FAILURE') {
                            script { callDeployDev('adapstory-plugin-lifecycle') }
                        } }
                    }
                    stage('plugin-gateway') {
                        when { expression { params.BUILD_PLUGIN_GATEWAY } }
                        steps { catchError(buildResult: 'UNSTABLE', stageResult: 'FAILURE') {
                            script { callDeployDev('adapstory-plugin-gateway') }
                        } }
                    }
                    stage('bff-admin') {
                        when { expression { params.BUILD_BFF_ADMIN } }
                        steps { catchError(buildResult: 'UNSTABLE', stageResult: 'FAILURE') {
                            script { callDeployDev('adapstory-bff-admin') }
                        } }
                    }
                    stage('bff-student') {
                        when { expression { params.BUILD_BFF_STUDENT } }
                        steps { catchError(buildResult: 'UNSTABLE', stageResult: 'FAILURE') {
                            script { callDeployDev('adapstory-bff-student') }
                        } }
                    }
                }
            }

            // Phase 3: Frontend (each non-blocking)
            stage('Phase 3: Frontend') {
                stages {
                    stage('frontend-student') {
                        when { expression { params.BUILD_FRONTEND_STUDENT } }
                        steps { catchError(buildResult: 'UNSTABLE', stageResult: 'FAILURE') {
                            script { callJob('adapstory-frontend', [
                                string(name: 'APP_NAME', value: 'student'),
                                string(name: 'GIT_BRANCH', value: params.GIT_BRANCH)
                            ]) }
                        } }
                    }
                    stage('frontend-admin') {
                        when { expression { params.BUILD_FRONTEND_ADMIN } }
                        steps { catchError(buildResult: 'UNSTABLE', stageResult: 'FAILURE') {
                            script { callJob('adapstory-frontend', [
                                string(name: 'APP_NAME', value: 'admin'),
                                string(name: 'GIT_BRANCH', value: params.GIT_BRANCH)
                            ]) }
                        } }
                    }
                    stage('landing') {
                        when { expression { params.BUILD_LANDING } }
                        steps { catchError(buildResult: 'UNSTABLE', stageResult: 'FAILURE') {
                            script { callJob('landing-build', [
                                string(name: 'GIT_BRANCH', value: params.GIT_BRANCH)
                            ]) }
                        } }
                    }
                }
            }

            // Phase 4: Keycloak (non-blocking)
            stage('Phase 4: Keycloak') {
                when { expression { params.BUILD_KEYCLOAK } }
                steps {
                    catchError(buildResult: 'UNSTABLE', stageResult: 'FAILURE') {
                        script { callJob('keycloak-build', [
                            string(name: 'GIT_BRANCH', value: params.GIT_BRANCH)
                        ]) }
                    }
                }
            }
        }

        post {
            always {
                script {
                    def summary = buildSummary()
                    def status = currentBuild.currentResult ?: 'UNKNOWN'
                    currentBuild.description = "${status} | Branch: ${params.GIT_BRANCH}\n${summary}"

                    notifyTelegram(
                        service: 'Full Deploy Orchestrator',
                        extra: "Branch: %60${params.GIT_BRANCH}%60%0A%0A${summary}"
                    )
                    cleanWs()
                }
            }
        }
    }
}

def callDeployDev(String serviceName) {
    callJob('deploy-dev-v2', [
        string(name: 'SERVICE', value: serviceName),
        string(name: 'GIT_BRANCH', value: params.GIT_BRANCH),
        booleanParam(name: 'SKIP_TESTS', value: params.SKIP_TESTS)
    ])
}

def callJob(String jobName, List jobParams) {
    def stageName = env.STAGE_NAME
    try {
        def result = build(
            job: jobName,
            parameters: jobParams,
            wait: true,
            propagate: false
        )
        def buildResult = result.result
        env.RESULTS = (env.RESULTS ?: '') + "${stageName}=${buildResult},"

        if (buildResult == 'FAILURE') {
            error "${jobName} FAILED (build #${result.number}). Check: ${result.absoluteUrl}"
        } else if (buildResult == 'ABORTED') {
            unstable "${jobName} was ABORTED"
        } else if (buildResult == 'UNSTABLE') {
            unstable "${jobName} is UNSTABLE"
        }
        echo "${stageName}: ${buildResult} → ${result.absoluteUrl}"
    } catch (Exception e) {
        env.RESULTS = (env.RESULTS ?: '') + "${stageName}=FAILED,"
        throw e
    }
}

def buildSummary() {
    def results = env.RESULTS ?: ''
    if (!results) return 'No services were built'

    return results.split(',').findAll { it }.collect { entry ->
        def parts = entry.split('=')
        def name = parts[0]
        def status = parts.size() > 1 ? parts[1] : 'UNKNOWN'
        def icon = (status == 'SUCCESS') ? '✅' : (status == 'UNSTABLE') ? '⚠️' : '❌'
        "${icon} ${name}"
    }.join('%0A')
}
