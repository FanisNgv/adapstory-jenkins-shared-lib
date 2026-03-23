# Adapstory Jenkins Shared Library

Shared Jenkins Pipeline Library for the Adapstory platform. Eliminates ~2500 lines of duplicated code across 14 pipelines.

## Structure

```
vars/                              # Global pipeline steps
├── adapstoryPipeline.groovy       # Main entry (java/frontend/python/docker)
├── adapstoryLibsPipeline.groovy   # Maven libs (master-pom, shared-libs)
├── adapstoryKeycloakPipeline.groovy # Keycloak custom image
├── adapstoryOrchestrator.groovy   # Deploy-all orchestrator
├── computeImageTag.groovy         # YY.MM.DD-shortSHA9 tag
├── mavenSettings.groovy           # settings.xml (Nexus + GitHub Packages)
├── mavenDepsInstall.groovy        # 3-phase dependency install
├── mavenBuildTest.groovy          # mvn verify with skip flags
├── mavenDeploy.groovy             # Nexus + GitHub Packages deploy
├── dockerBuildPush.groovy         # Kaniko → Harbor
├── dockerMirrorGhcr.groovy        # crane → GHCR (non-blocking)
├── trivyScan.groovy               # Trivy security scan
├── cosignSign.groovy              # Cosign image signing
├── sbomGenerate.groovy            # SBOM (Trivy/Syft)
├── gitopsUpdate.groovy            # GitOps tag update → ArgoCD
├── zapDast.groovy                 # ZAP DAST scan
├── notifyTelegram.groovy          # Telegram notification
├── withAdapstoryCredentials.groovy # Vault + Jenkins fallback
└── podTemplate.groovy             # K8s pod YAML builder
src/ru/adapstory/jenkins/
├── Constants.groovy               # URLs, Vault paths, image versions
├── PipelineConfig.groovy          # Build config DTO
└── ServiceConfig.groovy           # Service metadata DTO
resources/
└── services.yaml                  # Service registry
```

## Quick Start

### 1. Register in Jenkins

**Manage Jenkins → System → Global Pipeline Libraries:**
- Name: `adapstory-jenkins-shared-lib`
- Default version: `main`
- Retrieval method: Modern SCM → Git
- Project Repository: `https://github.com/adapstory/adapstory-jenkins-shared-lib.git`
- Credentials: `github-token`

### 2. Add Jenkinsfile to service repos

**Java BC** (e.g. `adapstory-identity/Jenkinsfile`):
```groovy
@Library('adapstory-jenkins-shared-lib@main') _
adapstoryPipeline(
    service: 'identity',
    type: 'java',
    mavenDeps: true,
    deploy: ['dev'],
    dast: true
)
```

**Frontend** (e.g. `adapstory-frontend/Jenkinsfile`):
```groovy
@Library('adapstory-jenkins-shared-lib@main') _
adapstoryPipeline(
    service: 'frontend',
    type: 'frontend',
    deploy: ['dev'],
    dast: true
)
```

**Landing** (`adapstory-frontend/Jenkinsfile.landing`):
```groovy
@Library('adapstory-jenkins-shared-lib@main') _
adapstoryPipeline(
    service: 'frontend-landing',
    type: 'frontend',
    appName: 'landing',
    deploy: ['dev'],
    dast: true
)
```

**Python AI service**:
```groovy
@Library('adapstory-jenkins-shared-lib@main') _
adapstoryPipeline(
    service: 'ai-content-analyzer',
    type: 'python',
    deploy: ['dev']
)
```

**Generic Docker**:
```groovy
@Library('adapstory-jenkins-shared-lib@main') _
adapstoryPipeline(
    service: 'tg-miniapp',
    type: 'docker',
    deploy: ['dev']
)
```

**Maven lib (BOM-only)**:
```groovy
@Library('adapstory-jenkins-shared-lib@main') _
adapstoryLibsPipeline(
    lib: 'master-pom',
    skipTests: true
)
```

**Maven lib (shared-libs)**:
```groovy
@Library('adapstory-jenkins-shared-lib@main') _
adapstoryLibsPipeline(
    lib: 'shared-libs',
    mavenDeps: true
)
```

**Keycloak**:
```groovy
@Library('adapstory-jenkins-shared-lib@main') _
adapstoryKeycloakPipeline()
```

**Orchestrator (deploy-all)**:
```groovy
@Library('adapstory-jenkins-shared-lib@main') _
adapstoryOrchestrator()
```

## Jenkins Vault Plugin Setup

### Required Jenkins plugins
- HashiCorp Vault Plugin (`hashicorp-vault-plugin`)
- Kubernetes Plugin (`kubernetes`)
- Pipeline: Stage View (`pipeline-stage-view`)
- AnsiColor (`ansicolor`)
- Timestamper (`timestamper`)

### Vault configuration

**Manage Jenkins → System → Vault Plugin:**
- Vault URL: `https://vault.adapstory.com`
- Vault Credential: Kubernetes Service Account (auto via K8s auth)
- Engine Version: 2

### Vault paths to seed

