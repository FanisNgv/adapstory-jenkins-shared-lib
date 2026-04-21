package ru.adapstory.jenkins

class Constants {
    // Registries
    static final String HARBOR_REGISTRY = 'harbor.adapstory.com/adapstory'
    static final String GHCR_REGISTRY = 'ghcr.io/stepan5024'
    static final String NEXUS_INTERNAL = 'http://nexus.nexus.svc:8081/repository/maven-public/'
    static final String NEXUS_EXTERNAL = 'https://nexus.adapstory.com/repository'

    // Infrastructure
    static final String FORWARD_PROXY = 'http://forward-proxy.forward-proxy.svc:3128'
    static final String NO_PROXY = 'harbor.adapstory.com,10.0.0.0/8,192.168.0.0/16,.svc,.cluster.local'
    static final String TRIVY_SERVER = 'http://trivy-server.trivy-system.svc:4954'
    static final String ZAP_SERVER = 'http://owasp-zap-svc.owasp-zap.svc:8080'
    static final String ZAP_API_KEY = 'zap-adapstory-2026'
    static final String TELEGRAM_API = 'http://telegram-bot-api.backup.svc.cluster.local:8081'
    static final String GITOPS_REPO = 'https://github.com/adapstory/Adapstory-GitOps.git'
    static final String COSIGN_SIGNATURES_REPO = 'harbor.adapstory.com/adapstory/signatures'

    // Vault paths (Jenkins Vault Plugin)
    static final String VAULT_PATH_GITHUB = 'secret/ci/jenkins/github'
    static final String VAULT_PATH_NEXUS = 'secret/ci/jenkins/nexus'
    static final String VAULT_PATH_HARBOR = 'secret/ci/jenkins/harbor'
    static final String VAULT_PATH_GHCR = 'secret/ci/jenkins/ghcr'
    static final String VAULT_PATH_COSIGN = 'secret/ci/jenkins/cosign'
    static final String VAULT_PATH_TELEGRAM = 'secret/ci/jenkins/telegram'

    // Fallback Jenkins Credential IDs (used if Vault is unavailable)
    static final String CRED_GITHUB = 'github-token'
    static final String CRED_GITHUB_PACKAGES = 'github-packages-token'
    static final String CRED_NEXUS = 'nexus-credentials'
    static final String CRED_COSIGN_KEY = 'cosign-private-key'
    static final String CRED_COSIGN_PASS = 'cosign-key-password'
    static final String CRED_TELEGRAM_TOKEN = 'telegram-bot-token'
    static final String CRED_TELEGRAM_CHAT = 'telegram-chat-id'
    static final String CRED_ARGOCD_TOKEN = 'argocd-auth-token'

    // Container images (pin versions)
    static final String IMG_MAVEN = 'maven:3.9-eclipse-temurin-21'
    static final String IMG_KANIKO = 'gcr.io/kaniko-project/executor:debug'
    static final String IMG_TRIVY = 'aquasec/trivy:0.58.0'
    static final String IMG_GIT = 'alpine/git:2.47.2'
    static final String IMG_DIND = 'docker:27-dind'
    static final String IMG_NODE = 'node:22-alpine'
    static final String IMG_ARGOCD = 'quay.io/argoproj/argocd:v2.13.3'
    static final String IMG_CRANE = 'gcr.io/go-containerregistry/crane:debug'

    // Tool versions (downloaded at runtime)
    static final String VER_CRANE = 'v0.20.3'
    static final String VER_COSIGN = 'v2.4.1'
    static final String VER_SYFT = 'v1.18.0'

    // Timeouts
    static final int TIMEOUT_MAVEN_DEPS = 50  // minutes
    static final int TIMEOUT_JAVA_BUILD = 60
    static final int TIMEOUT_FRONTEND_BUILD = 30
    static final int TIMEOUT_KEYCLOAK_BUILD = 90
    static final int TIMEOUT_LIB_DEPLOY = 15
    static final int TIMEOUT_DOCKER_BUILD = 30
    static final int TIMEOUT_ORCHESTRATOR = 240
    static final int TIMEOUT_DB_MANAGEMENT = 30
    static final int TIMEOUT_PYTHON_BUILD = 120  // uv sync pulls large ML deps (torch/CUDA ~2GB via Nexus)
}
