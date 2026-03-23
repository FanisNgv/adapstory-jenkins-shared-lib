// gitopsUpdate.groovy
// Updates image tag in GitOps repo (Adapstory-GitOps) → ArgoCD auto-syncs.
// Idempotent: skips commit if tag unchanged. Retries push with rebase.
//
// Usage:
//   gitopsUpdate(service: 'identity', tag: env.IMG_TAG, envs: ['dev'])
//   gitopsUpdate(service: 'keycloak', tag: env.KC_TAG, valuesFile: 'apps/dev/values/services/keycloak.yaml')

import ru.adapstory.jenkins.Constants

def call(Map config = [:]) {
    def service = config.service ?: error("gitopsUpdate: 'service' is required")
    def tag = config.tag ?: env.IMG_TAG
    def envs = config.envs ?: ['dev']
    def valuesFile = config.valuesFile ?: ''

    container('git') {
        withAdapstoryCredentials('github') { creds ->
            for (targetEnv in envs) {
                def vf = valuesFile ?: "apps/${targetEnv}/values/services/${resolveValuesFile(service)}"

                sh """
                    rm -rf /tmp/gitops && mkdir -p /tmp/gitops
                    cd /tmp/gitops
                    git clone --depth 1 -b main \
                        https://x-access-token:${creds.token}@github.com/adapstory/Adapstory-GitOps.git .

                    git config user.email "jenkins@adapstory.com"
                    git config user.name "Jenkins CI"

                    sed -i 's|tag:.*|tag: "${tag}"|' ${vf}

                    git add ${vf}
                    git diff --cached --quiet && echo "No changes to commit" || \
                        git commit -m "deploy(${targetEnv}): ${service} ${tag}"
                """

                retry(3) {
                    sh '''
                        cd /tmp/gitops
                        git pull --rebase origin main
                        git push origin main
                    '''
                }
            }
        }
    }
}

private String resolveValuesFile(String service) {
    // Map service name → values file name
    def mapping = [
        'identity':             'identity-service.yaml',
        'bff-admin':            'bff-admin.yaml',
        'bff-student':          'bff-student.yaml',
        'data-model-engine':    'data-model-engine.yaml',
        'multi-tenant-runtime': 'multi-tenant-runtime.yaml',
        'plugin-lifecycle':     'plugin-lifecycle.yaml',
        'plugin-gateway':       'plugin-gateway.yaml',
        'frontend':             'frontend.yaml',
        'frontend-landing':     'frontend-landing.yaml',
        'tg-miniapp':           'tg-miniapp.yaml',
        'keycloak':             'keycloak.yaml',
    ]
    return mapping[service] ?: "${service}.yaml"
}
