// adapstoryPipeline.groovy
// Main entry point for all service pipelines.
// Replaces: deploy-dev, frontend-build, landing-build, tg-miniapp-build, app-build pipelines.
//
// Usage in service Jenkinsfile:
//   @Library('adapstory-jenkins-shared-lib@main') _
//   adapstoryPipeline(service: 'identity', type: 'java', deploy: ['dev'], dast: true)

import ru.adapstory.jenkins.Constants
import ru.adapstory.jenkins.PipelineConfig

def call(Map config) {
    def pc = PipelineConfig.fromMap(config)

    // Merge Jenkins parameters if running as parameterized build
    if (params.SKIP_TESTS) pc.skipTests = true
    if (params.SKIP_CHECKS) pc.skipChecks = true
    if (params.TAG?.trim()) pc.tag = params.TAG.trim()
    if (params.GIT_BRANCH?.trim()) pc.gitBranch = params.GIT_BRANCH.trim()

    // Determine containers needed
    def containers = resolveContainers(pc.type)
    def timeoutMinutes = resolveTimeout(pc.type)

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
            string(name: 'TAG', defaultValue: '', description: 'Image tag (auto YY.MM.DD-shortSHA if empty)')
            string(name: 'GIT_BRANCH', defaultValue: pc.gitBranch, description: 'Branch to build from')
            booleanParam(name: 'SKIP_TESTS', defaultValue: false, description: 'Skip tests (hotfixes only)')
            booleanParam(name: 'SKIP_CHECKS', defaultValue: false, description: 'Skip quality checks')
        }

        stages {
            stage('Run Pipeline') {
                steps {
                    script {
                        adapstoryPodTemplate(containers: containers, resourceProfile: pc.resourceProfile) {
                            runPipeline(pc)
                        }
                    }
                }
            }
        }

        post {
            always {
                script {
                    notifyTelegram(service: pc.service, tag: env.IMG_TAG ?: '')
                    cleanWs()
                }
            }
        }
    }
}

private void runPipeline(PipelineConfig pc) {
    switch (pc.type) {
        case 'java':
            runJavaPipeline(pc)
            break
        case 'frontend':
            runFrontendPipeline(pc)
            break
        case 'python':
            runPythonPipeline(pc)
            break
        case 'docker':
            runDockerPipeline(pc)
            break
        default:
            error "Unknown pipeline type: ${pc.type}"
    }
}

// ─── Java BC pipeline ───
private void runJavaPipeline(PipelineConfig pc) {
    def repoUrl = "https://github.com/adapstory/adapstory-${pc.service}.git"

    stage('Checkout') {
        dir('service') {
            git url: repoUrl, branch: pc.gitBranch, credentialsId: Constants.CRED_GITHUB
        }
    }

    stage('Compute Tag') {
        dir('service') {
            computeImageTag(tag: pc.tag)
        }
    }

    stage('Maven Settings') {
        mavenSettings()
    }

    if (pc.mavenDeps) {
        stage('Install Dependencies') {
            mavenDepsInstall()
        }
    }

    stage('Build & Test') {
        mavenBuildTest(skipTests: pc.skipTests, skipChecks: pc.skipChecks)
    }

    // Collect test results
    junit testResults: 'service/**/target/surefire-reports/TEST-*.xml,service/**/target/failsafe-reports/TEST-*.xml',
          allowEmptyResults: true

    // Maven deploy (Nexus + GitHub Packages)
    mavenDeploy(service: pc.service, repoName: "adapstory-${pc.service}")

    stage('Docker Build & Push') {
        dockerBuildPush(image: resolveImageName(pc.service), tag: env.IMG_TAG,
                       context: "\${WORKSPACE}/service")
    }

    stage('Push to GHCR') {
        dockerMirrorGhcr(image: resolveImageName(pc.service), tag: env.IMG_TAG)
    }

    stage('Trivy Scan') {
        trivyScan(image: resolveImageName(pc.service), tag: env.IMG_TAG)
    }

    stage('Sign Image') {
        cosignSign(image: resolveImageName(pc.service), tag: env.IMG_TAG)
    }

    stage('SBOM') {
        sbomGenerate(image: resolveImageName(pc.service), tag: env.IMG_TAG, tool: 'syft')
    }

    if (pc.deploy) {
        stage('Deploy') {
            gitopsUpdate(service: resolveImageName(pc.service), tag: env.IMG_TAG, envs: pc.deploy)
        }
    }

    if (pc.dast) {
        stage('DAST') {
            def serviceUrl = resolveServiceUrl(pc.service)
            if (serviceUrl) {
                zapDast(serviceUrl: serviceUrl)
            }
        }
    }
}

