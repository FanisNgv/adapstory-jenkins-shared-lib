// adapstoryKeycloakPipeline.groovy
// Entry point for Keycloak custom image build.
// Replaces: keycloak-build.jenkinsfile
//
// TWO MODES:
//   Prebuilt (default): Official base image + SPI JARs + theme. Fast (~5 min).
//   Source: Build Keycloak from source. Slow (~30 min), 8Gi Maven.
//
// Usage:
//   @Library('adapstory-jenkins-shared-lib@main') _
//   adapstoryKeycloakPipeline()
//   adapstoryKeycloakPipeline(buildFromSource: true)

import ru.adapstory.jenkins.Constants

def call(Map config = [:]) {
    def kcBaseVersion = config.kcBaseVersion ?: '26.5.3'

    pipeline {
        agent none

        options {
            disableConcurrentBuilds()
            timeout(time: Constants.TIMEOUT_KEYCLOAK_BUILD, unit: 'MINUTES')
            timestamps()
            buildDiscarder(logRotator(numToKeepStr: '10'))
            ansiColor('xterm')
        }

        parameters {
            string(name: 'TAG', defaultValue: '', description: 'Docker image tag (auto-generated if empty)')
            string(name: 'GIT_BRANCH', defaultValue: 'main', description: 'adapstory-ai-lms branch')
            booleanParam(name: 'BUILD_FROM_SOURCE', defaultValue: false,
                description: 'Build Keycloak from source (slow, 30 min). Default: use official base image')
        }

        stages {
            stage('Run Keycloak Pipeline') {
                steps {
                    script {
                        adapstoryPodTemplate(containers: ['maven', 'node', 'kaniko', 'trivy', 'git']) {
                            runKeycloakPipeline(kcBaseVersion)
                        }
                    }
                }
            }
        }

        post {
            always {
                script {
                    def mode = params.BUILD_FROM_SOURCE ? 'source' : 'prebuilt'
                    notifyTelegram(
                        service: "Keycloak (${mode})",
                        tag: env.KC_TAG ?: '',
                        extra: "Version: %60${kcBaseVersion}%60"
                    )
                    cleanWs()
                }
            }
        }
    }
}