| Path | Keys | Description |
|------|------|-------------|
| `secret/ci/jenkins/github` | `username`, `token` | GitHub API access + clone |
| `secret/ci/jenkins/nexus` | `username`, `password` | Nexus Maven deploy |
| `secret/ci/jenkins/harbor` | `username`, `password` | Harbor Docker push |
| `secret/ci/jenkins/ghcr` | `token` | GHCR crane push |
| `secret/ci/jenkins/cosign` | `private-key`, `password` | Image signing |
| `secret/ci/jenkins/telegram` | `bot-token`, `chat-id` | Build notifications |

### Seed Vault secrets

```bash
# GitHub
vault kv put secret/ci/jenkins/github \
  username=adapstory \
  token=ghp_XXXXXXX

# Nexus
vault kv put secret/ci/jenkins/nexus \
  username=admin \
  password=XXXXXXX

# Harbor
vault kv put secret/ci/jenkins/harbor \
  username=admin \
  password=XXXXXXX

# GHCR
vault kv put secret/ci/jenkins/ghcr \
  token=ghp_XXXXXXX

# Cosign
vault kv put secret/ci/jenkins/cosign \
  private-key=@cosign.key \
  password=XXXXXXX

# Telegram
vault kv put secret/ci/jenkins/telegram \
  bot-token=123456:ABC-DEF... \
  chat-id=-100XXXXXXXXXX
```

### Vault Kubernetes auth (for Jenkins pods)

```bash
vault auth enable kubernetes
vault write auth/kubernetes/config \
  kubernetes_host="https://kubernetes.default.svc" \
  kubernetes_ca_cert=@/var/run/secrets/kubernetes.io/serviceaccount/ca.crt

vault policy write jenkins-ci - <<EOF
path "secret/data/ci/jenkins/*" {
  capabilities = ["read"]
}
EOF

vault write auth/kubernetes/role/jenkins-ci \
  bound_service_account_names=jenkins \
  bound_service_account_namespaces=jenkins \
  policies=jenkins-ci \
  ttl=1h
```

## Migration Plan

### Phase 0: Vault preparation
- [ ] Seed all `secret/ci/jenkins/*` paths in Vault
- [ ] Install & configure Jenkins Vault Plugin
- [ ] Verify Jenkins can read from Vault

### Phase 1: Shared library + 1 service
- [ ] Create repo `adapstory-jenkins-shared-lib`
- [ ] Register in Jenkins Global Pipeline Libraries
- [ ] Test on `identity` — parallel with old pipeline
- [ ] Compare: Nexus artifact, Harbor image, GitOps commit, Telegram message

### Phase 2: Java BCs
- [ ] Migrate all 7 Java BC pipelines
- [ ] Add Jenkinsfile to each service repo
- [ ] Create Multibranch Pipeline jobs

### Phase 3: Frontend
- [ ] Migrate frontend-build, landing-build, tg-miniapp-build

### Phase 4: Remaining
- [ ] Migrate keycloak-build, app-build, infra-build, infra-mirror
- [ ] Migrate shared-libs-deploy, master-pom-deploy
- [ ] Migrate orchestrator-deploy-all (update job names)
- [ ] Migrate db-management

### Phase 5: Cleanup
- [ ] Delete old Jenkinsfiles from `Adapstory-GitOps/infra/ci/jenkins/pipelines/`
- [ ] Delete old Jenkins jobs
- [ ] Update documentation

**Each phase: existing builds keep working** (old + new pipelines run in parallel).

## Migration Checklist per Pipeline

| Old Pipeline | New Entry Point | Jenkinsfile Location |
|---|---|---|
| deploy-dev.jenkinsfile | `adapstoryPipeline(type:'java')` | Each BC repo `/Jenkinsfile` |
| frontend-build.jenkinsfile | `adapstoryPipeline(type:'frontend')` | `adapstory-frontend/Jenkinsfile` |
| landing-build.jenkinsfile | `adapstoryPipeline(type:'frontend',appName:'landing')` | `adapstory-frontend/Jenkinsfile.landing` |
| tg-miniapp-build.jenkinsfile | `adapstoryPipeline(type:'docker')` | `adapstory-ai-lms/Jenkinsfile.tg-miniapp` |
| app-build.jenkinsfile | `adapstoryPipeline(type:'docker')` | Each app repo `/Jenkinsfile` |
| keycloak-build.jenkinsfile | `adapstoryKeycloakPipeline()` | `adapstory-ai-lms/Jenkinsfile.keycloak` |
| shared-libs-deploy.jenkinsfile | `adapstoryLibsPipeline(lib:'shared-libs')` | `adapstory-shared-libs/Jenkinsfile` |
| master-pom-deploy.jenkinsfile | `adapstoryLibsPipeline(lib:'master-pom')` | `adapstory-master-pom/Jenkinsfile` |
| orchestrator-deploy-all.jenkinsfile | `adapstoryOrchestrator()` | GitOps repo or standalone |
| bff-admin-build.jenkinsfile | `adapstoryPipeline(type:'java')` | `adapstory-bff-admin/Jenkinsfile` |
| appflowy-build.jenkinsfile | Keep standalone (unique 5x Kaniko) | N/A |
| db-management.jenkinsfile | Keep standalone (ArgoCD-specific) | N/A |
| infra-build.jenkinsfile | Keep standalone (GitOps-sourced) | N/A |
| infra-mirror.jenkinsfile | Keep standalone (crane-only) | N/A |

**Note:** AppFlowy, db-management, infra-build, infra-mirror have unique logic that doesn't benefit from shared library extraction. Keep them standalone.