// ─── Frontend pipeline ───
private void runFrontendPipeline(PipelineConfig pc) {
    def repoUrl = "https://github.com/adapstory/adapstory-frontend.git"
    def imageName = resolveImageName(pc.service)
    def appName = pc.appName ?: pc.service.replace('frontend-', '').replace('frontend', 'student')

    stage('Checkout') {
        dir('frontend') {
            git url: repoUrl, branch: pc.gitBranch, credentialsId: Constants.CRED_GITHUB
        }
    }

    stage('Compute Tag') {
        dir('frontend') {
            computeImageTag(tag: pc.tag)
        }
    }

    stage('Install Dependencies') {
        container('node') {
            dir('frontend') {
                sh 'corepack enable'
                sh 'corepack install'
                sh '''
                    unset HTTP_PROXY HTTPS_PROXY http_proxy https_proxy
                    echo "network-concurrency=4" >> .npmrc
                    echo "fetch-retries=5" >> .npmrc
                    echo "fetch-retry-mintimeout=20000" >> .npmrc
                    echo "fetch-timeout=60000" >> .npmrc
                    PM=$(node -e "try{const p=require('./package.json');const pm=(p.packageManager||'npm').split('@')[0];console.log(pm)}catch(e){console.log('npm')}")
                    echo "Package manager: $PM"
                    $PM install
                '''
            }
        }
    }

    if (!pc.skipChecks) {
        stage('Lint') {
            container('node') {
                dir('frontend') {
                    catchError(buildResult: 'SUCCESS', stageResult: 'UNSTABLE') {
                        if (appName == 'student') {
                            sh 'npm run lint'
                        } else {
                            sh "npx turbo run lint --filter=@adapstory/${appName}"
                        }
                    }
                }
            }
        }
    }

    stage('Build') {
        container('node') {
            dir('frontend') {
                if (appName == 'student') {
                    sh 'npm run build'
                } else {
                    sh "npx turbo run build --filter=@adapstory/${appName}"
                }
            }
        }
    }

    stage('Docker Build & Push') {
        dockerBuildPush(image: imageName, tag: env.IMG_TAG,
                       context: "\${WORKSPACE}/frontend",
                       dockerfile: "\${WORKSPACE}/frontend/Dockerfile",
                       buildArgs: ["APP_NAME=${appName}"],
                       latestTag: 'dev-latest')
    }

    stage('Push to GHCR') {
        dockerMirrorGhcr(image: imageName, tag: env.IMG_TAG)
    }

    stage('Trivy Scan') {
        trivyScan(image: imageName, tag: env.IMG_TAG)
    }

    stage('Sign Image') {
        cosignSign(image: imageName, tag: env.IMG_TAG)
    }

    stage('SBOM') {
        sbomGenerate(image: imageName, tag: env.IMG_TAG)
    }

    if (pc.deploy) {
        stage('Deploy') {
            gitopsUpdate(service: imageName, tag: env.IMG_TAG, envs: pc.deploy)
        }
    }

    if (pc.dast) {
        stage('DAST') {
            def serviceUrl = resolveServiceUrl(pc.service)
            if (serviceUrl) {
                zapDast(serviceUrl: serviceUrl, healthPath: '/', healthCheck: '')
            }
        }
    }
}

// ─── Python AI service pipeline ───
private void runPythonPipeline(Map pc) {
    def repoUrl = resolveRepositoryUrl(pc)
    def imageName = resolveImageName(pc.service)

    stage('Checkout') {
        dir('service') {
            def targetBranch = resolveBranch(repoUrl, pc.gitBranch)
            checkout([
                $class: 'GitSCM',
                branches: [[name: targetBranch]],
                userRemoteConfigs: [[url: repoUrl, credentialsId: Constants.CRED_GITHUB]],
                extensions: [
                    [$class: 'CloneOption', shallow: true, depth: 1, noTags: true, timeout: 20],
                    [$class: 'SparseCheckoutPaths', sparseCheckoutPaths: [[path: "adapstory-${pc.service}/"]]],
                ]
            ])
        }
    }

    stage('Compute Tag') {
        dir('service') { computeImageTag(tag: pc.tag) }
    }

    def qualityWorkDir = pc.dockerContext ? "service/${pc.dockerContext}" : 'service'
    container('python') {
        dir(qualityWorkDir) {
            if (!pc.skipTests) {
                stage('Install & Lint') {
                    sh 'pip install uv && uv sync && ruff check . && ruff format --check .'
                }
                stage('Type Check') { sh 'mypy --strict .' }
                stage('Test') { sh 'pytest --cov --cov-fail-under=65' }
                stage('Audit') {
                    catchError(buildResult: 'SUCCESS', stageResult: 'UNSTABLE') { sh 'pip-audit' }
                }
            }
        }
    }

    def dockerContext = pc.dockerContext
        ? "\${WORKSPACE}/service/${pc.dockerContext}"
        : "\${WORKSPACE}/service"
    def dockerfile = pc.dockerfile
        ? "\${WORKSPACE}/service/${pc.dockerfile}"
        : "\${WORKSPACE}/service/Dockerfile"
    stage('Docker Build & Push') {
        dockerBuildPush(image: imageName, tag: env.IMG_TAG,
                       context: dockerContext,
                       dockerfile: dockerfile,
                       resourceProfile: pc.resourceProfile)
    }

    stage('Push to GHCR') {
        dockerMirrorGhcr(image: imageName, tag: env.IMG_TAG)
    }

    stage('Trivy Scan') {
        trivyScan(image: imageName, tag: env.IMG_TAG)
    }

    stage('Sign Image') {
        cosignSign(image: imageName, tag: env.IMG_TAG)
    }

    stage('SBOM') {
        sbomGenerate(image: imageName, tag: env.IMG_TAG)
    }

    if (pc.deploy) {
        stage('Deploy') {
            gitopsUpdate(service: imageName, tag: env.IMG_TAG, envs: pc.deploy)
        }
    }
}