private void runKeycloakPipeline(String kcBaseVersion) {
    def isSourceBuild = params.BUILD_FROM_SOURCE?.toString() == 'true'

    // 1. Checkout adapstory-ai-lms (contains SPI providers + theme + Dockerfiles)
    stage('Checkout') {
        container('git') {
            withAdapstoryCredentials('github') { creds ->
                sh """
                    unset HTTP_PROXY HTTPS_PROXY http_proxy https_proxy
                    git config --global http.postBuffer 524288000
                    rm -rf src && mkdir -p src && cd src
                    git clone --depth 1 --branch ${params.GIT_BRANCH ?: 'main'} \
                        https://x-access-token:${creds.token}@github.com/adapstory/adapstory-ai-lms.git .
                    chmod -R 777 .
                """
            }
        }

        if (isSourceBuild) {
            container('git') {
                withAdapstoryCredentials('github') { creds ->
                    sh """
                        unset HTTP_PROXY HTTPS_PROXY http_proxy https_proxy
                        cd src
                        git clone --depth 1 --branch ${kcBaseVersion} \
                            https://x-access-token:${creds.token}@github.com/keycloak/keycloak.git adapstory-keycloak
                    """
                }
            }
        }
    }

    // 2. Compute tag
    stage('Compute Tag') {
        container('git') {
            dir('src') {
                script {
                    sh 'git config --global --add safe.directory "$PWD"'
                    env.KC_VERSION = kcBaseVersion
                    env.SOURCE_BUILD = isSourceBuild.toString()

                    if (params.TAG?.trim()) {
                        env.KC_TAG = params.TAG.trim()
                    } else {
                        def shortSha = sh(script: 'git rev-parse --short=9 HEAD', returnStdout: true).trim()
                        def datePart = new Date().format('yy.MM.dd')
                        def mode = isSourceBuild ? 'src' : 'pre'
                        env.KC_TAG = "custom-${kcBaseVersion}-${datePart}-${shortSha}-${mode}"
                    }
                    echo "Keycloak ${kcBaseVersion}, tag: ${env.KC_TAG}, mode: ${isSourceBuild ? 'SOURCE' : 'PREBUILT'}"
                }
            }
        }
    }

    // 3. Build from source (optional)
    if (isSourceBuild) {
        stage('Build Keycloak Distribution') {
            container('maven') {
                sh '''
                    mkdir -p /root/.m2
                    cat > /root/.m2/settings.xml << SETTINGS
<?xml version="1.0" encoding="UTF-8"?>
<settings/>
SETTINGS
                '''
                dir('src/adapstory-keycloak') {
                    sh '''
                        unset HTTP_PROXY HTTPS_PROXY http_proxy https_proxy
                        ./mvnw -pl quarkus/deployment,quarkus/dist -am -DskipTests -B clean install
                    '''
                }
                script {
                    def tarball = sh(
                        script: 'ls src/adapstory-keycloak/quarkus/dist/target/keycloak-*.tar.gz 2>/dev/null | head -1',
                        returnStdout: true
                    ).trim()
                    if (!tarball) { error 'Keycloak Maven build did not produce a distribution tarball' }
                    env.KC_TARBALL = tarball
                }
            }
        }
    }

    // 4. Build SPI providers
    stage('Build SPI Providers') {
        container('maven') {
            sh '''
                unset HTTP_PROXY HTTPS_PROXY http_proxy https_proxy
                mvn -f src/adapstory-keycloak-telegram-provider/pom.xml package -DskipTests -B -q
                mvn -f src/adapstory-keycloak-sms-authenticator/pom.xml package -DskipTests -B -q
            '''
        }
    }

    // 5. Build Keycloakify theme
    stage('Build Theme') {
        container('node') {
            dir('src/adapstory-keycloak-theme') {
                sh '''
                    unset HTTP_PROXY HTTPS_PROXY http_proxy https_proxy
                    apk add --no-cache maven >/dev/null 2>&1
                    npm ci
                    npm run build-keycloak-theme
                '''
            }
        }
    }

    // 6. Assemble Docker context
    stage('Assemble') {
        container('maven') {
            script {
                sh 'mkdir -p docker-ctx/providers'
                sh 'cp src/adapstory-keycloak-telegram-provider/target/adapstory-keycloak-telegram-provider-*.jar docker-ctx/providers/'
                sh 'cp src/adapstory-keycloak-sms-authenticator/target/adapstory-keycloak-sms-authenticator-*.jar docker-ctx/providers/'
                sh 'cp src/adapstory-keycloak-theme/dist_keycloak/*.jar docker-ctx/providers/'

                if (isSourceBuild) {
                    sh "cp ${env.KC_TARBALL} docker-ctx/keycloak-dist.tar.gz"
                    sh 'cp src/docker/keycloak/Dockerfile docker-ctx/Dockerfile'
                } else {
                    sh 'cp src/docker/keycloak/Dockerfile.prebuilt docker-ctx/Dockerfile'
                }
            }
        }
    }

    // 7-12. Standard Docker pipeline steps
    stage('Docker Build & Push') {
        dockerBuildPush(image: 'keycloak', tag: env.KC_TAG,
                       context: "\${WORKSPACE}/docker-ctx",
                       dockerfile: "\${WORKSPACE}/docker-ctx/Dockerfile")
    }

    stage('Push to GHCR') {
        dockerMirrorGhcr(image: 'keycloak', tag: env.KC_TAG)
    }

    stage('Trivy Scan') {
        trivyScan(image: 'keycloak', tag: env.KC_TAG)
    }

    stage('Sign Image') {
        cosignSign(image: 'keycloak', tag: env.KC_TAG)
    }

    stage('SBOM') {
        sbomGenerate(image: 'keycloak', tag: env.KC_TAG)
    }

    stage('Deploy to Dev') {
        gitopsUpdate(service: 'keycloak', tag: env.KC_TAG, envs: ['dev'])
    }
}
