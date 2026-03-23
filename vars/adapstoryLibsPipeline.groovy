// adapstoryLibsPipeline.groovy
// Entry point for Maven library pipelines (no Docker image).
// Replaces: master-pom-deploy, shared-libs-deploy pipelines.
//
// Usage:
//   @Library('adapstory-jenkins-shared-lib@main') _
//   adapstoryLibsPipeline(lib: 'master-pom', skipTests: true)
//   adapstoryLibsPipeline(lib: 'shared-libs', mavenDeps: true)

import ru.adapstory.jenkins.Constants

def call(Map config) {
    def lib = config.lib ?: error("adapstoryLibsPipeline: 'lib' is required")
    def mavenDeps = config.mavenDeps ?: false
    def skipTests = config.skipTests ?: false
    def gitBranch = config.gitBranch ?: 'main'

    def repoName = "adapstory-${lib}"
    def containers = mavenDeps ? ['maven', 'git', 'dind'] : ['maven', 'git']
    def timeoutMinutes = mavenDeps ? 30 : Constants.TIMEOUT_LIB_DEPLOY

    pipeline {
        agent none

        options {
            disableConcurrentBuilds()
            timeout(time: timeoutMinutes, unit: 'MINUTES')
            timestamps()
            buildDiscarder(logRotator(numToKeepStr: '20'))
            ansiColor('xterm')
        }

        parameters {
            string(name: 'GIT_BRANCH', defaultValue: gitBranch, description: 'Branch to build from')
            booleanParam(name: 'SKIP_TESTS', defaultValue: skipTests, description: 'Skip Maven tests')
        }

        stages {
            stage('Run Lib Pipeline') {
                steps {
                    script {
                        adapstoryPodTemplate(containers: containers) {
                            runLibPipeline(lib, repoName, mavenDeps, params.SKIP_TESTS ?: skipTests, params.GIT_BRANCH ?: gitBranch)
                        }
                    }
                }
            }
        }

        post {
            always {
                script {
                    notifyTelegram(service: lib, extra: "Branch: %60${params.GIT_BRANCH ?: gitBranch}%60")
                    cleanWs()
                }
            }
        }
    }
}

private void runLibPipeline(String lib, String repoName, boolean mavenDeps, boolean skipTests, String gitBranch) {
    def workDir = repoName

    stage('Checkout') {
        if (mavenDeps) {
            // shared-libs needs identity + master-pom deps
            dir('_deps/adapstory-master-pom') {
                git url: 'https://github.com/adapstory/adapstory-master-pom.git',
                    branch: 'main', credentialsId: Constants.CRED_GITHUB
            }
            dir('_deps/adapstory-identity') {
                git url: 'https://github.com/adapstory/adapstory-identity.git',
                    branch: 'main', credentialsId: Constants.CRED_GITHUB
            }
        }
        dir(workDir) {
            git url: "https://github.com/adapstory/${repoName}.git",
                branch: gitBranch, credentialsId: Constants.CRED_GITHUB
        }
    }

    stage('Maven Settings') {
        mavenSettings()
    }

    if (mavenDeps) {
        stage('Install Dependencies') {
            container('maven') {
                // Phase 0: parent BOM
                sh 'mvn install -f _deps/adapstory-master-pom/pom.xml -DskipTests -B -q'

                // Phase 1: shared-libs root + core
                sh "mvn install -N -f ${workDir}/pom.xml -DskipTests -B -q"
                sh """
                    mvn install -f ${workDir}/pom.xml \
                        -pl adapstory-build-tools,adapstory-domain-primitives,adapstory-commons \
                        -DskipTests -Dspotless.check.skip -Denforcer.skip -Djacoco.skip \
                        -Dmaven.javadoc.skip -Dmaven.source.skip -B -q
                """

                // Phase 2: identity-domain
                sh 'mvn install -N -f _deps/adapstory-identity/pom.xml -DskipTests -B -q'
                sh '''
                    mvn install -f _deps/adapstory-identity/pom.xml -pl identity-domain \
                        -DskipTests -Dspotless.check.skip -Dcheckstyle.skip -Dpmd.skip \
                        -Dspotbugs.skip -Denforcer.skip -Djacoco.skip -Dmaven.javadoc.skip \
                        -Dmaven.source.skip -Ddependency-check.skip -B -q
                '''
            }
        }
    }

    stage('Build & Test') {
        container('maven') {
            dir(workDir) {
                script {
                    if (skipTests) {
                        sh 'mvn verify -T 1C -Dmaven.test.skip=true -B'
                    } else {
                        sh 'mvn verify -T 1C -B'
                    }
                }
            }
        }

        if (mavenDeps) {
            junit testResults: "${workDir}/**/target/surefire-reports/TEST-*.xml,${workDir}/**/target/failsafe-reports/TEST-*.xml",
                  allowEmptyResults: true
        }
    }

    // Maven deploy (Nexus primary + GitHub Packages fallback)
    mavenDeploy(service: lib, workDir: workDir, repoName: repoName)
}

private void adapstoryPodTemplate(Map config, Closure body) {
    podTemplate(config, body)
}