// ─── Generic Docker pipeline ───
private void runDockerPipeline(PipelineConfig pc) {
    def repoUrl = config.extra?.repoUrl ?: "https://github.com/adapstory/adapstory-${pc.service}.git"
    def imageName = resolveImageName(pc.service)
    def dockerContext = pc.dockerContext ?: '.'
    def dockerfile = pc.dockerfile ?: 'Dockerfile'

    stage('Checkout') {
        dir('app') {
            git url: repoUrl, branch: pc.gitBranch, credentialsId: Constants.CRED_GITHUB
        }
    }

    stage('Compute Tag') {
        dir('app') {
            computeImageTag(tag: pc.tag)
        }
    }

    stage('Docker Build & Push') {
        dockerBuildPush(image: imageName, tag: env.IMG_TAG,
                       context: "\${WORKSPACE}/app/${dockerContext}",
                       dockerfile: "\${WORKSPACE}/app/${dockerfile}",
                       resourceProfile: pc.resourceProfile)
    }

    stage('Push to GHCR') {
        dockerMirrorGhcr(image: imageName, tag: env.IMG_TAG)
    }

    stage('Trivy Scan') {
        trivyScan(image: imageName, tag: env.IMG_TAG)
    }

    if (pc.deploy) {
        stage('Deploy') {
            gitopsUpdate(service: imageName, tag: env.IMG_TAG, envs: pc.deploy)
        }
    }
}

// ─── Helpers ───

private List<String> resolveContainers(String type) {
    switch (type) {
        case 'java':     return ['maven', 'kaniko', 'trivy', 'git', 'dind']
        case 'frontend': return ['node', 'kaniko', 'trivy', 'git']
        case 'python':   return ['python', 'kaniko', 'trivy', 'git', 'dind']
        case 'docker':   return ['kaniko', 'trivy', 'git']
        default:         return ['kaniko', 'trivy', 'git']
    }
}

private int resolveTimeout(String type) {
    switch (type) {
        case 'java':     return Constants.TIMEOUT_JAVA_BUILD
        case 'frontend': return Constants.TIMEOUT_FRONTEND_BUILD
        case 'python':   return Constants.TIMEOUT_PYTHON_BUILD
        case 'docker':   return Constants.TIMEOUT_DOCKER_BUILD
        default:         return Constants.TIMEOUT_JAVA_BUILD
    }
}

private String resolveImageName(String service) {
    def mapping = [
        'identity':             'identity',
        'bff-admin':            'bff-admin',
        'bff-student':          'bff-student',
        'data-model-engine':    'data-model-engine',
        'multi-tenant-runtime': 'multi-tenant-runtime',
        'plugin-lifecycle':     'plugin-lifecycle',
        'plugin-gateway':       'plugin-gateway',
        'frontend':             'frontend',
        'frontend-landing':     'frontend-landing',
        'tg-miniapp':           'tg-miniapp',
    ]
    return mapping[service] ?: service
}

private String resolveRepositoryUrl(Map pc) {
    if (pc.repoUrl) return pc.repoUrl
    // Python AI services live in the monorepo
    return 'https://github.com/adapstory/adapstory-ai-lms.git'
}

private String resolveBranch(String repoUrl, String configBranch) {
    return configBranch?.trim() ?: 'main'
}

private String resolveServiceUrl(String service) {
    def mapping = [
        'identity':             'http://identity.env-dev.svc:8080',
        'bff-admin':            'http://bff-admin.env-dev.svc:8080',
        'bff-student':          'http://bff-student.env-dev.svc:8080',
        'data-model-engine':    'http://data-model-engine.env-dev.svc:8080',
        'multi-tenant-runtime': 'http://multi-tenant-runtime.env-dev.svc:8080',
        'plugin-lifecycle':     'http://plugin-lifecycle.env-dev.svc:8080',
        'plugin-gateway':       'http://plugin-gateway.env-dev.svc:8090',
        'frontend':             'http://frontend.env-dev.svc:3000',
        'frontend-landing':     'http://dev-frontend-landing-svc.env-dev.svc:3000',
    ]
    return mapping[service] ?: ''
}

